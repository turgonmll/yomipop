package japreader

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import japreader.core.dict.Glossary
import japreader.core.lookup.TermResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A word saved with ★, with the sentence it was found in. */
data class SavedWord(
    val expression: String,
    val reading: String,
    val meaning: String,
    val sentence: String,
    val source: String?,
    val added: Long,
    /** Review: how many times in a row you knew it (0 = new or forgotten), and when it is next due. */
    val box: Int = 0,
    val due: Long = 0,
) {
    val key get() = "$expression\u0000$reading"
}

/** Where a lookup happened, so a saved word keeps its sentence. */
data class LookupContext(val text: String, val index: Int, val source: String? = null)

/** Saved words (filesDir/words.json), shared by the popup, search and the reader. */
object WordList {
    private lateinit var file: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _words = MutableStateFlow<List<SavedWord>>(emptyList())
    /** Newest first. */
    val words: StateFlow<List<SavedWord>> = _words

    /**
     * Loads right away (the file is small), so a ★ tapped just after start-up can't
     * replace the list. A file that can't be read is kept as words.json.broken-<time>
     * rather than overwritten.
     */
    fun init(context: Context) {
        file = File(context.filesDir, "words.json")
        if (!file.exists()) return
        _words.value = try {
            val a = JSONArray(file.readText())
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                SavedWord(
                    o.getString("expression"), o.getString("reading"), o.getString("meaning"),
                    o.optString("sentence"), o.optString("source").ifEmpty { null }, o.getLong("added"),
                    o.optInt("box"), o.optLong("due"),
                )
            }
        } catch (e: Exception) {
            file.renameTo(File(context.filesDir, "words.json.broken-${System.currentTimeMillis()}"))
            emptyList()
        }
    }

    fun isSaved(words: List<SavedWord>, r: TermResult) = words.any { it.expression == r.expression && it.reading == r.reading }

    fun toggle(r: TermResult, context: LookupContext?) {
        val current = _words.value
        _words.value = if (isSaved(current, r)) {
            current.filterNot { it.expression == r.expression && it.reading == r.reading }
        } else {
            listOf(
                SavedWord(
                    r.expression, r.reading, meaning(r),
                    context?.let { sentenceAround(it.text, it.index) }.orEmpty(),
                    context?.source, System.currentTimeMillis(),
                ),
            ) + current
        }
        save()
    }

    /** Words due for review now, longest waiting first. */
    fun due(words: List<SavedWord>, now: Long = System.currentTimeMillis()) =
        words.filter { it.due <= now }.sortedWith(compareBy({ it.due }, { it.added }))

    /**
     * After a review: knew it → it comes back after 1, 3, 7, 14, 30, then 90 days;
     * didn't → back to the start, due again now (later in this review).
     */
    fun reviewed(word: SavedWord, knew: Boolean) {
        val box = if (knew) (word.box + 1).coerceAtMost(REVIEW_DAYS.size) else 0
        val due = if (knew) System.currentTimeMillis() + REVIEW_DAYS[box - 1] * 86_400_000L else System.currentTimeMillis()
        _words.value = _words.value.map { if (it.key == word.key) it.copy(box = box, due = due) else it }
        save()
    }

    private val REVIEW_DAYS = intArrayOf(1, 3, 7, 14, 30, 90)

    fun delete(word: SavedWord) {
        _words.value = _words.value.filter { it.key != word.key }
        save()
    }

    private fun save() {
        val snapshot = _words.value
        scope.launch {
            val a = JSONArray()
            for (w in snapshot) a.put(
                JSONObject().put("expression", w.expression).put("reading", w.reading).put("meaning", w.meaning)
                    .put("sentence", w.sentence).put("source", w.source ?: "").put("added", w.added)
                    .put("box", w.box).put("due", w.due),
            )
            writeSafely(file, a.toString())
        }
    }

    /** "1. to eat 2. to live on" from the first dictionary's first few senses. */
    private fun meaning(r: TermResult): String {
        val firstDict = r.senses.firstOrNull()?.dictionaryId
        val senses = r.senses.filter { it.dictionaryId == firstDict && "forms" !in it.row.definitionTags }
            .flatMap { Glossary.senses(it.row.glossaryJson) }
            .filter { it.glosses.isNotEmpty() }
            .take(3)
        return if (senses.size == 1) senses[0].glosses.joinToString("; ")
        else senses.mapIndexed { i, s -> "${i + 1}. ${s.glosses.take(3).joinToString("; ")}" }.joinToString(" ")
    }

    /** The sentence of [text] that contains [index]. */
    fun sentenceAround(text: String, index: Int): String {
        val ends = "。！？!?\n"
        val i = index.coerceIn(0, (text.length - 1).coerceAtLeast(0))
        var start = i
        while (start > 0 && text[start - 1] !in ends) start--
        var end = i
        while (end < text.length && text[end] !in ends) end++
        if (end < text.length) end++ // keep the 。
        return text.substring(start, end).trim().take(300)
    }

    /**
     * A tab-separated file (word, reading, meaning, sentence, source) for Anki's
     * File → Import or a spreadsheet, offered through Android's share menu.
     */
    fun exportIntent(context: Context): Intent {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val out = File(dir, "jp-words.tsv")
        fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
        out.writeText(
            _words.value.joinToString("\n", postfix = "\n") { w ->
                listOf(w.expression, w.reading, w.meaning, w.sentence, w.source.orEmpty()).joinToString("\t") { clean(it) }
            },
        )
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", out)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/tab-separated-values")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "Japanese words")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "Export words",
        )
    }
}

/**
 * Write to a temporary file, flush it to storage, then swap it in: a crash leaves the
 * old or the new file. Returns false (and keeps the old file) if it could not save,
 * e.g. when storage is full; saving runs in the background, so this must not throw.
 */
fun writeSafely(file: File, text: String): Boolean {
    val tmp = File(file.path + ".tmp")
    return try {
        java.io.FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray())
            out.fd.sync()
        }
        if (!tmp.renameTo(file)) throw java.io.IOException("rename failed")
        true
    } catch (e: Exception) {
        android.util.Log.w("JPReader", "Could not save ${file.name}", e)
        tmp.delete()
        false
    }
}
