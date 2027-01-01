package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every story that comes with the app opens cleanly: title off the top, no markup, credits kept. */
class BundledBooksTest {
    @Test fun allBundledBooksOpen() {
        for (b in BUNDLED_BOOKS.filter { it.download == null }) {
            val bytes = File("src/main/assets/books/${b.id}.txt").readBytes()
            val doc = bookFromBytes(bytes, b.title, author = b.author)
            assertEquals(b.id, b.title, doc.title)
            assertTrue(b.title, doc.book)
            assertFalse(b.title + ": author line left in", doc.paragraphs.first() == b.author)
            assertTrue(b.title + ": too short", doc.paragraphs.sumOf { it.length } > 1500)
            assertFalse(b.title + ": markup left", doc.paragraphs.any { "［＃" in it || "《" in it && "》" in it && Regex("《[ぁ-ゖ]+》").containsMatchIn(it) })
            assertTrue(b.title + ": credits missing", doc.paragraphs.any { it.startsWith("底本：") })
            assertFalse(b.title + ": author line left in", doc.paragraphs.first().endsWith(b.author.takeLast(2)))
            println("${b.title}: ${doc.paragraphs.size} paragraphs, first: ${doc.paragraphs.first().take(30)}")
        }
    }
}
