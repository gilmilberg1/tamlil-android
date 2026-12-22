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
class Pcm(val file: File, val samples: Long, val rms: FloatArray) {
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
     */
    fun decode(context: Context, uri: Uri, tmp: File, cancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {}): Pcm {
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

        val out = BufferedOutputStream(FileOutputStream(tmp), 1 shl 16)
        val rms = ArrayList<Float>()
        var frameSum = 0.0
        var frameN = 0
        var written = 0L
        val outBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)

        // Streaming resampler with a gentle low-pass in front (one pole near 7 kHz).
        var step = inRate / RATE.toDouble()
        var lpA = (1 - exp(-2 * Math.PI * 7000.0 / inRate)).toFloat()
        var lp = 0f
        var prev = 0f
        var n = -1L
        var t = 0.0

        fun emit(y: Float) {
            val s = (y.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            outBytes.clear(); outBytes.putShort(s)
            out.write(outBytes.array(), 0, 2)
            written++
            frameSum += y * y; frameN++
            if (frameN == FRAME) { rms.add(sqrt(frameSum / FRAME).toFloat()); frameSum = 0.0; frameN = 0 }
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
        } finally {
            out.close()
            runCatching { codec.stop() }
            codec.release()
            ex.release()
        }
        if (frameN > 0) rms.add(sqrt(frameSum / frameN).toFloat())
        onProgress(1f)
        return Pcm(tmp, written, rms.toFloatArray())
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

    /** A piece as AAC in an .m4a box (about 4 KB a second). */
    fun encodeM4a(samples: ShortArray, tmp: File): ByteArray {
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
        var pos = 0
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
                        val n = minOf(room, samples.size - pos)
                        val timeUs = pos * 1_000_000L / RATE
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val bb = buf.order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until n) bb.putShort(samples[pos + i])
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
