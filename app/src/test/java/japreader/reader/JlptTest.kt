package japreader.reader

import japreader.core.furigana.Furigana
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

class JlptTest {
    private val jlpt by lazy { Jlpt(File("src/main/assets/jlpt.tsv").readText()) }
    private val furigana by lazy { Furigana() }

    @Test fun levelsOfWords() {
        val words = furigana.words("先生に会って、経済の話を聞いた。")
        fun lv(t: String) = jlpt.level(words.first { it.text.startsWith(t) })
        assertEquals(5, lv("先生"))
        assertEquals(5, lv("会"))
        assertEquals(4, lv("経済")) // N4 on these lists
    }

    /** Prints each bundled story's distribution, to check the levels look sensible. */
    @Test fun bundledStoriesGetALevel() {
        for (b in BUNDLED_BOOKS.filter { it.download == null }) {
            val doc = bookFromBytes(File("src/main/assets/books/${b.id}.txt").readBytes(), b.title, b.author)
            val words = doc.paragraphs.flatMap { furigana.words(it) }.filter { w -> w.pieces.any { it.reading != null } }
            val lv = words.mapNotNull { jlpt.level(it) }
            val dist = (5 downTo 1).joinToString(" ") { n -> "N$n:" + (lv.count { it == n } * 100 / lv.size) + "%" }
            val e = jlpt.estimate(words)
            assertNotNull(b.title, e)
            println("${b.title} → ${e!!}  (of ${e.count}; unlisted ${(words.size - lv.size) * 100 / words.size}%)  $dist")
        }
    }
}
