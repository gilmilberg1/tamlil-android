package app.tamlil

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/** What is being transcribed right now, for the "מתמלל" screen. */
data class Progress(
    val recording: Recording,
    val phase: Phase,
    val decoded: Float = 0f,
    val done: Int = 0,
    val total: Int = 0,
    val partial: String = "",
    val error: String? = null,
    val result: Transcript? = null,
    val queued: Int = 0,
    /** False while the file is still being read and [total] is only a guess. */
    val totalKnown: Boolean = false,
) {
    enum class Phase { Reading, Sending, Improving, Done, Failed }

    /** 0..1 for the ring: mostly pieces done, with a small part for reading the file. */
    val fraction: Float
        get() = when (phase) {
            Phase.Reading -> 0.05f * decoded
            Phase.Sending -> (0.05f * decoded + 0.95f * (if (total == 0) 0f else done / total.toFloat())).coerceAtMost(if (totalKnown) 1f else 0.97f)
            Phase.Improving -> 0.97f + 0.03f * (if (total == 0) 0f else done / total.toFloat())
            Phase.Done -> 1f
            Phase.Failed -> 0f
        }
}

/**
 * Runs transcriptions one recording at a time, each sent as pieces in parallel.
 * Lives as long as the app process, so leaving the screen does not stop it.
 */
class Engine(private val context: Context, private val store: Store) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress
    private val _left = MutableStateFlow<Int?>(null)
    val left: StateFlow<Int?> = _left
    private val _engine = MutableStateFlow("whisper")
    /** Set when Gemini's free requests for today are used up (it allows 25 a day). */
    private val _geminiOutDay = MutableStateFlow<String?>(null)
    val geminiOut: StateFlow<String?> = _geminiOutDay
    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply {
        timeZone = java.util.TimeZone.getTimeZone("America/Los_Angeles")
    }.format(java.util.Date())
    // Try Gemini on every recording unless it hit its daily limit today. The server answers
    // no_gemini when it has no key, and then the Whisper text stays.
    fun geminiAvailableToday(): Boolean = _geminiOutDay.value != today()
    /** "gemini" or "whisper": which engine the cloud uses now. */
    val engine: StateFlow<String> = _engine
    private val _saved = MutableStateFlow(0)
    /** Goes up every time a transcript is saved, so lists can reload. */
    val saved: StateFlow<Int> = _saved

    private val queue = ArrayDeque<Recording>()
    @Volatile private var whisperOut = false
    private var job: Job? = null
    @Volatile private var useWav = false

    /** Every run has its own number; a stopped run can no longer touch the screen. */
    @Volatile private var run = 0L

    private fun set(id: Long, f: (Progress) -> Progress) {
        synchronized(this) {
            if (id != run) return
            _progress.value?.let { _progress.value = f(it) }
        }
    }

    fun refreshLeft() {
        scope.launch {
            Api.quota()?.let { q ->
                q.left?.let { _left.value = it }
                _engine.value = q.engine
            }
        }
    }

    fun start(recordings: List<Recording>) {
        val p = _progress.value
        val running = job?.isActive == true && p != null && (p.phase == Progress.Phase.Reading || p.phase == Progress.Phase.Sending || p.phase == Progress.Phase.Improving)
        synchronized(queue) {
            for (r in recordings) {
                if (queue.none { it.key == r.key } && !(running && p?.recording?.key == r.key)) queue.add(r)
            }
        }
        if (running) {
            set(run) { it.copy(queued = synchronized(queue) { queue.size }) }
            return
        }
        job?.cancel()
        val id = synchronized(this) { ++run }
        job = scope.launch { runQueue(id) }
    }

    fun stop() {
        synchronized(queue) { queue.clear() }
        synchronized(this) {
            run++
            _progress.value = null
        }
        job?.cancel()
        job = null
    }

    fun dismiss() {
        if (_progress.value?.phase == Progress.Phase.Done || _progress.value?.phase == Progress.Phase.Failed) _progress.value = null
    }

    private suspend fun runQueue(id: Long) {
        while (id == run) {
            val r = synchronized(queue) { queue.removeFirstOrNull() } ?: break
            runOne(id, r)
        }
    }

    private suspend fun runOne(id: Long, r: Recording) {
        val queued = synchronized(queue) { queue.size }
        // A first guess at the number of pieces, until the whole file has been read.
        val guess = if (r.durationMs > 0) maxOf(1, kotlin.math.ceil(r.durationMs / 24_000.0).toInt()) else 0
        synchronized(this) { if (id == run) _progress.value = Progress(r, Progress.Phase.Reading, total = guess, queued = queued) else return }
        val tmp = File(context.cacheDir, "pcm-${System.nanoTime()}.raw")
        whisperOut = false
        val results = java.util.concurrent.ConcurrentHashMap<Int, List<Segment>>()
        try {
            val pcm: Pcm = kotlinx.coroutines.coroutineScope {
                val pieces = kotlinx.coroutines.channels.Channel<Piece>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                val gate = Semaphore(6)
                // Sends each piece the moment it is cut, while the rest of the file is still being read.
                val sender = launch(Dispatchers.IO) {
                    val jobs = ArrayList<kotlinx.coroutines.Deferred<Unit>>()
                    for (p in pieces) {
                        jobs += async(Dispatchers.IO) {
                            gate.withPermit {
                                if (id != run) throw kotlinx.coroutines.CancellationException("stopped")
                                val segs = sendPiece(id, tmp, p)
                                results[p.index] = segs
                                val text = partialText(results)
                                set(id) { it.copy(done = results.size, partial = text) }
                            }
                        }
                    }
                    jobs.awaitAll()
                }
                val decoded = Audio.decode(
                    context, r.uri, tmp, { id != run || !isActive },
                    onPiece = { p ->
                        pieces.trySend(p)
                        set(id) { it.copy(phase = Progress.Phase.Sending, total = maxOf(it.total, p.index + 1)) }
                    },
                ) { f -> set(id) { it.copy(decoded = f) } }
                pieces.close()
                set(id) { it.copy(total = decoded.pieces.size, totalKnown = true) }
                sender.join()
                decoded
            }
            if (id != run) return
            val all = ArrayList<Segment>()
            pcm.pieces.forEach { p -> results[p.index]?.let { all.addAll(it) } }
            // The quick text came from Whisper. Now Gemini writes the final text: one request
            // for each 25 minutes of the recording, because its free tier allows 25 a day.
            // Save the Whisper text first, so the recording keeps a transcript even if the Gemini
            // step is stopped or fails. Gemini's text then replaces it under the same id.
            val draftId = Store.newId()
            if (all.isNotEmpty()) {
                store.save(transcriptOf(draftId, r, pcm, all, "whisper"))
                _saved.value = _saved.value + 1
            }
            val better = if (geminiAvailableToday() && pcm.pieces.isNotEmpty()) improve(id, tmp, pcm) else null
            if (better == null && all.isEmpty() && whisperOut) throw Api.Refused(429, "daily_limit", 0)
            if (better != null) {
                store.save(transcriptOf(draftId, r, pcm, better, "gemini"))
                _saved.value = _saved.value + 1
            }
            if (id != run) return
            finish(id, r, pcm, better ?: all, if (better != null) "gemini" else "whisper", draftId)
        } catch (e: Api.Refused) {
            val msg = if (e.error == "daily_limit") "נגמרו הדקות של היום. אפשר להמשיך מחר אחרי 02:00."
            else "השירות לא הצליח לתמלל את ההקלטה הזאת (${e.code})."
            set(id) { it.copy(phase = Progress.Phase.Failed, error = msg) }
            if (e.left != null) _left.value = e.left
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            set(id) { it.copy(phase = Progress.Phase.Failed, error = "אין חיבור לאינטרנט, או שהחיבור נפל. אפשר לנסות שוב.") }
        } catch (e: Exception) {
            set(id) { it.copy(phase = Progress.Phase.Failed, error = "לא הצלחתי לקרוא את הקובץ הזה.") }
        } finally {
            tmp.delete()
        }
    }

    /** The text so far: every piece in order, up to the first one still missing. */
    /** Gemini's text for the whole recording, or null to keep Whisper's (limit reached, failure). */
    private fun improve(id: Long, tmp: File, pcm: Pcm): List<Segment>? {
        val maxSamples = 25L * 60 * RATE
        val groups = ArrayList<Pair<Long, Long>>() // start, count in samples
        var gStart = pcm.pieces.first().start
        var gEnd = gStart
        for (p in pcm.pieces) {
            val pEnd = p.start + p.count
            if (pEnd - gStart > maxSamples && gEnd > gStart) {
                groups.add(gStart to (gEnd - gStart))
                gStart = p.start
            }
            gEnd = pEnd
        }
        groups.add(gStart to (gEnd - gStart))
        set(id) { it.copy(phase = Progress.Phase.Improving, done = 0, total = groups.size, totalKnown = true) }
        val out = ArrayList<Segment>()
        for ((i, g) in groups.withIndex()) {
            if (id != run) return null
            val (start, count) = g
            val offset = start / RATE.toDouble()
            val seconds = count / RATE.toDouble()
            val bytes = try {
                Audio.encodeM4aFromFile(tmp, start, count, File(context.cacheDir, "full-${System.nanoTime()}.m4a"))
            } catch (e: Exception) { return null }
            val answer = try {
                Api.transcribeFull(store.deviceId, seconds, bytes)
            } catch (e: Api.Refused) {
                if (e.error == "gemini_limit") _geminiOutDay.value = today()
                return null
            } catch (e: Exception) {
                return null
            }
            if (answer.segments.isEmpty()) return null
            answer.segments.forEach { out.add(Segment(offset + it.start, offset + minOf(it.end, seconds), it.text)) }
            set(id) { it.copy(done = i + 1) }
        }
        return out
    }

    private fun partialText(results: Map<Int, List<Segment>>): String {
        val sb = StringBuilder()
        var i = 0
        while (true) {
            val r = results[i] ?: break
            r.forEach { sb.append(it.text).append(' ') }
            i++
        }
        return sb.toString().trim()
    }

    private suspend fun sendPiece(id: Long, pcmFile: File, p: Piece): List<Segment> {
        val samples = Pcm(pcmFile, 0, FloatArray(0)).read(p.start, p.count)
        var attempt = 0
        while (true) {
            if (id != run) throw kotlinx.coroutines.CancellationException("stopped")
            val wav = useWav
            val bytes = if (wav) Audio.encodeWav(samples)
            else Audio.encodeM4a(samples, File(context.cacheDir, "piece-${p.index}-${System.nanoTime()}.m4a"))
            try {
                val a = Api.transcribe(store.deviceId, p.seconds, bytes, if (wav) "audio/wav" else "audio/mp4")
                a.left?.let { _left.value = it }
                return a.segments.map {
                    Segment(p.offsetSeconds + it.start, p.offsetSeconds + minOf(it.end, p.seconds), it.text)
                }
            } catch (e: Api.Refused) {
                if (e.error == "daily_limit") {
                    // Whisper's minutes for today are used up. If Gemini can still write the text,
                    // keep reading the file and let Gemini do the whole recording.
                    if (!geminiAvailableToday()) throw e
                    _left.value = 0
                    whisperOut = true
                    return emptyList()
                }
                // If the cloud could not read the .m4a piece, switch to WAV for the rest.
                if (e.error == "ai_failed" && !wav) { useWav = true; continue }
                if (++attempt >= 3) throw e
            } catch (e: java.io.IOException) {
                if (++attempt >= 3) throw e
            }
            delay(1500L * attempt)
        }
    }

    private fun transcriptOf(tid: String, r: Recording, pcm: Pcm, segments: List<Segment>, engine: String) = Transcript(
        id = tid, key = r.key, uri = r.uri.toString(), title = r.name, ext = r.ext,
        durationMs = if (r.durationMs > 0) r.durationMs else (pcm.seconds * 1000).toLong(),
        created = System.currentTimeMillis(), segments = segments, engine = engine,
    )

    private fun finish(id: Long, r: Recording, pcm: Pcm, segments: List<Segment>, engine: String, tid: String) {
        if (id != run) return
        val t = transcriptOf(tid, r, pcm, segments, engine)
        set(id) { it.copy(phase = Progress.Phase.Done, done = it.total, result = t) }
    }
}
