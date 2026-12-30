package japreader.reader

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * The public RSS headline feeds of [SITES]. Fetched when you open the app (for [NewsStore]),
 * open News, or tap refresh.
 */
object News {
    /** [url] null: several feeds merged ([nhk], [all]). */
    data class Feed(val name: String, val url: String?)
    data class Item(val title: String, val link: String, val published: ZonedDateTime?)

    private val nhkFeeds = listOf(
        "主要" to 0, "社会" to 1, "暮らし" to 2, "科学・文化" to 3,
        "政治" to 4, "経済" to 5, "国際" to 6, "スポーツ" to 7,
    ).map { (name, n) -> Feed(name, "https://www.nhk.or.jp/rss/news/cat$n.xml") }
    /**
     * The sources, as tabs next to ☰ (the user's wish 2026-12-27; HuffPost, CNN and GIGAZINE 2026-12-30).
     * ITmedia asks to be consulted before its feed is built into an app, so it is only in [BOOKMARKS].
     */
    internal val SITES = listOf(
        NewsSite("NHK", "NHK News", nhkFeeds, ::isNhk),
        NewsSite("BBC", "BBC News Japan", listOf(Feed("BBC", Bbc.FEED)), Bbc::isStory, Bbc::stories, Bbc::tidy),
        NewsSite("HuffPost", "HuffPost Japan", listOf(Feed("HuffPost", HuffPost.FEED)), HuffPost::isStory),
        NewsSite("CNN", "CNN.co.jp", listOf(Feed("CNN", Cnn.FEED)), Cnn::isStory, Cnn::stories, pauseMs = 5_000),
        NewsSite("GIGAZINE", "GIGAZINE", listOf(Feed("GIGAZINE", Gigazine.FEED)), Gigazine::isStory,
            tidy = { p, _ -> Gigazine.tidy(p) }, automatic = false),
    )
    /** The site [url] is a story of, if any. */
    internal fun siteOf(url: String): NewsSite? = SITES.firstOrNull { it.isStory(url) }
    /** Every feed that is fetched, from all sources. */
    val feeds = SITES.flatMap { it.feeds }

    /** NHK's "All" tab: its feeds merged. */
    val nhk = Feed("All", null)
    /** All sources, for saving stories offline ([NewsPrefetcher]); not shown as a list. */
    val all = Feed("All sources", null)
    /** The words under NHK's title: All first. */
    val nhkTabs = listOf(nhk) + nhkFeeds

    /** Links you opened (newest last, at most 500), so the list can dim them. */
    private var visitedPrefs: android.content.SharedPreferences? = null
    val visited = androidx.compose.runtime.mutableStateListOf<String>()

    fun init(context: android.content.Context) {
        val prefs = context.getSharedPreferences("news", android.content.Context.MODE_PRIVATE)
        visitedPrefs = prefs
        visited.clear()
        visited.addAll(prefs.getString("visited", "").orEmpty().split('\n').filter { it.isNotEmpty() })
        NewsStore.init(context)
        if (pictures.isEmpty()) runCatching {
            // Saved oldest first, as an array of [link, picture] pairs.
            val a = org.json.JSONArray(prefs.getString("pictures_v2", "[]") ?: "[]")
            for (i in 0 until a.length()) a.getJSONArray(i).let { rememberPicture(it.getString(0), it.getString(1)) }
        }
    }

    /**
     * Story link → its picture ("" when it has none). The RSS feed has no pictures, so
     * this reads the start of the story's public page for its link-preview picture
     * (og:image, the one chat apps show), once per story; the story text is not read here.
     */
    val pictures = androidx.compose.runtime.mutableStateMapOf<String, String>()
    /** Links in [pictures], oldest first, so the oldest are dropped when there are too many. */
    private val pictureOrder = ArrayDeque<String>()
    private const val MAX_PICTURES = 400

    /** Pictures found while saving a story ([NewsStore]): saves the lookup later. */
    fun pictureFound(link: String, picture: String) {
        if (pictures[link] == picture) return
        rememberPicture(link, picture)
        savePictures()
    }

    private fun rememberPicture(link: String, picture: String) {
        if (link !in pictures) pictureOrder.addLast(link)
        pictures[link] = picture
        while (pictureOrder.size > MAX_PICTURES) pictures.remove(pictureOrder.removeFirst())
    }
    private val pictureLookups = kotlinx.coroutines.sync.Semaphore(3)
    private val pending = java.util.Collections.synchronizedSet(HashSet<String>())

    suspend fun findPicture(link: String) {
        val site = siteOf(link)
        if (link in pictures || site?.automatic == false || !pending.add(link)) return
        try {
            site?.awaitTurn()
            if (link in pictures) return // found meanwhile, by saving the story
            val found = pictureLookups.withPermit { withContext(Dispatchers.IO) { runCatching { readPreviewPicture(link) }.getOrNull() } }
                ?: return // network trouble: try again next time
            withContext(Dispatchers.Main) {
                rememberPicture(link, found)
                savePictures()
            }
        } finally {
            pending.remove(link)
        }
    }

    /** NHK has a small version of each picture (…_s.jpg), enough for the list. */
    fun thumbnail(picture: String) =
        if (picture.contains("web.nhk/") && picture.endsWith("_l.jpg")) picture.removeSuffix("_l.jpg") + "_s.jpg" else picture

    private fun savePictures() {
        val a = org.json.JSONArray()
        for (link in pictureOrder) a.put(org.json.JSONArray().put(link).put(pictures[link].orEmpty()))
        visitedPrefs?.edit()?.remove("pictures")?.putString("pictures_v2", a.toString())?.apply()
    }

    private val OG_IMAGE = Regex("""<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val CONTENT = Regex("""content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    /** Reads at most the first 128 KB of the page (the head, where the tag is). */
    private fun readPreviewPicture(link: String): String? {
        val conn = japreader.openHttp(link)
        try {
            if (conn.responseCode != 200) return null
            val buf = StringBuilder()
            conn.inputStream.bufferedReader().use { reader ->
                val chunk = CharArray(8192)
                while (buf.length < 128 * 1024) {
                    val n = reader.read(chunk)
                    if (n < 0) break
                    buf.appendRange(chunk, 0, n)
                    OG_IMAGE.find(buf)?.let { tag -> return CONTENT.find(tag.value)?.groupValues?.get(1)?.let { pictureUrl(it, link) } ?: "" }
                    if (buf.contains("</head>")) break
                }
            }
            return ""
        } finally {
            conn.disconnect()
        }
    }

    private fun pictureUrl(raw: String, page: String): String =
        runCatching { URL(URL(page), raw.replace("&amp;", "&")).toString() }.getOrDefault("").takeIf { it.startsWith("http") }.orEmpty()

    fun markVisited(link: String) {
        if (link in visited) return
        visited += link
        while (visited.size > 500) visited.removeAt(0)
        visitedPrefs?.edit()?.putString("visited", visited.joinToString("\n"))?.apply()
    }

    /** Last result per feed (written on a background thread); [NewsStore] fills it from disk at start. */
    val cache: MutableMap<Feed, List<Item>> = java.util.concurrent.ConcurrentHashMap()

    /** Fetches [feed] ([nhk], [all]: their feeds at once, merged newest first; the feeds that load are enough). */
    suspend fun fetch(feed: Feed): List<Item> {
        val url = feed.url ?: return fetchMerged(if (feed == nhk) nhkFeeds else feeds)
        return withContext(Dispatchers.IO) {
            val conn = japreader.openHttp(url)
            try {
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                conn.inputStream.use { parse(it) }.let { items -> SITES.first { feed in it.feeds }.stories(items) }.also { cache[feed] = it; NewsStore.saveFeed(feed, it) }
            } finally {
                conn.disconnect()
            }
        }
    }

    private suspend fun fetchMerged(feeds: List<Feed>): List<Item> = coroutineScope {
        val results = feeds.map { f -> async { runCatching { fetch(f) } } }.map { it.await() }
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        cache[nhk] = merged(nhkFeeds)
        merged(feeds)
    }

    /** The stories of [feeds] in [cache], each once, newest first. */
    fun merged(feeds: List<Feed> = nhkFeeds): List<Item> = feeds.flatMap { cache[it].orEmpty() }.distinctBy { it.link }
        .sortedByDescending { it.published?.toEpochSecond() ?: 0 }

    internal fun parse(input: java.io.InputStream): List<Item> {
        val parser = Xml.newPullParser()
        parser.setInput(input, null)
        val items = ArrayList<Item>()
        var fields: MutableMap<String, String>? = null
        var tag: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    // Only plain tags count (<media:title> is a photo's), and <dc:date>, CNN's date.
                    tag = parser.name.takeIf { parser.prefix == null || (parser.prefix == "dc" && it == "date") }
                    if (tag == "item") fields = mutableMapOf()
                }
                XmlPullParser.TEXT -> fields?.let { f -> tag?.let { f[it] = (f[it] ?: "") + parser.text } }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "item") fields?.let { f ->
                        val link = f["link"]?.trim().orEmpty()
                        val date = f["date"]?.trim()?.let { runCatching { ZonedDateTime.parse(it) }.getOrNull() }
                        if (link.isNotEmpty()) items += Item(
                            title = f["title"]?.trim().orEmpty(),
                            link = link,
                            published = f["pubDate"]?.trim()?.let {
                                runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
                            } ?: date,
                        )
                        fields = null
                    }
                    tag = null
                }
            }
        }
        return items.distinctBy { it.link }
    }
}
