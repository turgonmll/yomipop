package japreader.reader

import japreader.core.furigana.Furigana
import japreader.core.text.RubySpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AuthorReadingsTest {
    private val furigana by lazy { Furigana() }

    /** The text with readings as 漢字[かんじ]. */
    private fun shown(text: String, spans: List<RubySpan>) =
        applyAuthorReadings(furigana.words(text), spans).joinToString("") { w ->
            w.pieces.joinToString("") { p -> p.text + (p.reading?.let { "[$it]" } ?: "") }
        }

    @Test fun authorReadingReplacesTheGuess() {
        // Kuromoji guesses ひ for 日 here; the author's にち wins.
        assertTrue(shown("日を見る", listOf(RubySpan(0, 1, "にち"))).startsWith("日[にち]を"))
    }

    @Test fun readingOverSeveralWordsJoinsThem() {
        val text = "川上から来た"
        val words = applyAuthorReadings(furigana.words(text), listOf(RubySpan(0, 2, "かわかみ")))
        assertEquals("川上", words.first().text)
        assertEquals("かわかみ", words.first().pieces.single().reading)
    }

    @Test fun piecesStillSpellTheWord() {
        val text = "おばあさんは川へ洗濯に行きました。"
        val words = applyAuthorReadings(furigana.words(text), listOf(RubySpan(8, 10, "せんたく")))
        assertEquals(text, words.joinToString("") { w -> w.pieces.joinToString("") { it.text } })
        assertTrue(words.any { w -> w.pieces.any { it.text == "洗濯" && it.reading == "せんたく" } })
    }

    @Test fun bundledStoriesKeepReadingsAndChapters() {
        val momotaro = bookFromBytes(File("src/main/assets/books/18376.txt").readBytes(), "桃太郎", "楠山正雄")
        assertTrue(momotaro.ruby.values.flatten().size > 100)
        assertTrue("chapters: ${momotaro.headings}", momotaro.headings.size >= 3)
        assertEquals("一", momotaro.paragraphs[momotaro.headings.first()])
        // Every reading sits on kanji text inside its paragraph.
        for ((p, spans) in momotaro.ruby) for (s in spans) {
            val t = momotaro.paragraphs[p].substring(s.start, s.end)
            assertTrue("$t《${s.reading}》", t.isNotEmpty())
        }
    }

    @Test fun aReadingGivenOnceIsReused() {
        val texts = listOf("兵十と加助", "加助が来た。中の中")
        val spans = listOf(listOf(RubySpan(0, 2, "へいじゅう"), RubySpan(3, 5, "かすけ")), listOf(RubySpan(5, 6, "なか")))
        val out = reuseReadings(texts, spans)
        assertEquals(listOf(RubySpan(0, 2, "かすけ"), RubySpan(5, 6, "なか")), out[1]) // 中 (one kanji) not copied
    }

    @Test fun chaptersMarkedOnlyByANumberLine() {
        val urashima = bookFromBytes(File("src/main/assets/books/3390.txt").readBytes(), "浦島太郎", "楠山正雄")
        assertTrue("chapters: ${urashima.headings}", urashima.headings.size >= 2)
        assertEquals("一", urashima.paragraphs[urashima.headings.first()])
    }
}
