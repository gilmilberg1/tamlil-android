package app.tamlil

import android.net.Uri

/** Where a recording came from, guessed from its folder. */
enum class Source(val label: String) {
    Recorder("מקליט"),
    Calls("שיחות"),
    WhatsApp("וואטסאפ"),
    Telegram("טלגרם"),
    Downloads("הורדות"),
    Picked("תיקיות שבחרת"),
    Shared("שותף"),
    Other("אחר"),
}

/** One audio file on the phone. [key] is stable: a file path, or a content uri. */
data class Recording(
    val key: String,
    val uri: Uri,
    val name: String,
    val folder: String,
    val ext: String,
    val sizeBytes: Long,
    val modified: Long,
    val source: Source,
    val durationMs: Long = 0,
    /** The file's own name, as it is on the phone. */
    val fileName: String = "",
)

data class Segment(val start: Double, val end: Double, val text: String)

data class Transcript(
    val id: String,
    val key: String,
    val uri: String,
    val title: String,
    val ext: String,
    val durationMs: Long,
    val created: Long,
    val segments: List<Segment>,
    /** "gemini" or "whisper": which engine wrote this text. */
    val engine: String = "whisper",
) {
    val text: String get() = segments.joinToString(" ") { it.text }
    val words: Int get() = text.split(Regex("\\s+")).count { it.isNotBlank() }
}

val AUDIO_EXTS = setOf("amr", "awb", "m4a", "mp3", "aac", "opus", "ogg", "oga", "wav", "3gp", "3ga", "flac", "wma", "mp4a", "weba", "webm", "mka")

fun sourceFor(path: String): Source {
    val p = path.lowercase()
    return when {
        "call_rec" in p || "/call" in p || "callrecord" in p || "phonerecord" in p -> Source.Calls
        "whatsapp" in p -> Source.WhatsApp
        "telegram" in p -> Source.Telegram
        "sound_recorder" in p || "recorder" in p || "/recordings" in p || "voice recorder" in p || "soundrecord" in p -> Source.Recorder
        "/download" in p -> Source.Downloads
        else -> Source.Other
    }
}

/** A friendlier name than the raw file name, where the pattern is known. */
fun displayName(fileName: String, source: Source): String {
    val base = fileName.substringBeforeLast('.')
    if (base.startsWith("PTT-") || base.startsWith("AUD-")) return "הודעה קולית"
    if (source == Source.Telegram && base.startsWith("audio_")) return "הודעה קולית"
    return base.replace('_', ' ').trim().ifEmpty { fileName }
}
