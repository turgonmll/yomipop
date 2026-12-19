package japreader.core

import japreader.core.text.TextFile
import org.junit.Assert.assertEquals
import org.junit.Test

class TextFileTest {
    private val aozora = """羅生門
芥川龍之介

-------------------------------------------------------
【テキスト中に現れる記号について】
《》：ルビ
-------------------------------------------------------

　或日の暮方の事である。一人の｜下人《げにん》が、羅生門《らしょうもん》の下で雨やみを待っていた。［＃「待っていた」に傍点］

底本：「芥川龍之介全集１」ちくま文庫
入力：someone
"""

    @Test fun aozoraMarkupIsRemoved() {
        val c = TextFile.cleanAozora(aozora)
        assertEquals("羅生門", c.title)
        assertEquals("羅生門\n芥川龍之介\n\n\n　或日の暮方の事である。一人の下人が、羅生門の下で雨やみを待っていた。", c.text)
    }

    @Test fun plainTextUnchanged() {
        assertEquals(TextFile.Cleaned("", "普通の文章です。"), TextFile.cleanAozora("普通の文章です。"))
    }

    @Test fun encodings() {
        val s = "日本語のテキスト"
        assertEquals(s, TextFile.decode(s.toByteArray(Charsets.UTF_8)))
        assertEquals(s, TextFile.decode(s.toByteArray(charset("windows-31j"))))
        assertEquals(s, TextFile.decode(s.toByteArray(Charsets.UTF_16)))
        assertEquals(s, TextFile.decode(s.toByteArray(charset("EUC-JP"))))
        val long = "吾輩は猫である。名前はまだ無い。どこで生れたかとんと見当がつかぬ。"
        assertEquals(long, TextFile.decode(long.toByteArray(charset("EUC-JP"))))
        assertEquals(long, TextFile.decode(long.toByteArray(charset("windows-31j"))))
        assertEquals(s, TextFile.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + s.toByteArray()))
    }
}
