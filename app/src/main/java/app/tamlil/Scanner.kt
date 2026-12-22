package app.tamlil

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * Finds every audio file on the phone. With "all files" access it walks the whole
 * storage (so it also finds WhatsApp voice notes and call recordings that other
 * apps cannot see); without it, it asks Android's media list. Folders picked with
 * Android's folder picker are always added.
 */
class Scanner(private val context: Context, private val store: Store) {

    fun hasAllFiles(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    fun scan(): List<Recording> {
        val out = LinkedHashMap<String, Recording>()
        if (hasAllFiles()) {
            walk(Environment.getExternalStorageDirectory(), 0, out)
        } else {
            runCatching { mediaStore(out) }
        }
        for (tree in store.pickedTrees) {
            runCatching {
                val root = DocumentFile.fromTreeUri(context, Uri.parse(tree)) ?: return@runCatching
                walkTree(root, root.name ?: "", 0, out)
            }
        }
        return out.values.sortedByDescending { it.modified }
    }

    private fun walk(dir: File, depth: Int, out: MutableMap<String, Recording>) {
        if (depth > 10) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            val name = f.name
            if (f.isDirectory) {
                if (name.startsWith(".")) continue
                val rel = f.absolutePath.lowercase()
                if (rel.endsWith("/android/data") || rel.endsWith("/android/obb")) continue
                walk(f, depth + 1, out)
            } else {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in AUDIO_EXTS || f.length() < 512) continue
                val path = f.absolutePath
                val src = sourceFor(path)
                out[path] = Recording(
                    key = path, uri = Uri.fromFile(f), name = displayName(name, src),
                    folder = f.parentFile?.absolutePath ?: "", ext = ext, sizeBytes = f.length(),
                    modified = f.lastModified(), source = src,
                    durationMs = store.cachedDuration(path, f.lastModified()) ?: 0, fileName = name,
                )
            }
        }
    }

    private fun mediaStore(out: MutableMap<String, Recording>) {
        val coll = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        @Suppress("DEPRECATION")
        val cols = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.DURATION,
        )
        context.contentResolver.query(coll, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: continue
                val path = c.getString(2) ?: ""
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in AUDIO_EXTS) continue
                val uri = ContentUris.withAppendedId(coll, id)
                val src = sourceFor(path)
                val key = path.ifEmpty { uri.toString() }
                out[key] = Recording(
                    key = key, uri = uri, name = displayName(name, src), folder = File(path).parent ?: "",
                    ext = ext, sizeBytes = c.getLong(3), modified = c.getLong(4) * 1000, source = src,
                    durationMs = c.getLong(5), fileName = name,
                )
            }
        }
    }

    private fun walkTree(dir: DocumentFile, label: String, depth: Int, out: MutableMap<String, Recording>) {
        if (depth > 6) return
        for (f in dir.listFiles()) {
            val name = f.name ?: continue
            if (f.isDirectory) {
                if (!name.startsWith(".")) walkTree(f, label, depth + 1, out)
                continue
            }
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in AUDIO_EXTS) continue
            val key = f.uri.toString()
            if (out.values.any { it.sizeBytes == f.length() && it.name == displayName(name, it.source) }) continue
            val src = sourceFor(label + "/" + name).let { if (it == Source.Other) Source.Picked else it }
            out[key] = Recording(
                key = key, uri = f.uri, name = displayName(name, src), folder = label, ext = ext,
                sizeBytes = f.length(), modified = f.lastModified(), source = src,
                durationMs = store.cachedDuration(key, f.lastModified()) ?: 0, fileName = name,
            )
        }
    }

    /** Fills in missing lengths, a few at a time, and remembers them. */
    fun durations(list: List<Recording>, limit: Int = 400): Map<String, Long> {
        val found = HashMap<String, Long>()
        val cache = HashMap<String, Pair<Long, Long>>()
        for (r in list.filter { it.durationMs <= 0 }.take(limit)) {
            val d = durationOf(r.uri)
            if (d > 0) {
                found[r.key] = d
                cache[r.key] = r.modified to d
            }
        }
        store.putDurations(cache)
        return found
    }

    fun durationOf(uri: Uri): Long {
        val m = MediaMetadataRetriever()
        return try {
            m.setDataSource(context, uri)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            runCatching { m.release() }
        }
    }

    /** A recording for something shared to the app, or opened with it. */
    fun fromUri(uri: Uri): Recording {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "הקלטה"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    size = c.getLong(1)
                }
            }
        }
        val ext = name.substringAfterLast('.', "").lowercase()
        val src = sourceFor(name).let { if (it == Source.Other) Source.Shared else it }
        return Recording(
            key = uri.toString(), uri = uri, name = displayName(name, src), folder = "", ext = ext,
            sizeBytes = size, modified = System.currentTimeMillis(), source = src, durationMs = durationOf(uri), fileName = name,
        )
    }
}
