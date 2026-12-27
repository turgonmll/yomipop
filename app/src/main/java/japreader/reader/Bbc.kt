package japreader.reader

/** BBC News Japan (BBCニュース): what its feed and story pages need beyond the usual. */
internal object Bbc {
    const val FEED = "https://feeds.bbci.co.uk/japanese/rss.xml"

    private val STORY = Regex("""https?://(?:www\.)?bbc\.(?:com|co\.uk)/japanese/.+""")
    fun isStory(url: String) = STORY.matches(url)

    /** The feed's written stories: no videos (nothing to read), and links without the tracking part (?at_medium=…). */
    fun stories(items: List<News.Item>): List<News.Item> = items
        .filterNot { "/japanese/watch/" in it.link }
        .map { it.copy(link = it.link.substringBefore('?')) }
        .distinctBy { it.link }

    private val CLUTTER = Regex("""画像提供[,、].*|Published \d{4}年\d{1,2}月\d{1,2}日|この記事は約\s*\d+\s*分で読めます""")

    /** A story page's text without the headline repeated on top, photo credits, date and reading time. */
    fun tidy(paragraphs: List<String>, title: String): List<String> = paragraphs
        .filterIndexed { i, p -> !(i == 0 && p.withoutSpaces() == title.withoutSpaces()) && !CLUTTER.matches(p.trim()) }

    /** Page text has plain spaces where the headline has wide ones (　). */
    private fun String.withoutSpaces() = filterNot { it.isWhitespace() }
}
