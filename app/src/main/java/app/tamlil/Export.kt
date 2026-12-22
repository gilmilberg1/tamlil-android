package app.tamlil

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Turns a transcript into plain text or a right-to-left Word file, to share or save. */
object Export {
    enum class Kind(val ext: String, val mime: String) {
        Text("txt", "text/plain"),
        Word("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    }

    fun plain(t: Transcript): String = t.segments.joinToString("\n") { it.text }

    private fun fileName(t: Transcript, k: Kind): String =
        t.title.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "תמלול" } + "." + k.ext

    fun bytes(t: Transcript, k: Kind): ByteArray = when (k) {
        Kind.Text -> plain(t).toByteArray()
        Kind.Word -> docx(t)
    }

    fun shareText(context: Context, t: Transcript) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, plain(t)).putExtra(Intent.EXTRA_SUBJECT, t.title)
        context.startActivity(Intent.createChooser(i, "שתף תמלול"))
    }

    fun shareFile(context: Context, t: Transcript, k: Kind) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, fileName(t, k))
        f.writeBytes(bytes(t, k))
        val uri: Uri = FileProvider.getUriForFile(context, "app.tamlil.files", f)
        val i = Intent(Intent.ACTION_SEND).setType(k.mime)
            .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, t.title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(i, "שתף קובץ"))
    }

    /** Saves into Downloads/Tamlil; returns true when written. */
    fun save(context: Context, t: Transcript, k: Kind): Boolean = runCatching {
        val name = fileName(t, k)
        val data = bytes(t, k)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, k.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tamlil")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { it.write(data) } ?: return false
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Tamlil").apply { mkdirs() }
            File(dir, name).writeBytes(data)
        }
        true
    }.getOrDefault(false)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun para(text: String, bold: Boolean = false, size: Int = 24, color: String? = null): String {
        val rpr = buildString {
            append("<w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\"/>")
            if (bold) append("<w:b/><w:bCs/>")
            if (color != null) append("<w:color w:val=\"$color\"/>")
            append("<w:sz w:val=\"$size\"/><w:szCs w:val=\"$size\"/><w:rtl/></w:rPr>")
        }
        return "<w:p><w:pPr><w:bidi/><w:jc w:val=\"right\"/><w:spacing w:after=\"120\"/></w:pPr>" +
            "<w:r>$rpr<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
    }

    private fun stamp(sec: Double): String {
        val s = sec.toInt()
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** A minimal .docx: title, then one right-to-left paragraph per piece of speech, with its time. */
    fun docx(t: Transcript): ByteArray {
        val body = StringBuilder()
        body.append(para(t.title, bold = true, size = 32))
        t.segments.forEach { s ->
            body.append(
                "<w:p><w:pPr><w:bidi/><w:jc w:val=\"right\"/><w:spacing w:after=\"120\"/></w:pPr>" +
                    "<w:r><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\"/><w:color w:val=\"7A68B8\"/><w:sz w:val=\"18\"/><w:szCs w:val=\"18\"/><w:rtl/></w:rPr>" +
                    "<w:t xml:space=\"preserve\">${stamp(s.start)}  </w:t></w:r>" +
                    "<w:r><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\"/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/><w:rtl/></w:rPr>" +
                    "<w:t xml:space=\"preserve\">${esc(s.text)}</w:t></w:r></w:p>"
            )
        }
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
            body + "<w:sectPr><w:bidi/></w:sectPr></w:body></w:document>"
        val types = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "</Types>"
        val rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
            "</Relationships>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry()
            }
            put("[Content_Types].xml", types)
            put("_rels/.rels", rels)
            put("word/document.xml", document)
        }
        return out.toByteArray()
    }
}
