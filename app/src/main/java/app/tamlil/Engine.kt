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
) {
    enum class Phase { Reading, Sending, Done, Failed }

    /** 0..1 for the ring: reading the file is the first 15%. */
    val fraction: Float
        get() = when (phase) {
            Phase.Reading -> 0.15f * decoded
            Phase.Sending -> 0.15f + 0.85f * (if (total == 0) 0f else done / total.toFloat())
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
    private val _saved = MutableStateFlow(0)
    /** Goes up every time a transcript is saved, so lists can reload. */
    val saved: StateFlow<Int> = _saved

    private val queue = ArrayDeque<Recording>()
    private var job: Job? = null
    @Volatile private var useWav = false

    fun refreshLeft() {
        scope.launch { Api.left()?.let { _left.value = it } }
    }

    fun start(recordings: List<Recording>) {
        synchronized(queue) { queue.addAll(recordings) }
        if (job?.isActive != true) job = scope.launch { runQueue() }
        else _progress.value = _progress.value?.copy(queued = synchronized(queue) { queue.size })
    }

    fun stop() {
        synchronized(queue) { queue.clear() }
        job?.cancel()
        job = null
        _progress.value = null
    }

    fun dismiss() {
        if (_progress.value?.phase == Progress.Phase.Done || _progress.value?.phase == Progress.Phase.Failed) _progress.value = null
    }

    private suspend fun runQueue() {
        while (true) {
            val r = synchronized(queue) { queue.removeFirstOrNull() } ?: break
            runOne(r)
        }
    }

    private suspend fun runOne(r: Recording) {
        val queued = synchronized(queue) { queue.size }
        _progress.value = Progress(r, Progress.Phase.Reading, queued = queued)
        val tmp = File(context.cacheDir, "pcm-${System.nanoTime()}.raw")
        try {
            val pcm = Audio.decode(context, r.uri, tmp) { f ->
                _progress.value = _progress.value?.copy(decoded = f)
            }
            val pieces = Audio.split(pcm)
            if (pieces.isEmpty()) {
                finish(r, pcm, emptyList())
                return
            }
            _progress.value = _progress.value?.copy(phase = Progress.Phase.Sending, total = pieces.size)
            val results = arrayOfNulls<List<Segment>>(pieces.size)
            val gate = Semaphore(6)
            coroutinesFor(pieces, gate, pcm, results)
            val all = ArrayList<Segment>()
            pieces.forEach { p -> results[p.index]?.let { all.addAll(it) } }
            finish(r, pcm, all)
        } catch (e: Api.Refused) {
            val msg = if (e.error == "daily_limit") "נגמרו הדקות של היום. אפשר להמשיך מחר אחרי 02:00."
            else "השירות לא הצליח לתמלל את ההקלטה הזאת (${e.code})."
            _progress.value = _progress.value?.copy(phase = Progress.Phase.Failed, error = msg)
            if (e.left != null) _left.value = e.left
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            _progress.value = _progress.value?.copy(phase = Progress.Phase.Failed, error = "אין חיבור לאינטרנט, או שהחיבור נפל. אפשר לנסות שוב.")
        } catch (e: Exception) {
            _progress.value = _progress.value?.copy(phase = Progress.Phase.Failed, error = "לא הצלחתי לקרוא את הקובץ הזה.")
        } finally {
            tmp.delete()
        }
    }

    private suspend fun coroutinesFor(pieces: List<Piece>, gate: Semaphore, pcm: Pcm, results: Array<List<Segment>?>) {
        kotlinx.coroutines.coroutineScope {
            pieces.map { p ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val segs = sendPiece(pcm, p)
                        results[p.index] = segs
                        val done = results.count { it != null }
                        _progress.value = _progress.value?.copy(done = done, partial = partialText(results))
                    }
                }
            }.awaitAll()
        }
    }

    /** The text so far: every piece in order, up to the first one still missing. */
    private fun partialText(results: Array<List<Segment>?>): String {
        val sb = StringBuilder()
        for (r in results) {
            if (r == null) break
            r.forEach { sb.append(it.text).append(' ') }
        }
        return sb.toString().trim()
    }

    private suspend fun sendPiece(pcm: Pcm, p: Piece): List<Segment> {
        val samples = pcm.read(p.start, p.count)
        var attempt = 0
        while (true) {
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
                if (e.error == "daily_limit") throw e
                // If the cloud could not read the .m4a piece, switch to WAV for the rest.
                if (e.error == "ai_failed" && !wav) { useWav = true; continue }
                if (++attempt >= 3) throw e
            } catch (e: java.io.IOException) {
                if (++attempt >= 3) throw e
            }
            delay(1500L * attempt)
            if (!scope.isActive) throw java.io.IOException("stopped")
        }
    }

    private fun finish(r: Recording, pcm: Pcm, segments: List<Segment>) {
        val t = Transcript(
            id = Store.newId(), key = r.key, uri = r.uri.toString(), title = r.name, ext = r.ext,
            durationMs = if (r.durationMs > 0) r.durationMs else (pcm.seconds * 1000).toLong(),
            created = System.currentTimeMillis(), segments = segments,
        )
        store.save(t)
        _saved.value = _saved.value + 1
        _progress.value = _progress.value?.copy(phase = Progress.Phase.Done, done = _progress.value?.total ?: 0, result = t)
    }
}
