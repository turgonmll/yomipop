package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class NewsSitesTest {
    @Test fun everyStoryBelongsToItsSite() {
        fun site(url: String) = News.siteOf(url)?.name
        assertEquals("NHK", site("https://news.web.nhk/newsweb/na/na-k1"))
        assertEquals("BBC", site("https://www.bbc.com/japanese/articles/abc1o"))
        assertEquals("HuffPost", site("https://www.huffingtonpost.jp/entry/story_jp_1a2b"))
        assertEquals("CNN", site("https://www.cnn.co.jp/style/luxury/123.html?ref=rss"))
        assertEquals("GIGAZINE", site("https://gigazine.net/news/20261230-moon/"))
        assertNull(site("https://www.cnn.co.jp/info/feed.html"))
        assertNull(site("https://gigazine.net/news/about/"))
    }

    @Test fun gigazineIsNeverReadAhead() = assertFalse(News.siteOf("https://gigazine.net/news/20261230-moon/")!!.automatic)

    @Test fun gigazineTextWithoutDateAndRelatedLinks() = assertEquals(
        listOf("本文。", "2026年12月30日 23時40分に公開。"),
        Gigazine.tidy(listOf("2026年12月30日 23時40分 メモ", "本文。", "2026年12月30日 23時40分に公開。", "・関連コンテンツ", "前の記事 >>")),
    )

    /** CNN's format: RDF, with the date in dc:date. */
    @Test fun rdfFeed() {
        val items = Cnn.stories(News.parse("""<rdf:RDF xmlns="http://purl.org/rss/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/"
            xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><item rdf:about="x"><dc:date>2026-12-30T18:33:00+09:00</dc:date>
            <title>見出し</title><link>https://www.cnn.co.jp/usa/1.html?ref=rss</link></item></rdf:RDF>""".byteInputStream()))
        assertEquals("https://www.cnn.co.jp/usa/1.html", items.single().link)
        assertEquals("2026-12-30T18:33+09:00", items.single().published.toString())
    }

    /** HuffPost's photos have titles of their own; GIGAZINE writes - as &#45;. */
    @Test fun photoTitlesAndEncodedLinks() {
        val item = News.parse("""<rss xmlns:media="http://search.yahoo.com/mrss/"><channel><item><title><![CDATA[見出し]]></title>
            <link>https://gigazine.net/news/20261230&#45;moon/</link><pubDate>Wed, 30 Dec 2026 23:40:00 +0900</pubDate>
            <media:content><media:title>写真</media:title></media:content></item></channel></rss>""".byteInputStream()).single()
        assertEquals("見出し", item.title)
        assertEquals("https://gigazine.net/news/20261230-moon/", item.link)
        assertEquals("2026-12-30T23:40+09:00", item.published.toString())
    }
}
