package japreader.core

import japreader.core.text.Aozora
import japreader.core.text.RubySpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AozoraTest {
    @Test fun readingsCoverTheKanjiRunBeforeThem() {
        val p = Aozora.line("　おじいさんは山へしば刈《か》りに、川上《かわかみ》から")!!
        assertEquals("おじいさんは山へしば刈りに、川上から", p.text)
        assertEquals(listOf(RubySpan(10, 11, "か"), RubySpan(14, 16, "かわかみ")), p.ruby)
        assertEquals("刈", p.text.substring(10, 11))
        assertEquals("川上", p.text.substring(14, 16))
    }

    @Test fun barMarksWhereAReadingStarts() {
        val p = Aozora.line("一｜羽《わ》の鳥")!!
        assertEquals("一羽の鳥", p.text)
        assertEquals(listOf(RubySpan(1, 2, "わ")), p.ruby)
    }

    @Test fun katakanaReadingsBecomeHiragana() {
        assertEquals("ろうそく", Aozora.line("蝋燭《ロウソク》")!!.ruby.single().reading)
    }

    @Test fun headingsAndNotes() {
        val h = Aozora.line("［＃５字下げ］一［＃「一」は中見出し］")!!
        assertEquals("一", h.text)
        assertTrue(h.heading)
        assertEquals(false, Aozora.line("［＃ここから４字下げ］")!!.heading)
    }

    @Test fun bookTitlesInDoubleBracketsStay() {
        assertEquals("《吾輩は猫である》を読む", Aozora.line("《吾輩は猫である》を読む")!!.text)
    }

    @Test fun plainTextIsNotAozora() {
        assertNull(Aozora.paragraphs("普通の文章です。"))
    }
}
