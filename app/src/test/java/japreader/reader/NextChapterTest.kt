package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class NextChapterTest {
    private val first = "https://kakuyomu.jp/works/11/episodes/21"
    private val second = "https://kakuyomu.jp/works/11/episodes/22"

    @Test fun nextChapterOfTheSameNovel() {
        assertEquals(second, nextChapter(first, second))
        assertEquals(second, nextChapter("$first?from=list#p3", second))
    }

    @Test fun nothingElseIsANextChapter() {
        assertNull(nextChapter(first, null))
        assertNull(nextChapter(first, "")) // the last chapter has no link
        assertNull(nextChapter(first, "https://kakuyomu.jp/works/99/episodes/22"))
        assertNull(nextChapter(first, "https://kakuyomu.jp.example.com/works/11/episodes/22"))
        assertNull(nextChapter("https://kakuyomu.jp/works/11", second))
        assertNull(nextChapter("https://example.com/blog/", "https://example.com/blog/page/2"))
    }

    @Test fun savedChaptersKeepTheLink() {
        val doc = Doc.fromText("本文。", "第1話", first)
        assertEquals(second, Library.fromJson(Library.toJson(doc.copy(next = second))).next)
        assertNull(Library.fromJson(Library.toJson(doc)).next)
        assertNull(Library.fromJson(Library.toJson(doc).apply { remove("next") }).next) // saved by an older version
    }
}
