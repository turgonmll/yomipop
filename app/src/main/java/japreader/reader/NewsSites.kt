package japreader.reader

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A news site with a tab in News. [title]: the page's heading; [isStory]: whether a link is one of its stories;
 * [tidy]: a story's paragraphs (and headline) without the page's extra lines.
 * [pauseMs]: the wait between automatic page loads that the site's robots.txt asks for (Crawl-delay).
 * [automatic] false: its story pages load only when you open them, so no offline saving ahead and no list pictures.
 */
internal class NewsSite(
    val name: String,
    val title: String,
    val feeds: List<News.Feed>,
    val isStory: (String) -> Boolean,
    val stories: (List<News.Item>) -> List<News.Item> = { it },
    val tidy: (List<String>, String) -> List<String> = { p, _ -> p },
    private val pauseMs: Long = 0,
    val automatic: Boolean = true,
) {
    private val turn = Mutex()
    private var last = 0L

    /** Waits until this site may be asked for another page. */
    suspend fun awaitTurn() {
        if (pauseMs == 0L) return
        turn.withLock {
            delay((last + pauseMs - System.currentTimeMillis()).coerceIn(0, pauseMs))
            last = System.currentTimeMillis()
        }
    }
}

/** HuffPost Japan. Its terms allow copies for private use. */
internal object HuffPost {
    const val FEED = "https://www.huffingtonpost.jp/feeds/index.xml"
    private val STORY = Regex("""https?://www\.huffingtonpost\.jp/entry/.+""")
    fun isStory(url: String) = STORY.matches(url)
}

/** CNN.co.jp: CNN's stories in Japanese. Its terms allow downloads for personal use. */
internal object Cnn {
    const val FEED = "https://feeds.cnn.co.jp/rss/cnn/cnn.rdf"
    private val STORY = Regex("""https?://www\.cnn\.co\.jp/(?:[\w-]+/)+\d+\.html(?:\?.*)?""")
    fun isStory(url: String) = STORY.matches(url)

    /** Links without the tracking part (?ref=rss). */
    fun stories(items: List<News.Item>) = items.map { it.copy(link = it.link.substringBefore('?')) }.distinctBy { it.link }
}

/** GIGAZINE. Its robots.txt asks for 100 seconds between pages. */
internal object Gigazine {
    const val FEED = "https://gigazine.net/news/rss_2.0/"
    private val STORY = Regex("""https?://gigazine\.net/news/\d{8}-.+""")
    fun isStory(url: String) = STORY.matches(url)

    private val DATE = Regex("""\d{4}年\d{1,2}月\d{1,2}日 \d{1,2}時\d{1,2}分.*""")

    /** A story's text without the date line on top and the links to other stories at the end. */
    fun tidy(paragraphs: List<String>): List<String> = paragraphs
        .takeWhile { it.trim() != "・関連コンテンツ" }
        .filterIndexed { i, p -> !(i == 0 && DATE.matches(p.trim())) }
}
