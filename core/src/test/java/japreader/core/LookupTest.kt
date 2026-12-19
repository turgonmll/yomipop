package japreader.core

import japreader.core.lookup.Lookup
import japreader.core.lookup.TermResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LookupTest {
    @Before fun setUp() {
        TestData.requireJmdict()
        TestData.requireTransforms()
    }

    private val lookup by lazy { Lookup(TestData.jmdict, TestData.deinflector) }

    private fun top(text: String): TermResult {
        return lookup.lookup(text).results.first()
    }

    @Test fun conjugatedVerbInSentence() {
        val t = top("食べさせられたくなかった。")
        assertEquals("食べる", t.expression)
        assertEquals("食べさせられたくなかった", t.matchedText)
    }

    @Test fun longestMatchFirst() {
        val t = top("日本語を勉強しています")
        assertEquals("日本語", t.expression)
        assertEquals("勉強", top("勉強しています").expression)
    }

    @Test fun kanaAndKatakana() {
        // JMdict files coffee under 珈琲 with reading コーヒー (as Yomitan shows it).
        assertEquals("コーヒー", top("コーヒーを飲む").reading)
        assertEquals("コーヒー", top("ｺｰﾋｰ").reading)
        assertEquals("食べる", top("たべた").expression)
    }

    @Test fun emphaticAndColloquial() {
        assertEquals("凄い", top("すっごーーい！").expression)
        assertEquals("食べる", top("食べてる").expression)
    }

    @Test fun adjectivesAndIrregular() {
        assertEquals("高い", top("高くない").expression)
        assertEquals("来る", top("来なかった").expression)
        assertEquals("する", top("しなければ").expression)
    }

    @Test fun nothingForNonJapanese() {
        assertEquals(0, lookup.lookup("。。。").results.size)
        assertEquals(0, lookup.lookup("").results.size)
    }

    @Test fun speed() {
        lookup.lookup("食べる") // warm up
        val texts = listOf("食べさせられたくなかった。", "日本語を勉強しています", "すっごーーい！", "コーヒーを飲む", "東京特許許可局長今日急遽休暇許可拒否")
        val start = System.nanoTime()
        repeat(10) { texts.forEach { lookup.lookup(it) } }
        val ms = (System.nanoTime() - start) / 1e6 / (10 * texts.size)
        println("Average lookup: %.1f ms".format(ms))
        assertTrue("lookups should take milliseconds, not tenths of a second", ms < 100)
    }
}
