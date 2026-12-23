package app.tamlil

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The transcription service in gil's Cloudflare account (Workers AI, Whisper large v3 turbo). */
object Api {
    const val BASE = "https://tamlil.gilmilberg1.workers.dev"

    class Refused(val code: Int, val error: String, val left: Int?) : IOException("$code $error")

    data class Answer(val segments: List<Segment>, val left: Int?, val engine: String?)

    /** Whisper minutes left today (the fallback), and which engine transcribes now. */
    data class Quota(val left: Int?, val engine: String)

    fun transcribe(device: String, seconds: Double, audio: ByteArray, contentType: String): Answer =
        post("transcribe", device, seconds, audio, contentType, 90_000)

    /** One request for up to 25 minutes, to Gemini, for the final text. */
    fun transcribeFull(device: String, seconds: Double, audio: ByteArray): Answer =
        post("transcribe-full", device, seconds, audio, "audio/mp4", 300_000)

    private fun post(path: String, device: String, seconds: Double, audio: ByteArray, contentType: String, readMs: Int): Answer {
        val secs = kotlin.math.ceil(seconds).toInt().coerceAtLeast(1)
        val c = URL("$BASE/$path?device=$device&seconds=$secs").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15_000
        c.readTimeout = readMs
        c.setRequestProperty("content-type", contentType)
        c.setFixedLengthStreamingMode(audio.size)
        try {
            c.outputStream.use { it.write(audio) }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val o = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
            if (code !in 200..299) {
                throw Refused(code, o.optString("error", "http_$code"), if (o.has("left")) o.optInt("left") else null)
            }
            val a = o.optJSONArray("segments")
            val segs = ArrayList<Segment>()
            if (a != null && a.length() > 0) {
                for (i in 0 until a.length()) {
                    val s = a.getJSONObject(i)
                    segs.add(Segment(s.optDouble("start"), s.optDouble("end"), s.optString("text")))
                }
            } else {
                val t = o.optString("text").trim()
                if (t.isNotEmpty()) segs.add(Segment(0.0, seconds, t))
            }
            return Answer(segs, if (o.has("left")) o.optInt("left") else null, o.optString("engine").ifEmpty { null })
        } finally {
            c.disconnect()
        }
    }

    fun quota(): Quota? = runCatching {
        val c = URL("$BASE/quota").openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            Quota(if (o.has("left")) o.optInt("left") else null, o.optString("engine", "whisper"))
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}
