package japreader.reader

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A text to read. [saved] texts live in the library (one JSON file each in
 * filesDir/library); articles and shared text stay unsaved until you tap Save.
 * [title] may be empty for pasted text.
 */
data class Doc(
    val id: Long,
    val title: String,
    val url: String?,
    val site: String?,
    val created: Long,
    val paragraphs: List<String>,
    val saved: Boolean = false,
    /** Index of the first paragraph on screen when you last left it. */
    val position: Int = 0,
    /** The page's own picture (its link-preview image), shown above the title. */
    val picture: String? = null,
) {
    /** What the library list shows as the name. */
    val displayTitle: String get() = title.ifBlank { paragraphs.firstOrNull()?.take(40) ?: "" }

    companion object {
        fun fromText(text: String, title: String = "", url: String? = null, site: String? = null): Doc {
            val now = System.currentTimeMillis()
            return Doc(now, title.trim(), url, site, now, splitParagraphs(text))
        }

        fun splitParagraphs(text: String): List<String> =
            text.replace("\r", "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

object Library {
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _docs = MutableStateFlow<List<Doc>>(emptyList())
    /** Saved texts, newest first. */
    val docs: StateFlow<List<Doc>> = _docs

    fun init(context: Context) {
        dir = File(context.filesDir, "library").apply { mkdirs() }
        scope.launch {
            val loaded = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
                .mapNotNull { f -> runCatching { fromJson(JSONObject(f.readText())) }.getOrNull() }
            // Keep anything saved while loading (it is newer than its file).
            val current = _docs.value
            _docs.value = (current + loaded.filter { d -> current.none { it.id == d.id } }).sortedByDescending { it.created }
        }
    }

    /** Saves [doc] and returns the saved copy. */
    fun save(doc: Doc): Doc {
        val saved = doc.copy(saved = true)
        _docs.value = (listOf(saved) + _docs.value.filter { it.id != saved.id }).sortedByDescending { it.created }
        scope.launch { write(saved) }
        return saved
    }

    fun delete(id: Long) {
        _docs.value = _docs.value.filter { it.id != id }
        scope.launch { File(dir, "$id.json").delete() }
    }

    fun setPosition(id: Long, position: Int) {
        val doc = _docs.value.firstOrNull { it.id == id } ?: return
        if (doc.position == position) return
        val updated = doc.copy(position = position)
        _docs.value = _docs.value.map { if (it.id == id) updated else it }
        scope.launch { write(updated) }
    }

    private fun write(doc: Doc) {
        japreader.writeSafely(File(dir, "${doc.id}.json"), toJson(doc).toString())
    }

    internal fun toJson(d: Doc) = JSONObject()
        .put("id", d.id).put("title", d.title).put("url", d.url ?: JSONObject.NULL)
        .put("site", d.site ?: JSONObject.NULL).put("created", d.created)
        .put("position", d.position).put("paragraphs", JSONArray(d.paragraphs))
        .put("picture", d.picture ?: JSONObject.NULL).put("saved", d.saved)

    internal fun fromJson(o: JSONObject): Doc {
        val paras = o.getJSONArray("paragraphs")
        return Doc(
            id = o.getLong("id"),
            title = o.optString("title"),
            url = o.optString("url").takeIf { !o.isNull("url") && it.isNotEmpty() },
            site = o.optString("site").takeIf { !o.isNull("site") && it.isNotEmpty() },
            created = o.getLong("created"),
            paragraphs = List(paras.length()) { paras.getString(it) },
            saved = o.optBoolean("saved", true),
            position = o.optInt("position"),
            picture = o.optString("picture").takeIf { !o.isNull("picture") && it.startsWith("http") },
        )
    }
}
