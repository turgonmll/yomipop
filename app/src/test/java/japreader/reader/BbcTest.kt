package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BbcTest {
    private fun item(link: String) = News.Item("見出し", link, null)

    @Test fun videosAndTrackingAreLeftOut() = assertEquals(
        listOf("https://www.bbc.com/japanese/articles/abc1o"),
        Bbc.stories(listOf(
            item("https://www.bbc.com/japanese/articles/abc1o?at_medium=RSS&at_campaign=rss"),
            item("https://www.bbc.com/japanese/watch/abc2o?at_medium=RSS&at_campaign=rss"),
        )).map { it.link },
    )

    @Test fun onlyJapaneseBbcPagesCount() {
        assertTrue(Bbc.isStory("https://www.bbc.com/japanese/articles/abc1o"))
        assertFalse(Bbc.isStory("https://www.bbc.com/news/articles/abc1o"))
        assertFalse(Bbc.isStory("https://news.web.nhk/newsweb/na/na-k1"))
    }

    @Test fun clutterIsRemovedAndTextKept() = assertEquals(
        listOf("最初の段落。", "小見出し", "画像提供を求めた。"),
        Bbc.tidy(
            listOf("見出し", "画像提供, AFP via Getty Images", "Published 2026年12月26日", "この記事は約 5 分で読めます",
                "最初の段落。", "小見出し", "画像提供を求めた。"),
            "見出し",
        ),
    )

    @Test fun repeatedHeadlineIsRemovedWhateverItsSpaces() =
        assertEquals(listOf("本文。"), Bbc.tidy(listOf("中国が警告 アメリカは", "本文。"), "中国が警告　アメリカは"))
}
