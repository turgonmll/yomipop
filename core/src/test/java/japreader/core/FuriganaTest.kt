package japreader.core

import japreader.core.furigana.Furigana
import japreader.core.furigana.Ruby
import org.junit.Assert.assertEquals
import org.junit.Test

class FuriganaTest {
    @Test fun alignKeepsKanaOutOfTheReading() {
        assertEquals(listOf(Ruby("食", "た"), Ruby("べ", null)), Furigana.align("食べ", "たべ"))
        assertEquals(
            listOf(Ruby("持", "も"), Ruby("ち", null), Ruby("込", "こ"), Ruby("む", null)),
            Furigana.align("持ち込む", "もちこむ"),
        )
        assertEquals(listOf(Ruby("日本", "にほん")), Furigana.align("日本", "にほん"))
        assertEquals(listOf(Ruby("ひらがな", null)), Furigana.align("ひらがな", "ひらがな"))
        // Katakana in the word is compared as hiragana.
        assertEquals(listOf(Ruby("消", "け"), Ruby("しゴム", null)), Furigana.align("消しゴム", "けしごむ"))
        // Kana that don't line up: one reading over the whole word.
        assertEquals(listOf(Ruby("一ヶ月", "いっかげつ")), Furigana.align("一ヶ月", "いっかげつ"))
    }

    @Test fun sentence() {
        val f = Furigana()
        val text = "去年、東京の住宅で母親を殺害した。"
        val words = f.words(text)
        assertEquals(text, words.joinToString("") { it.text })
        words.forEach { assertEquals(it.text, text.substring(it.start, it.start + it.text.length)) }
        val readings = words.flatMap { it.pieces }.filter { it.reading != null }.associate { it.text to it.reading }
        assertEquals("きょねん", readings["去年"])
        assertEquals("とうきょう", readings["東京"])
        assertEquals("さつがい", readings["殺害"])
        assertEquals("する", words.first { it.text == "し" }.base)
        val date = f.words("2026年12月17日").flatMap { it.pieces }.filter { it.reading != null }
        // "12月" is one word for Kuromoji: its reading goes over the number too.
        assertEquals(listOf("ねん", "じゅうにがつ", "にち"), date.map { it.reading })
        assertEquals("2026年12月17日", f.words("2026年12月17日").joinToString("") { it.text })
    }
}
