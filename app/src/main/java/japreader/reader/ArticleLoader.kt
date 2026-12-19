package japreader.reader

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Opens [url] in a hidden WebView (so pages that fill in their text with
 * JavaScript, like NHK's, work as they do in a browser), then runs Mozilla
 * Readability (assets/readability, Apache-2.0) to pull out the article text.
 * Images are not loaded. Cookies are shared with [WebPageScreen], so a site you
 * signed in to there sees you as signed in here too.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ArticleLoader(url: String, onLoaded: (Doc) -> Unit, onFailed: (String) -> Unit, onNeedsYou: (String) -> Unit) {
    val context = LocalContext.current
    val script = remember { extractScript(context) }
    var pageFinished by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.loadsImagesAutomatically = false
            settings.blockNetworkImage = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { pageFinished = true }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) loadError =
                        if (japreader.isOfflineWebError(error.errorCode)) japreader.OFFLINE_MESSAGE + " Stories saved for offline still open."
                        else error.description?.toString() ?: "Could not open the page"
                }
            }
            loadUrl(url)
        }
    }
    DisposableEffect(Unit) { onDispose { webView.stopLoading(); webView.destroy() } }
    // Must be in the window for some WebView versions to run scripts; 1 dp and invisible.
    AndroidView({ webView }, Modifier.size(1.dp).alpha(0f))

    LaunchedEffect(Unit) {
        var best: Extracted? = null
        var lastLength = -1
        var stableFor = 0
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < TIMEOUT_MS) {
            delay(POLL_MS)
            loadError?.let { onFailed(it); return@LaunchedEffect }
            // Pages that keep loading ads never "finish": try anyway after a few seconds.
            if (!pageFinished && System.currentTimeMillis() - start < 5_000) continue
            val found = webView.extract(script) ?: continue
            found.gate?.let { onNeedsYou(it); return@LaunchedEffect }
            if (found.length > (best?.length ?: 0)) best = found
            // Done once the text has stopped changing for a moment (the page finished filling in).
            stableFor = if (found.length == lastLength) stableFor + 1 else 0
            // Short text may just be a page still filling in: accept it only after a while.
            val waited = System.currentTimeMillis() - start
            if (stableFor >= STABLE_POLLS && (found.length >= 200 || (found.length > 0 && waited > 6_000))) break
            lastLength = found.length
        }
        debugDump(webView)
        val result = best
        if (result == null || result.length < 20) onFailed("Couldn't find article text on this page.")
        else onLoaded(result.toDoc(url))
    }
}

/** Reads the article out of a page already open in [this] WebView. */
suspend fun WebView.extractArticle(context: android.content.Context): Doc? {
    debugDump(this)
    return extract(extractScript(context))?.takeIf { it.length >= 20 }?.toDoc(url ?: "")
}

private var cachedScript: String? = null
private fun extractScript(context: android.content.Context): String = cachedScript
    ?: (context.assets.open("readability/Readability.js").use { it.readBytes().decodeToString() } + "\n" + EXTRACT_JS)
        .also { cachedScript = it }

private suspend fun WebView.extract(script: String): Extracted? =
    runCatching { parse(evaluate(script)) }.getOrNull()

/**
 * Debug builds only: keep a copy of the last page read in the app's private cache
 * (cache/last-page.html), to see over adb why text came out wrong. Never in release builds.
 */
private suspend fun debugDump(view: WebView) {
    val ctx = view.context
    if (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
    val html = runCatching {
        JSONTokener(view.evaluate("document.documentElement.outerHTML")).nextValue() as? String
    }.getOrNull() ?: return
    java.io.File(ctx.cacheDir, "last-page.html").writeText("<!-- ${view.url} -->\n" + html)
}


/** [gate]: the site showed a step only you can do (e.g. NHK ONE's profile choice) instead of the article. */
private class Extracted(
    val title: String, val site: String?, val paragraphs: List<String>, val gate: String? = null, val picture: String? = null,
) {
    val length = paragraphs.sumOf { it.length }

    fun toDoc(url: String) = Doc.fromText("", cleanTitle(title), url.ifEmpty { null }, site).copy(
        paragraphs = paragraphs,
        picture = picture ?: News.pictures[url]?.takeIf { it.isNotEmpty() },
    )
}

/** "記事の見出し | NHKニュース | 社会" → "記事の見出し". */
private fun cleanTitle(title: String): String {
    val first = title.split(" | ", "｜", " - ").first().trim()
    return if (first.length >= 4) first else title.trim()
}

private fun parse(json: String?): Extracted? {
    if (json == null || json == "null") return null
    // evaluateJavascript returns the result JSON-encoded: a quoted string holding our JSON.
    val inner = JSONTokener(json).nextValue() as? String ?: return null
    val o = JSONObject(inner)
    if (!o.isNull("gate")) return Extracted("", null, emptyList(), o.getString("gate"))
    if (!o.optBoolean("ok")) return null
    val paras = o.getJSONArray("paras")
    return Extracted(
        o.optString("title").trim(),
        o.optString("site").trim().ifEmpty { null },
        List(paras.length()) { paras.getString(it) },
        picture = o.optString("picture").takeIf { it.startsWith("http") },
    )
}

private suspend fun WebView.evaluate(script: String): String? = suspendCancellableCoroutine { cont ->
    evaluateJavascript(script) { cont.resume(it) }
}

private const val TIMEOUT_MS = 15_000L
private const val POLL_MS = 500L
private const val STABLE_POLLS = 2

/** Runs Readability on a copy of the page and returns {ok, title, site, paras} as a JSON string. */
private val EXTRACT_JS = """
(function () {
  try {
    var main = document.querySelector('main') || document.body;
    // Still loading (spinner showing): try again later.
    if (document.querySelector('main [role=status][aria-label*="読み込み"], main [aria-busy=true]')) {
      return JSON.stringify({ ok: false, loading: true });
    }
    var shown = main ? main.innerText || '' : '';
    if (shown.indexOf('プロファイルなしではじめる') >= 0 || shown.indexOf('使用可能なプロファイルがありません') >= 0) {
      return JSON.stringify({ ok: false, gate: 'NHK ONE asks you to choose a profile first. Pick one, or tap ' +
        '「プロファイルなしではじめる」 (start without a profile). When the story shows, tap Read.' });
    }
    var doc = document.cloneNode(true);
    doc.querySelectorAll('rt, rp').forEach(function (e) { e.remove(); });
    var a = new Readability(doc).parse();
    if (!a) return JSON.stringify({ ok: false });
    var div = document.createElement('div');
    div.innerHTML = a.content;
    var BLOCKS = 'p,h1,h2,h3,h4,h5,h6,li,blockquote,pre,dd,dt,figcaption,td';
    var paras = [];
    div.querySelectorAll(BLOCKS).forEach(function (b) {
      if (b.querySelector(BLOCKS)) return;
      var t = (b.textContent || '').replace(/\s+/g, ' ').trim();
      if (t) paras.push(t);
    });
    var all = (a.textContent || '').replace(/\s+/g, '').length;
    var got = paras.join('').replace(/\s+/g, '').length;
    if (got < all * 0.6) {
      paras = (a.textContent || '').split(/\n+/).map(function (s) { return s.replace(/\s+/g, ' ').trim(); })
        .filter(function (s) { return s; });
    }
    var meta = document.querySelector('meta[property="og:image"], meta[name="og:image"], meta[name="twitter:image"]');
    var picture = '';
    try { picture = meta && meta.content ? new URL(meta.content, location.href).href : ''; } catch (e) {}
    return JSON.stringify({ ok: true, title: a.title || document.title, site: a.siteName || '', paras: paras, picture: picture });
  } catch (e) {
    return JSON.stringify({ ok: false, error: String(e) });
  }
})();
"""
