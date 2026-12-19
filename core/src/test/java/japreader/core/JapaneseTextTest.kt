package japreader.core

import japreader.core.text.JapaneseText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseTextTest {
    @Test fun kanaConversion() {
        assertEquals("こーひー", JapaneseText.katakanaToHiragana("コーヒー"))
        assertEquals("タベル", JapaneseText.hiraganaToKatakana("たべる"))
    }

    @Test fun emphatic() {
        assertEquals("すっごーい", JapaneseText.collapseEmphatic("すっっごーーい", removeAll = false))
        assertEquals("すごい", JapaneseText.collapseEmphatic("すっっごーーい", removeAll = true))
        // Leading/trailing emphatic characters are kept.
        assertEquals("ーあーっ", JapaneseText.collapseEmphatic("ーあーっ", removeAll = false))
    }

    @Test fun variantsIncludeHalfWidthAndKana() {
        val v = JapaneseText.variants("ｺｰﾋｰ")
        assertEquals("ｺｰﾋｰ", v.first())
        assertTrue("full-width: $v", "コーヒー" in v)
        assertTrue("hiragana: $v", "こーひー" in v)
    }
}
