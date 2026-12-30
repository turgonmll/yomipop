package japreader.reader

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.ZonedDateTime

/**
 * News kept on the phone for a week, so stories open at once and without a connection:
 * the feed lists (filesDir/news/feeds.json) and each story's text
 * (filesDir/news/stories/, one JSON file each), read in the background by
 * [NewsPrefetcher] while the app is open. Anything older than [KEEP_MS] is deleted.
 */
object NewsStore {
    const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
    private const val PREFS = "news"
    private var dir: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    /** Link → when it was saved, for every story on the phone. */
    val saved = mutableStateMapOf<String, Long>()
    /** When [NewsPrefetcher] last ran in this process (it runs at most every half hour). */
    internal var lastRun = 0L

    fun enabled(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("prefetch", true)
    fun setEnabled(context: Context, on: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("prefetch", on).apply()

    /** Off by default (the user's choice): saving also runs on mobile data and tethering. */
    fun wifiOnly(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("wifi_only", false)
    fun setWifiOnly(context: Context, on: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("wifi_only", on).apply()

    /** Saving may run now: switched on, online, and on Wi-Fi if [wifiOnly]. */
    fun mayRun(context: Context): Boolean {
        if (!enabled(context)) return false
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return !wifiOnly(context) || unmetered(caps)
    }

    fun init(context: Context) {
        if (dir != null) return
        val d = File(context.filesDir, "news").also { dir = it }
        scope.launch {
            File(d, "stories").mkdirs()
            loadFeeds(File(d, "feeds.json"))
            val found = HashMap<String, Long>()
            val cutoff = System.currentTimeMillis() - KEEP_MS
            File(d, "stories").listFiles().orEmpty().forEach { f ->
                val o = runCatching { JSONObject(f.readText()) }.getOrNull()
                val time = o?.optLong("saved") ?: 0
                val cut = o != null && runCatching { needsSignIn(Library.fromJson(o.getJSONObject("doc"))) }.getOrDefault(true)
                if (o == null || time < cutoff || cut) f.delete() else found[o.getString("link")] = time
            }
            withContext(Dispatchers.Main) { saved.putAll(found) }
        }
    }

    private fun storyFile(link: String): File? = dir?.let { File(it, "stories/" + sha1(link) + ".json") }

    /** The saved text of [link], if it was saved in the last week. */
    suspend fun story(link: String): Doc? = withContext(Dispatchers.IO) {
        val f = storyFile(link)?.takeIf { it.exists() } ?: return@withContext null
        runCatching {
            val o = JSONObject(f.readText())
            if (o.getLong("saved") < System.currentTimeMillis() - KEEP_MS) null
            else Library.fromJson(o.getJSONObject("doc")).copy(saved = false)
        }.getOrNull()?.takeIf { !needsSignIn(it) }
            ?: null.also { f.delete(); withContext(Dispatchers.Main) { saved.remove(link) } }
    }

    /**
     * Only the start of the story, ending in "…": what NHK shows when you are not signed
     * in to NHK ONE. Such copies are not kept, so the story loads in full once you sign in.
     */
    fun isCut(doc: Doc): Boolean = doc.paragraphs.lastOrNull().orEmpty().trimEnd().let { it.endsWith("…") || it.endsWith("...") }

    /** An NHK story cut short by the missing sign-in. Other sites' stories may simply end in "…". */
    fun needsSignIn(doc: Doc): Boolean = isCut(doc) && doc.url?.let(::isNhk) == true

    fun put(link: String, doc: Doc) {
        if (needsSignIn(doc)) return
        val now = System.currentTimeMillis()
        saved[link] = now
        val f = storyFile(link) ?: return
        val json = JSONObject().put("link", link).put("saved", now).put("doc", Library.toJson(doc.copy(saved = false)))
        scope.launch { japreader.writeSafely(f, json.toString()) }
    }

    /** Called after a feed loads: keeps every feed's list (not NHK's All, which is made from them). */
    fun saveFeed(feed: News.Feed, items: List<News.Item>) {
        if (feed.url == null) return
        val d = dir ?: return
        scope.launch {
            val o = JSONObject()
            for (f in News.feeds) {
                val list = News.cache[f] ?: continue
                o.put(f.url, JSONArray().apply {
                    for (item in list) put(JSONObject().put("title", item.title).put("link", item.link)
                        .put("published", item.published?.toString() ?: JSONObject.NULL))
                })
            }
            japreader.writeSafely(File(d, "feeds.json"), o.toString())
        }
    }

    private fun loadFeeds(file: File) {
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        val cutoff = System.currentTimeMillis() - KEEP_MS
        for (f in News.feeds) {
            val a = o.optJSONArray(f.url) ?: continue
            val items = List(a.length()) { i ->
                val it = a.getJSONObject(i)
                News.Item(it.getString("title"), it.getString("link"),
                    it.optString("published").takeIf { s -> !it.isNull("published") && s.isNotEmpty() }
                        ?.let { s -> runCatching { ZonedDateTime.parse(s) }.getOrNull() })
            }.filter { (it.published?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE) > cutoff }
            // A list fetched while this was loading is newer: keep it.
            News.cache.putIfAbsent(f, items)
        }
        News.cache.putIfAbsent(News.nhk, News.merged())
    }

    private fun sha1(s: String) = java.security.MessageDigest.getInstance("SHA-1")
        .digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /**
     * Wi-Fi (or another connection not charged by the megabyte). Some phones (seen on
     * Android 11) never mark Wi-Fi "not metered", so Wi-Fi itself counts.
     */
    private fun unmetered(caps: NetworkCapabilities) =
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}

private sealed interface Outcome {
    data object Done : Outcome
    data object NeedsYou : Outcome
}

/**
 * While the app is on screen (if [NewsStore.mayRun]; see the loop below): loads every feed, then
 * reads the stories not saved yet, one at a time, in a hidden page the way [LoadScreen]
 * does, and keeps them with [NewsStore]. If NHK ONE asks for a step only you can do
 * (signing in, choosing a profile), the rest of NHK's stories wait until you open them.
 */
@Composable
internal fun NewsPrefetcher() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var current by remember { mutableStateOf<Pair<String, CompletableDeferred<Outcome>>?>(null) }
    // While the app is on screen: a run when it opens, then a check every minute, so a
    // connection that comes later (opened offline) still gets the news saved; at most one
    // run every half hour.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            delay(3_000) // let the first screen settle
            while (true) {
                if (System.currentTimeMillis() - NewsStore.lastRun >= 30 * 60_000 && NewsStore.mayRun(context)) {
                    NewsStore.lastRun = System.currentTimeMillis()
                    val items = runCatching { News.fetch(News.all) }.getOrNull()
                    if (items == null) NewsStore.lastRun = 0 // try again at the next check
                    // Some feeds go back further (BBC's about two weeks): older stories load only when opened.
                    val oldest = java.time.Instant.now().minusMillis(NewsStore.KEEP_MS)
                    var skipNhk = false
                    for (item in items.orEmpty().filter {
                        it.link !in NewsStore.saved && News.siteOf(it.link)?.automatic != false && it.published?.toInstant()?.isBefore(oldest) != true
                    }.take(MAX_STORIES)) {
                        if (skipNhk && isNhk(item.link)) continue
                        News.siteOf(item.link)?.awaitTurn()
                        if (!NewsStore.mayRun(context)) break
                        val done = CompletableDeferred<Outcome>()
                        current = item.link to done
                        val outcome = try { withTimeoutOrNull(40_000) { done.await() } } finally { current = null }
                        if (outcome == Outcome.NeedsYou) skipNhk = true // only NHK asks for this
                        delay(1_000) // gently: one story a second at most
                    }
                }
                delay(60_000)
            }
        }
    }
    current?.let { (link, done) ->
        key(link) {
            ArticleLoader(
                link,
                onLoaded = { doc ->
                    // Only the start of the story: not signed in to NHK ONE, so the rest
                    // would be cut too. Skip them; they load in full after you sign in.
                    if (NewsStore.needsSignIn(doc)) { done.complete(Outcome.NeedsYou); return@ArticleLoader }
                    NewsStore.put(link, doc)
                    News.pictureFound(link, doc.picture.orEmpty())
                    // The list's thumbnail too, so News looks the same without a connection.
                    // and the story's own photo (same size ArticleHeader asks for).
                    doc.picture?.let {
                        scope.launch {
                            japreader.ui.Images.load(context, News.thumbnail(it), 400)
                            japreader.ui.Images.load(context, it, 1080)
                        }
                    }
                    done.complete(Outcome.Done)
                },
                onFailed = { done.complete(Outcome.Done) },
                onNeedsYou = { done.complete(Outcome.NeedsYou) },
            )
        }
    }
}

private const val MAX_STORIES = 120
