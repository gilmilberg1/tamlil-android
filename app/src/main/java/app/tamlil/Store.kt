package app.tamlil

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Transcripts are kept as small JSON files inside the app; nothing leaves the phone but audio pieces. */
class Store(private val context: Context) {
    private val dir = File(context.filesDir, "transcripts").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("tamlil", Context.MODE_PRIVATE)

    val deviceId: String
        get() = prefs.getString("device", null) ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString("device", it).apply()
        }

    var accessAsked: Boolean
        get() = prefs.getBoolean("access_asked", false)
        set(v) = prefs.edit().putBoolean("access_asked", v).apply()

    /** Folders gil picked with Android's folder picker (tree uris, kept across restarts). */
    var pickedTrees: List<String>
        get() = prefs.getString("trees", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("trees", v.joinToString("\n")).apply()

    fun save(t: Transcript) {
        val o = JSONObject()
            .put("id", t.id).put("key", t.key).put("uri", t.uri).put("title", t.title).put("ext", t.ext)
            .put("duration", t.durationMs).put("created", t.created).put("engine", t.engine)
        val a = JSONArray()
        t.segments.forEach { a.put(JSONObject().put("s", it.start).put("e", it.end).put("t", it.text)) }
        o.put("segments", a)
        File(dir, "${t.id}.json").writeText(o.toString())
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    fun all(): List<Transcript> = (dir.listFiles() ?: emptyArray())
        .filter { it.extension == "json" }
        .mapNotNull { f -> runCatching { parse(JSONObject(f.readText())) }.getOrNull() }
        .sortedByDescending { it.created }

    private fun parse(o: JSONObject): Transcript {
        val a = o.getJSONArray("segments")
        val segs = (0 until a.length()).map { i ->
            val s = a.getJSONObject(i)
            Segment(s.getDouble("s"), s.getDouble("e"), s.getString("t"))
        }
        return Transcript(
            o.getString("id"), o.getString("key"), o.getString("uri"), o.getString("title"),
            o.optString("ext"), o.optLong("duration"), o.getLong("created"), segs,
            o.optString("engine", "whisper"),
        )
    }

    /** Lengths of recordings, so the list does not have to open every file each time. */
    private val durPrefs = context.getSharedPreferences("durations", Context.MODE_PRIVATE)
    fun cachedDuration(key: String, modified: Long): Long? {
        val v = durPrefs.getString(key, null) ?: return null
        val (m, d) = v.split(':').let { (it.getOrNull(0)?.toLongOrNull() ?: -1) to (it.getOrNull(1)?.toLongOrNull() ?: 0) }
        return if (m == modified) d else null
    }

    fun putDurations(map: Map<String, Pair<Long, Long>>) {
        val e = durPrefs.edit()
        map.forEach { (k, v) -> e.putString(k, "${v.first}:${v.second}") }
        e.apply()
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString().take(12)
        fun uriOf(s: String): Uri = Uri.parse(s)
    }
}
