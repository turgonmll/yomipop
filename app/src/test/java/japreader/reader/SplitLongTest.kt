package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A whole story in one paragraph is cut at sentence ends into readable pieces, losing nothing. */
class SplitLongTest {
    @Test fun shortStaysWhole() {
        assertEquals(listOf("短い文です。"), Doc.splitLong("短い文です。"))
    }

    @Test fun longIsCutAfterSentences() {
        val sentence = "ごんは、村の小川のつつみまで出てきました。「そうか」と兵十は言いました。"
        val text = sentence.repeat(60)
        val parts = Doc.splitLong(text)
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 600 })
        assertTrue(parts.dropLast(1).all { it.endsWith("。") || it.endsWith("」") })
    }

    @Test fun noSentenceEndsStillCut() {
        val parts = Doc.splitLong("あ".repeat(1500))
        assertEquals(1500, parts.sumOf { it.length })
        assertTrue(parts.all { it.length <= 600 })
    }
}
