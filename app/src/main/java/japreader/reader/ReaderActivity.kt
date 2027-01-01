package japreader.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import japreader.Engine
import japreader.core.text.TextFile
import japreader.ui.AppTheme

private sealed interface Screen {
    data object Home : Screen
    /** [id]: each new Paste screen starts empty instead of showing the last one's text. */
    data class Paste(val id: Long = System.nanoTime()) : Screen
    data class Load(val url: String) : Screen
    data class Read(val doc: Doc) : Screen
    data class Web(val url: String, val note: String? = null) : Screen
    data object Review : Screen
}

/**
 * The screens as JSON, so they survive Android ending the app in the background
 * (an unsaved shared text included). Kept in the cache folder, not the Bundle,
 * because a long article can be larger than a Bundle may be.
 */
private object ScreenStore {
    fun write(file: java.io.File, stack: List<Screen>) {
        val a = org.json.JSONArray()
        for (s in stack) a.put(
            when (s) {
                Screen.Home -> org.json.JSONObject().put("type", "home")
                is Screen.Paste -> org.json.JSONObject().put("type", "paste").put("id", s.id)
                is Screen.Load -> org.json.JSONObject().put("type", "load").put("url", s.url)
                is Screen.Read -> org.json.JSONObject().put("type", "read").put("doc", Library.toJson(s.doc))
                is Screen.Web -> org.json.JSONObject().put("type", "web").put("url", s.url).put("note", s.note ?: "")
                Screen.Review -> org.json.JSONObject().put("type", "review")
            },
        )
        japreader.writeSafely(file, a.toString())
    }

    fun read(file: java.io.File): List<Screen>? = runCatching {
        val a = org.json.JSONArray(file.readText())
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            when (o.getString("type")) {
                "paste" -> Screen.Paste(o.getLong("id"))
                "load" -> Screen.Load(o.getString("url"))
                "read" -> Screen.Read(Library.fromJson(o.getJSONObject("doc")))
                "web" -> Screen.Web(o.getString("url"), o.optString("note").ifEmpty { null })
                "review" -> Screen.Review
                else -> Screen.Home
            }
        }.takeIf { it.firstOrNull() == Screen.Home }
    }.getOrNull()
}

/** YomiPop: saved texts, NHK news, pasted text and web pages, with furigana and tap-to-look-up. */
class ReaderActivity : ComponentActivity() {
    private val stack = mutableStateListOf<Screen>(Screen.Home)
    /** Which section of the start screen shows (0 Library, 1 News, 2 Search, 3 Words, 4 Lyrics). */
    private val section = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            section.value = it.getInt("section")
            ScreenStore.read(screensFile())?.let { saved -> stack.clear(); stack.addAll(saved) }
        }
        // Load the word splitter now, so the first text opens quickly.
        Thread { Engine.furigana }.start()
        News.init(this)
        // Only a fresh start handles the intent: after recreation it was handled already.
        if (savedInstanceState == null) handle(intent)
        setContent { AppTheme { ReaderApp(stack, section) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("section", section.value)
        ScreenStore.write(screensFile(), stack)
    }

    private fun screensFile() = java.io.File(cacheDir, "screens.json")

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** Shared text or a shared link ("Share → YomiPop"). */
    private fun handle(intent: Intent?) {
        // "section": open the start screen at News etc. (for shortcuts: am start ... --ei section 1).
        if (intent?.hasExtra(EXTRA_SECTION) == true) {
            section.value = intent.getIntExtra(EXTRA_SECTION, 0).coerceIn(0, SECTIONS.lastIndex)
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (text.isEmpty()) return
        val url = findUrl(text)
        // A link with little else around it (browsers often add the page title) → open the page.
        stack += if (url != null && text.length - url.length < 200) Screen.Load(url)
        else Screen.Read(Doc.fromText(text, intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()))
    }
}

private const val EXTRA_SECTION = "section"

/** A web address: ASCII only, so Japanese text right after it (…html（NHK）) is not taken in. */
internal val URL_RE = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""")

/** [URL_RE]'s match without the punctuation that usually ends the sentence around it. */
internal fun findUrl(text: String): String? {
    var url = URL_RE.find(text)?.value ?: return null
    while (url.isNotEmpty()) {
        val last = url.last()
        // A closing bracket stays when the address opened one: …/wiki/Kyoto_(city).
        val unbalanced = last == ')' && url.count { it == ')' } > url.count { it == '(' }
        if (last in ".,!?;:'" || unbalanced) url = url.dropLast(1) else break
    }
    return url
}

/** A .txt file (UTF-8, UTF-16 or Shift_JIS; Aozora Bunko markup removed) as a book. */
internal fun docFromFile(context: Context, uri: Uri): Doc {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }?.substringBeforeLast('.') ?: "Text file"
    val bytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it) } ?: error("Could not read the file.")
    return bookFromBytes(bytes, name)
}

/** Reads at most 8 MB, the most a text file may have. */
internal fun readLimited(input: java.io.InputStream): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        if (out.size() > MAX_FILE_BYTES) error("The file is larger than 8 MB.")
    }
    return out.toByteArray()
}

private const val MAX_FILE_BYTES = 8 * 1024 * 1024

/** Same page, ignoring query, fragment and a trailing slash (sign-in redirects may add a query). */
private fun samePage(a: String?, b: String?): Boolean {
    if (a == null || b == null) return false
    fun key(u: String) = Uri.parse(u).let { "${it.host}${it.path?.trimEnd('/')}" }
    return key(a) == key(b)
}

/** Keeps each stack entry's UI state (tab, scroll position) while another screen is on top. */
private fun stateKey(index: Int, s: Screen) = "$index:" + when (s) {
    is Screen.Read -> "read:${s.doc.id}"
    is Screen.Paste -> "paste:${s.id}"
    else -> s::class.java.simpleName
}

@Composable
private fun ReaderApp(stack: MutableList<Screen>, section: androidx.compose.runtime.MutableState<Int>) {
    val holder = rememberSaveableStateHolder()
    val screen = stack.last()
    fun back() {
        if (stack.size > 1) {
            holder.removeState(stateKey(stack.lastIndex, stack.last()))
            stack.removeAt(stack.lastIndex)
        }
    }
    BackHandler(enabled = stack.size > 1) { back() }
    fun replaceTop(s: Screen) {
        holder.removeState(stateKey(stack.lastIndex, stack.last()))
        stack[stack.lastIndex] = s
    }
    androidx.compose.foundation.layout.Box {
        holder.SaveableStateProvider(stateKey(stack.lastIndex, screen)) { Screen(screen, stack, section, ::back, ::replaceTop) }
        NewsPrefetcher()
    }
}

@Composable
private fun Screen(
    screen: Screen, stack: MutableList<Screen>, section: androidx.compose.runtime.MutableState<Int>,
    back: () -> Unit, replaceTop: (Screen) -> Unit,
) {
    when (screen) {
        Screen.Home -> HomeScreen(
            section,
            open = { stack += Screen.Read(it) },
            openUrl = { stack += Screen.Load(it) },
            paste = { stack += Screen.Paste() },
            browse = { stack += Screen.Web(BROWSE_HOME) },
            openPage = { stack += Screen.Web(it) },
            review = { stack += Screen.Review },
        )
        is Screen.Paste -> PasteScreen(onBack = back, onRead = { replaceTop(Screen.Read(Library.save(it))) })
        is Screen.Load -> LoadScreen(
            screen.url, onBack = back,
            onLoaded = { doc ->
                // The next chapter takes the place of the one it was opened from, so Back leaves the novel.
                val prev = stack.getOrNull(stack.lastIndex - 1)
                if (prev is Screen.Read && prev.doc.next == screen.url) back()
                replaceTop(Screen.Read(doc))
            },
            onNeedsYou = { replaceTop(Screen.Web(screen.url, it)) },
        )
        is Screen.Read -> ReadingScreen(
            screen.doc, onBack = back, onSaved = { replaceTop(Screen.Read(it)) },
            onOpenPage = { stack += Screen.Web(it) },
            onNextChapter = { url ->
                // A chapter you saved opens from the library: no network, and at your place in it.
                val saved = Library.docs.value.firstOrNull { it.url == url }
                if (saved != null) replaceTop(Screen.Read(saved)) else stack += Screen.Load(url)
            },
        )
        Screen.Review -> japreader.lookup.ReviewScreen(onBack = back)
        is Screen.Web -> WebPageScreen(screen.url, screen.note, onClose = back, onRead = { doc ->
            val prev = stack.getOrNull(stack.lastIndex - 1)
            // Only the same page replaces the text; a different story read from here opens on its own.
            if (prev is Screen.Read && samePage(prev.doc.url, doc.url ?: screen.url)) {
                // Re-read the same page (e.g. after signing in): replace the text, keep it saved if it was.
                back()
                val merged = doc.copy(id = prev.doc.id, created = prev.doc.created, saved = prev.doc.saved)
                replaceTop(Screen.Read(if (merged.saved) Library.save(merged.copy(position = 0)) else merged))
            } else {
                // The browser stays below: Back from the text returns to the page you were on.
                stack += Screen.Read(doc)
            }
        })
    }
}
