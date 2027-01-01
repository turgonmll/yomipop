package japreader.reader

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch

/**
 * A plain in-app browser: browse any site (☰ Library → + → Browse the web), sign in
 * to a site (such as NHK ONE) or get past its checks yourself. Its cookies are kept
 * and shared with the hidden article loader. "Read" pulls the text out of the page
 * you are on. [onPage] hears each page you move to. [url] empty: start with the address bar, nothing loaded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPageScreen(url: String, note: String?, onPage: (String) -> Unit, onClose: () -> Unit, onRead: (Doc) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var reading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var hasPage by remember { mutableStateOf(url.isNotEmpty()) }
    // The page you were on and its back history, kept while a text you read from here is on top.
    val history = androidx.compose.runtime.saveable.rememberSaveable { android.os.Bundle() }
    var address by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(url) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            setBackgroundColor(surface)
            // Lets sign-in pages show their alert and confirm dialogs.
            webChromeClient = android.webkit.WebChromeClient()
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            // Aozora Bunko's .zip (and plain .txt) downloads open as books; other files go to the phone's browser.
            setDownloadListener { dlUrl, _, disposition, mime, _ ->
                if (isBookDownload(dlUrl, mime)) {
                    loading = true; message = null
                    scope.launch {
                        val name = android.webkit.URLUtil.guessFileName(dlUrl, disposition, mime).substringBeforeLast('.')
                        val doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { downloadBook(dlUrl, title.ifBlank { name }) }
                        }
                        loading = false
                        doc.onSuccess { onRead(Library.save(it)) }
                            .onFailure { message = "Couldn't open the download: ${it.message ?: it}" }
                    }
                } else runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(dlUrl)))
                }
            }
            webViewClient = object : WebViewClient() {
                // Web pages load here; other links (intent:, mailto:, app links) go to the app that handles them.
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                    val scheme = request.url.scheme.orEmpty()
                    if (scheme == "http" || scheme == "https") return false
                    runCatching {
                        val intent = if (scheme == "intent") android.content.Intent.parseUri(request.url.toString(), android.content.Intent.URI_INTENT_SCHEME)
                        else android.content.Intent(android.content.Intent.ACTION_VIEW, request.url)
                        intent.addCategory(android.content.Intent.CATEGORY_BROWSABLE).setComponent(null).setSelector(null)
                        view.context.startActivity(intent)
                    }
                    return true
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    loading = true; message = null; address = url; hasPage = true
                }
                // Also when a page changes its address without loading anew.
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    if (url.startsWith("http://") || url.startsWith("https://")) onPage(url)
                }
                override fun onPageFinished(view: WebView, url: String) {
                    loading = false; title = view.title.orEmpty(); canGoBack = view.canGoBack()
                }
            }
            if (!history.isEmpty && restoreState(history) != null) hasPage = true
            else {
                if (url.isNotEmpty()) loadUrl(url) else loading = false
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            history.clear(); webView.saveState(history)
            CookieManager.getInstance().flush()
            webView.stopLoading(); webView.destroy()
        }
    }
    BackHandler(enabled = canGoBack) { webView.goBack() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(title.ifEmpty { address.ifEmpty { "Browse" } }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") } },
                actions = {
                    Box {
                        var marks by remember { mutableStateOf(false) }
                        IconButton(onClick = { marks = true }) {
                            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.List, "Places to read")
                        }
                        androidx.compose.material3.DropdownMenu(expanded = marks, onDismissRequest = { marks = false }) {
                            for ((name, link) in BOOKMARKS) {
                                androidx.compose.material3.DropdownMenuItem(text = { Text(name) }, onClick = {
                                    marks = false; focus.clearFocus(); hasPage = true; webView.loadUrl(link)
                                })
                            }
                        }
                    }
                    TextButton(enabled = hasPage && !reading, onClick = {
                        reading = true
                        scope.launch {
                            val doc = try { webView.extractArticle(context) } finally { reading = false }
                            if (doc != null) onRead(doc) else message = "No article text found on this page."
                        }
                    }) { Text(if (reading) "Reading…" else "Read") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            AddressBar(address, onChange = { address = it }, onGo = {
                addressToUrl(address)?.let { focus.clearFocus(); hasPage = true; webView.loadUrl(it) }
            }, focusFirst = !hasPage)
            if (loading || reading) LinearProgressIndicator(Modifier.fillMaxWidth())
            note?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp))
            }
            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            // Not shown before the first page: on some phones (Xiaomi, Android 15) a WebView
            // that has loaded nothing paints black over the whole screen, address bar included.
            if (hasPage) AndroidView({ webView }, Modifier.fillMaxSize())
            else Text(
                "Type an address (www3.nhk.or.jp/news) or words to search for, then press Go. " +
                    "On any page, Read opens its text with furigana.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

/** The page's address; type another address, or words to search for, and press Go. */
@Composable
private fun AddressBar(address: String, onChange: (String) -> Unit, onGo: () -> Unit, focusFirst: Boolean) {
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.material3.OutlinedTextField(
        value = address,
        onValueChange = onChange,
        placeholder = { Text("Address or words to search") },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
            imeAction = androidx.compose.ui.text.input.ImeAction.Go,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { onGo() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .focusRequester(requester),
    )
    if (focusFirst) androidx.compose.runtime.LaunchedEffect(Unit) { requester.requestFocus() }
}

/** What the address bar's text opens: the address itself, or a search for the words. */
internal fun addressToUrl(text: String): String? {
    val t = text.trim()
    if (t.isEmpty()) return null
    if (URL_RE.matches(t)) return t
    // "nhk.or.jp/news", "www3.nhk.or.jp": an address without https://
    if (Regex("""[A-Za-z0-9\-]+(\.[A-Za-z0-9\-]+)+(/\S*)?""").matches(t)) return "https://$t"
    return "https://duckduckgo.com/?kl=jp-jp&q=" + java.net.URLEncoder.encode(t, "UTF-8")
}
