package japreader.reader

import android.content.Context
import japreader.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * How hard a text is, by JLPT level ([Jlpt.estimate]): worked out once per text and
 * kept (shared prefs "jlpt", level × 1000 + share of N5–N4 words), keyed by the
 * text's address, or its library id when it has none. Needs no dictionary.
 */
object Difficulty {
    private val lock = Mutex()
    private val _scores = MutableStateFlow<Map<String, Jlpt.Estimate>>(emptyMap())
    val scores: StateFlow<Map<String, Jlpt.Estimate>> = _scores
    private var loaded = false
    private var jlpt: Jlpt? = null

    private fun prefs(c: Context) = c.getSharedPreferences("jlpt", Context.MODE_PRIVATE)

    fun key(doc: Doc) = doc.url ?: "doc:${doc.id}"

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        c.getSharedPreferences("difficulty", Context.MODE_PRIVATE).edit().clear().apply() // the earlier rare-word scores
        _scores.value = prefs(c).all.mapNotNull { (k, v) ->
            (v as? Int)?.let { k to Jlpt.Estimate(it / 1000, 0, it % 1000) }
        }.toMap()
    }

    /** Works out [key]'s level unless known. */
    suspend fun measure(c: Context, key: String, paragraphs: () -> List<String>) = lock.withLock {
        load(c)
        if (key in _scores.value) return@withLock
        val estimate = withContext(Dispatchers.Default) {
            val j = jlpt ?: Jlpt(c.assets.open("jlpt.tsv").use { it.readBytes().decodeToString() }).also { jlpt = it }
            j.estimate(paragraphs().flatMap { Engine.furigana.words(it) })
        } ?: return@withLock
        prefs(c).edit().putInt(key, estimate.level * 1000 + estimate.easy).apply()
        _scores.value = _scores.value + (key to estimate)
    }
}
