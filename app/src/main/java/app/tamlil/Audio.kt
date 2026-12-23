package app.tamlil

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.sqrt

const val RATE = 16000
const val FRAME = 1600 // 100 ms at 16 kHz

/** A recording turned into 16 kHz mono PCM in a temporary file, with its loudness every 100 ms. */
class Pcm(val file: File, val samples: Long, val rms: FloatArray, val pieces: List<Piece> = emptyList()) {
    val seconds: Double get() = samples / RATE.toDouble()

    fun read(start: Long, count: Int): ShortArray {
        val out = ShortArray(count)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start * 2)
            val bytes = ByteArray(count * 2)
            var got = 0
            while (got < bytes.size) {
                val n = raf.read(bytes, got, bytes.size - got)
                if (n <= 0) break
                got += n
            }
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out, 0, got / 2)
        }
        return out
    }
}

/** One piece of a recording to send: [start] and [count] in samples. */
data class Piece(val index: Int, val start: Long, val count: Int) {
    val offsetSeconds: Double get() = start / RATE.toDouble()
    val seconds: Double get() = count / RATE.toDouble()
}

object Audio {

    /**
     * Decodes any audio Android can read (AMR, OPUS/OGG, M4A/AAC, MP3, WAV, 3GP, FLAC...)
     * to 16 kHz mono. [onProgress] gets 0..1 as the file is read.
     *
     * While it reads, it already cuts the recording into pieces at quiet moments and hands
     * each one to [onPiece] as soon as it is on disk, so sending starts long before the whole
     * file is read. The first pieces are short (about 10 and 18 seconds) so text shows quickly;
     * after that they are about 25 seconds (never over 29), which keeps the minutes the same.
     */
    fun decode(
        context: Context, uri: Uri, tmp: File,
        cancelled: () -> Boolean = { false },
        onPiece: (Piece) -> Unit = {},
        onProgress: (Float) -> Unit = {},
    ): Pcm {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break }
        }
        if (track < 0 || fmt == null) { ex.release(); throw IllegalArgumentException("no audio track") }
        ex.selectTrack(track)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        val totalUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var inRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else RATE
        var channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
        var isFloat = false

        val out = FileOutputStream(tmp)
        val buf = ByteArray(1 shl 15)
        var bufPos = 0
        val rms = ArrayList<Float>()
        var frameSum = 0.0
        var frameN = 0
        var written = 0L
        val pieces = ArrayList<Piece>()
        var startFrame = 0
        var cuts = 0

        fun flush() {
            if (bufPos > 0) { out.write(buf, 0, bufPos); bufPos = 0 }
            out.flush()
        }

        fun emitPiece(fromFrame: Int, toFrame: Int) {
            val loud = (fromFrame until minOf(toFrame, rms.size)).maxOfOrNull { rms[it] } ?: 0f
            val start = fromFrame.toLong() * FRAME
            val count = (minOf(toFrame.toLong() * FRAME, written) - start).toInt()
            if (loud > 0.004f && count > RATE / 2) {
                val p = Piece(pieces.size, start, count)
                pieces.add(p)
                flush()
                onPiece(p)
            }
        }

        // Shortest and longest piece, in 100 ms frames, for the n-th cut.
        fun limits(k: Int): Pair<Int, Int> = when (k) {
            0 -> 70 to 120
            1 -> 140 to 220
            else -> 180 to 290
        }

        fun cut(final: Boolean) {
            while (true) {
                val (mn, mx) = limits(cuts)
                val avail = rms.size - startFrame
                if (avail <= 0) return
                if (avail <= mx) {
                    if (final) { emitPiece(startFrame, rms.size); startFrame = rms.size }
                    return
                }
                var best = startFrame + (mn + mx) / 2
                var bestE = Float.MAX_VALUE
                for (f in (startFrame + mn) until (startFrame + mx)) {
                    val e = (rms[f - 1] + rms[f] + rms[f + 1]) / 3f
                    if (e < bestE) { bestE = e; best = f }
                }
                emitPiece(startFrame, best)
                startFrame = best
                cuts++
            }
        }

        // Streaming resampler with a gentle low-pass in front (one pole near 7 kHz).
        var step = inRate / RATE.toDouble()
        var lpA = (1 - exp(-2 * Math.PI * 7000.0 / inRate)).toFloat()
        var lp = 0f
        var prev = 0f
        var n = -1L
        var t = 0.0

        fun emit(y: Float) {
            val v = (y.coerceIn(-1f, 1f) * 32767f).toInt()
            buf[bufPos] = (v and 0xFF).toByte()
            buf[bufPos + 1] = ((v shr 8) and 0xFF).toByte()
            bufPos += 2
            if (bufPos == buf.size) { out.write(buf, 0, bufPos); bufPos = 0 }
            written++
            frameSum += y * y; frameN++
            if (frameN == FRAME) {
                rms.add(sqrt(frameSum / FRAME).toFloat()); frameSum = 0.0; frameN = 0
                cut(false)
            }
        }

        fun push(x0: Float) {
            val x = if (step > 1.05) { lp += lpA * (x0 - lp); lp } else x0
            n++
            if (n == 0L) prev = x
            while (t <= n) {
                val y = if (n == 0L) x else prev + (x - prev) * (t - (n - 1)).toFloat()
                emit(y)
                t += step
            }
            prev = x
        }

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (cancelled()) throw kotlinx.coroutines.CancellationException("stopped")
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val time = ex.sampleTime
                            codec.queueInputBuffer(ii, 0, size, time, 0)
                            if (totalUs > 0) onProgress((time.toFloat() / totalUs).coerceIn(0f, 1f))
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) inRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        isFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        step = inRate / RATE.toDouble()
                        lpA = (1 - exp(-2 * Math.PI * 7000.0 / inRate)).toFloat()
                    }
                    oi >= 0 -> {
                        val buf = codec.getOutputBuffer(oi)
                        if (buf != null && info.size > 0) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val b = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
                            val ch = channels.coerceAtLeast(1)
                            if (isFloat) {
                                val fb = b.asFloatBuffer()
                                val frames = fb.remaining() / ch
                                for (i in 0 until frames) {
                                    var s = 0f
                                    for (c in 0 until ch) s += fb.get()
                                    push(s / ch)
                                }
                            } else {
                                val sb = b.asShortBuffer()
                                val frames = sb.remaining() / ch
                                for (i in 0 until frames) {
                                    var s = 0f
                                    for (c in 0 until ch) s += sb.get() / 32768f
                                    push(s / ch)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            if (frameN > 0) rms.add(sqrt(frameSum / frameN).toFloat())
            cut(true)
            flush()
        } finally {
            runCatching { out.close() }
            runCatching { codec.stop() }
            codec.release()
            ex.release()
        }
        onProgress(1f)
        return Pcm(tmp, written, rms.toFloatArray(), pieces)
    }

    /**
     * Cuts the recording into pieces of about 25 seconds (never over 29), each cut at
     * the quietest moment nearby, so no word is cut in half. Silent pieces are left out.
     */
    fun split(pcm: Pcm): List<Piece> {
        val rms = pcm.rms
        val total = rms.size
        val pieces = ArrayList<Piece>()
        var startFrame = 0
        val minLen = 180
        val maxLen = 290
        while (startFrame < total) {
            val left = total - startFrame
            val endFrame = if (left <= maxLen) total else {
                var best = startFrame + 250
                var bestE = Float.MAX_VALUE
                for (f in (startFrame + minLen) until (startFrame + maxLen)) {
                    val e = (rms[f - 1] + rms[f] + rms.getOrElse(f + 1) { rms[f] }) / 3f
                    if (e < bestE) { bestE = e; best = f }
                }
                best
            }
            val loud = (startFrame until endFrame).maxOfOrNull { rms[it] } ?: 0f
            val start = startFrame.toLong() * FRAME
            val count = (minOf(endFrame.toLong() * FRAME, pcm.samples) - start).toInt()
            if (loud > 0.004f && count > RATE / 2) pieces.add(Piece(pieces.size, start, count))
            startFrame = endFrame
        }
        return pieces
    }

    /** A long stretch of the converted recording as .m4a, read from disk bit by bit (for Gemini). */
    fun encodeM4aFromFile(pcmFile: File, start: Long, count: Long, tmp: File): ByteArray {
        RandomAccessFile(pcmFile, "r").use { raf ->
            raf.seek(start * 2)
            var left = count
            val chunk = ByteArray(32_768)
            return encodeM4aStream(tmp) { dst ->
                val want = minOf(dst.size.toLong(), left).toInt()
                if (want <= 0) return@encodeM4aStream 0
                var got = 0
                while (got < want * 2) {
                    val n = raf.read(chunk, 0, minOf(chunk.size, want * 2 - got))
                    if (n <= 0) break
                    ByteBuffer.wrap(chunk, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(dst, got / 2, n / 2)
                    got += n
                }
                left -= got / 2
                got / 2
            }
        }
    }

    /** A piece as AAC in an .m4a box (about 4 KB a second). */
    fun encodeM4a(samples: ShortArray, tmp: File): ByteArray {
        var pos = 0
        return encodeM4aStream(tmp) { dst ->
            val n = minOf(dst.size, samples.size - pos)
            if (n > 0) System.arraycopy(samples, pos, dst, 0, n)
            pos += maxOf(n, 0)
            maxOf(n, 0)
        }
    }

    /** Encodes 16 kHz mono samples that [read] fills into its array (returning how many, 0 at the end). */
    private fun encodeM4aStream(tmp: File, read: (ShortArray) -> Int): ByteArray {
        val mime = MediaFormat.MIMETYPE_AUDIO_AAC
        val fmt = MediaFormat.createAudioFormat(mime, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val enc = MediaCodec.createEncoderByType(mime)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val mux = MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIdx = -1
        var muxing = false
        val info = MediaCodec.BufferInfo()
        var pos = 0L
        var scratch = ShortArray(0)
        var inputDone = false
        var done = false
        try {
            while (!done) {
                if (!inputDone) {
                    val ii = enc.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = enc.getInputBuffer(ii)!!
                        buf.clear()
                        val room = buf.remaining() / 2
                        if (scratch.size != room) scratch = ShortArray(room)
                        val n = read(scratch)
                        val timeUs = pos * 1_000_000L / RATE
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(scratch, 0, n)
                            enc.queueInputBuffer(ii, 0, n * 2, timeUs, 0)
                            pos += n
                        }
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIdx = mux.addTrack(enc.outputFormat)
                    mux.start(); muxing = true
                } else if (oi >= 0) {
                    val buf = enc.getOutputBuffer(oi)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxing) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        mux.writeSampleData(trackIdx, buf, info)
                    }
                    enc.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
            }
        } finally {
            runCatching { enc.stop() }
            enc.release()
            if (muxing) runCatching { mux.stop() }
            runCatching { mux.release() }
        }
        return tmp.readBytes().also { tmp.delete() }
    }

    /** A piece as plain 16-bit WAV (bigger, used only if the cloud refuses .m4a). */
    fun encodeWav(samples: ShortArray): ByteArray {
        val data = samples.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + data); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
        b.putInt(RATE); b.putInt(RATE * 2); b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(data)
        for (s in samples) b.putShort(s)
        return b.array()
    }
}
