package japreader

import android.content.Context
import japreader.core.text.JapaneseText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Text looked up in the popup (selection menu, Share, tile, auto-popup), newest first; at most [MAX]. */
object LookupHistory {
    data class Entry(val text: String, val time: Long)

    private const val MAX = 100
    private const val MAX_CHARS = 300
    private lateinit var file: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries

    fun init(context: Context) {
        file = File(context.filesDir, "history.json")
        if (!file.exists()) return
        _entries.value = runCatching {
            val a = JSONArray(file.readText())
            List(a.length()) { a.getJSONObject(it).let { o -> Entry(o.getString("text"), o.getLong("time")) } }
        }.getOrElse {
            // Keep an unreadable file rather than overwrite it on the next lookup.
            file.renameTo(File(file.path + ".broken-${System.currentTimeMillis()}"))
            emptyList()
        }
    }

    fun add(text: String) {
        val t = text.trim().take(MAX_CHARS)
        if (t.isEmpty() || !JapaneseText.hasJapanese(t)) return
        _entries.value = (listOf(Entry(t, System.currentTimeMillis())) + _entries.value.filter { it.text != t }).take(MAX)
        save()
    }

    fun clear() {
        _entries.value = emptyList()
        save()
    }

    private fun save() {
        val snapshot = _entries.value
        scope.launch {
            val a = JSONArray()
            snapshot.forEach { a.put(JSONObject().put("text", it.text).put("time", it.time)) }
            writeSafely(file, a.toString())
        }
    }
}
