package japreader

import android.app.Application
import android.content.Context
import android.net.Uri
import japreader.core.deinflect.Deinflector
import japreader.core.dict.DictionaryInfo
import japreader.core.dict.SqliteTermStore
import japreader.core.dict.YomitanImporter
import japreader.core.furigana.Furigana
import japreader.core.lookup.Lookup
import japreader.core.lookup.LookupResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.init(this)
        japreader.reader.Library.init(this)
        WordList.init(this)
        LookupHistory.init(this)
        // Auto-popup: give Android 13+ the chance to ask for log access while a screen is in front.
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: android.app.Activity) {
                japreader.lookup.ClipboardWatcherService.onScreenShown()
                japreader.lookup.AutoPopup.ensureRunning(activity)
            }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) {}
            override fun onActivityStarted(activity: android.app.Activity) {}
            override fun onActivityPaused(activity: android.app.Activity) {}
            override fun onActivityStopped(activity: android.app.Activity) {}
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: android.app.Activity) {}
        })
    }
}

/** What the dictionary screen shows while an import runs. */
sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val title: String, val step: String, val fraction: Float?) : ImportState
    data class Failed(val message: String) : ImportState
    data class Done(val title: String) : ImportState
}

/** Dictionaries and lookup, shared by the reader and the popup. */
object Engine {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val importLock = Mutex()

    val store: SqliteTermStore by lazy { SqliteTermStore(app) }
    private val deinflector: Deinflector by lazy {
        Deinflector.fromJson(app.assets.open("ja-transforms.json").use { it.readBytes().decodeToString() })
    }
    private val lookup: Lookup by lazy { Lookup(store, deinflector) }
    /** Word splitter for YomiPop; loading its dictionary takes about a second. */
    val furigana: Furigana by lazy { Furigana() }

    private val _dictionaries = MutableStateFlow<List<DictionaryInfo>>(emptyList())
    val dictionaries: StateFlow<List<DictionaryInfo>> = _dictionaries

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState

    fun init(context: Context) {
        app = context.applicationContext
        // Open the database and parse the rules early, so the first popup is quick.
        scope.launch {
            refreshDictionaries()
            deinflector
        }
    }

    suspend fun lookup(text: String): LookupResult = withContext(Dispatchers.IO) { lookup.lookup(text) }

    /**
     * The word a tap at [index] of [text] lands in (see Lookup.lookupTap): where it starts,
     * and the result. [wordStarts]: the tokenizer's word starts, if already known.
     * [current]: the part shown now, so a second tap inside it narrows the lookup.
     */
    suspend fun lookupAt(text: String, index: Int, wordStarts: List<Int>? = null, current: IntRange? = null): Pair<Int, LookupResult> =
        withContext(Dispatchers.IO) {
            val starts = wordStarts ?: runCatching { furigana.words(text).map { it.start } }.getOrDefault(emptyList())
            lookup.lookupTap(text, index, starts, current)
        }

    /** KANJIDIC entries for the kanji in [text], in text order (empty without a kanji dictionary). */
    suspend fun kanji(text: String): List<japreader.core.dict.KanjiRow> = withContext(Dispatchers.IO) {
        val chars = text.codePoints().toArray().filter(japreader.core.text.JapaneseText::isKanji)
            .map { String(Character.toChars(it)) }.distinct()
        if (chars.isEmpty()) emptyList()
        else store.findKanji(chars).distinctBy { it.row.character }.map { it.row }.sortedBy { chars.indexOf(it.character) }
    }

    /** How common each word is (lower = more common); empty without a frequency dictionary. */
    suspend fun frequencyRanks(words: Collection<String>): Map<String, Int> =
        withContext(Dispatchers.IO) { lookup.frequencyRanks(words) }

    fun refreshDictionaries() {
        scope.launch { _dictionaries.value = store.dictionaries() }
    }

    fun setEnabled(id: Long, enabled: Boolean) = scope.launch {
        store.setEnabled(id, enabled); _dictionaries.value = store.dictionaries()
    }

    fun delete(id: Long) = scope.launch {
        store.deleteDictionary(id); _dictionaries.value = store.dictionaries()
    }

    fun move(id: Long, up: Boolean) = scope.launch {
        val ids = store.dictionaries().map { it.id }.toMutableList()
        val i = ids.indexOf(id)
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in ids.indices) return@launch
        ids[i] = ids[j].also { ids[j] = ids[i] }
        store.setOrder(ids)
        _dictionaries.value = store.dictionaries()
    }

    /** Import a Yomitan .zip the user picked. */
    fun importFromUri(uri: Uri, name: String) = runImport(name) { file ->
        app.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
            ?: error("Could not open the file")
    }

    /** Download a dictionary .zip, then import it. */
    fun importFromUrl(url: String, name: String) = runImport(name) { file ->
        val conn = openHttp(url, readTimeoutMs = 60_000)
        try {
            if (conn.responseCode != 200) error("Download failed: HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 }
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        _importState.value = ImportState.Running(
                            name, "Downloading %.1f MB".format(done / 1e6), total?.let { done.toFloat() / it },
                        )
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun runImport(name: String, fetch: (File) -> Unit) = scope.launch {
        importLock.withLock {
            val file = File(app.cacheDir, "import.zip")
            try {
                _importState.value = ImportState.Running(name, "Preparing", null)
                fetch(file)
                val id = YomitanImporter(store).import(file) { done, total ->
                    _importState.value = ImportState.Running(name, "Importing $done / $total files", done.toFloat() / total)
                }
                val title = store.dictionaries().firstOrNull { it.id == id }?.title ?: name
                _importState.value = ImportState.Done(title)
            } catch (e: Exception) {
                _importState.value = ImportState.Failed(e.message ?: e.toString())
            } finally {
                file.delete()
                _dictionaries.value = store.dictionaries()
            }
        }
    }

    fun clearImportState() {
        if (_importState.value !is ImportState.Running) _importState.value = ImportState.Idle
    }
}
