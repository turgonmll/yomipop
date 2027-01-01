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
    /** How far into that paragraph you had scrolled, as a share of its height (0–1). */
    val offset: Float = 0f,
    /** The page's own picture (its link-preview image), shown above the title. */
    val picture: String? = null,
    /** A book (a .txt file, an Aozora Bunko story): listed under Books, not Web. */
    val book: Boolean = false,
    /** The author's readings (Aozora Bunko's 漢字《かんじ》), by paragraph index: shown instead of guessed ones. */
    val ruby: Map<Int, List<japreader.core.text.RubySpan>> = emptyMap(),
    /** Paragraphs that are chapter headings (for ⋮ → Chapters). */
    val headings: List<Int> = emptyList(),
    /** When you last opened it (for "Continue reading"); 0 = never. */
    val lastRead: Long = 0,
    /** The address of the next chapter (Kakuyomu novels), for the button at the end. */
    val next: String? = null,
) {
    /** What the library list shows as the name. */
    val displayTitle: String get() = title.ifBlank { paragraphs.firstOrNull()?.take(40) ?: "" }

    companion object {
        fun fromText(text: String, title: String = "", url: String? = null, site: String? = null): Doc {
            val now = System.currentTimeMillis()
            return Doc(now, title.trim(), url, site, now, splitParagraphs(text))
        }

        fun splitParagraphs(text: String): List<String> =
            text.replace("\r", "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { splitLong(it) }

        /**
         * A very long paragraph (a whole story without line breaks) split at sentence ends
         * into pieces of about [max] characters: one huge block is slow to lay out and to tap.
         */
        fun splitLong(p: String, max: Int = 600): List<String> {
            if (p.length <= max) return listOf(p)
            val out = ArrayList<String>()
            var start = 0
            while (p.length - start > max) {
                var cut = -1
                for (i in start + max / 2 until start + max) {
                    if (p[i] in "。！？!?") {
                        cut = i + 1
                        while (cut < p.length && p[cut] in "」』）)") cut++
                        break
                    }
                }
                if (cut < 0) cut = start + max
                out += p.substring(start, cut).trim()
                start = cut
            }
            out += p.substring(start).trim()
            return out.filter { it.isNotEmpty() }
        }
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
        // The same page saved again replaces the copies you have (keeping your place if the text is unchanged).
        val copies = doc.url?.let { url -> _docs.value.filter { it.id != doc.id && it.url == url } }.orEmpty()
        val same = copies.firstOrNull()
        val saved = if (same == null) doc.copy(saved = true) else doc.copy(
            id = same.id, created = same.created, saved = true,
            position = if (same.paragraphs == doc.paragraphs) same.position else doc.position,
            offset = if (same.paragraphs == doc.paragraphs) same.offset else doc.offset,
        )
        val gone = copies.map { it.id }.toSet() - saved.id
        _docs.value = (listOf(saved) + _docs.value.filter { it.id != saved.id && it.id !in gone }).sortedByDescending { it.created }
        if (gone.isNotEmpty()) scope.launch { gone.forEach { File(dir, "$it.json").delete() } }
        scope.launch { write(saved) }
        return saved
    }

    fun delete(id: Long) {
        _docs.value = _docs.value.filter { it.id != id }
        scope.launch { File(dir, "$id.json").delete() }
    }

    /** Remembers that you opened it now, for "Continue reading". */
    fun markRead(id: Long) {
        val doc = _docs.value.firstOrNull { it.id == id } ?: return
        val updated = doc.copy(lastRead = System.currentTimeMillis())
        _docs.value = _docs.value.map { if (it.id == id) updated else it }
        scope.launch { write(updated) }
    }

    fun setPosition(id: Long, position: Int, offset: Float = 0f) {
        val doc = _docs.value.firstOrNull { it.id == id } ?: return
        if (doc.position == position && kotlin.math.abs(doc.offset - offset) < 0.005f) return
        val updated = doc.copy(position = position, offset = offset, lastRead = System.currentTimeMillis())
        _docs.value = _docs.value.map { if (it.id == id) updated else it }
        scope.launch { write(updated) }
    }

    private fun write(doc: Doc) {
        japreader.writeSafely(File(dir, "${doc.id}.json"), toJson(doc).toString())
    }

    internal fun toJson(d: Doc) = JSONObject()
        .put("id", d.id).put("title", d.title).put("url", d.url ?: JSONObject.NULL)
        .put("site", d.site ?: JSONObject.NULL).put("created", d.created)
        .put("position", d.position).put("offset", d.offset.toDouble()).put("paragraphs", JSONArray(d.paragraphs))
        .put("picture", d.picture ?: JSONObject.NULL).put("saved", d.saved).put("book", d.book)
        .put("next", d.next ?: JSONObject.NULL)
        .put("lastRead", d.lastRead).put("headings", JSONArray(d.headings))
        .put("ruby", JSONObject().apply {
            for ((p, spans) in d.ruby) put(p.toString(), JSONArray(spans.map { JSONArray(listOf(it.start, it.end, it.reading)) }))
        })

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
            offset = o.optDouble("offset", 0.0).toFloat().takeIf { it.isFinite() } ?: 0f,
            picture = o.optString("picture").takeIf { !o.isNull("picture") && it.startsWith("http") },
            book = o.optBoolean("book", false),
            lastRead = o.optLong("lastRead"),
            next = o.optString("next").takeIf { !o.isNull("next") && it.startsWith("https://") },
            headings = o.optJSONArray("headings")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty(),
            ruby = o.optJSONObject("ruby")?.let { r ->
                r.keys().asSequence().associate { k ->
                    val a = r.getJSONArray(k)
                    k.toInt() to List(a.length()) { i ->
                        val s = a.getJSONArray(i)
                        japreader.core.text.RubySpan(s.getInt(0), s.getInt(1), s.getString(2))
                    }
                }
            }.orEmpty(),
        )
    }
}
