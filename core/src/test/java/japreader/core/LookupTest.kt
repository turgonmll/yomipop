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

    /** What a tap on [char] in [text] finds, with the text marked. */
    private fun tap(text: String, char: Int): Pair<String, String?> {
        val (start, r) = lookup.lookupAt(text, char, furigana.words(text).map { it.start })
        return text.substring(start, start + r.matchedLength) to r.results.firstOrNull()?.reading
    }
    private val furigana by lazy { japreader.core.furigana.Furigana() }

    @Test fun tapsInsideKatakanaCompounds() {
        assertEquals("アプリ" to "アプリ", tap("スマートフォンアプリ", 9))
        assertEquals("スマートフォン" to "スマートフォン", tap("スマートフォンアプリ", 3))
        assertEquals("スタジアム" to "スタジアム", tap("サッカースタジアムで", 5))
        assertEquals("サイバーセキュリティー" to "サイバーセキュリティー", tap("サイバーセキュリティー", 10))
    }

    @Test fun unknownKatakanaNamesAreNotCutUp() {
        for (i in 0..5) assertEquals("ゼレンスキー" to null, tap("ゼレンスキー大統領", i))
        for (i in 0..3) assertEquals("プーチン" to null, tap("プーチン大統領", i))
        // A second tap still reaches the parts.
        val (start, r) = lookup.lookupTap("ゼレンスキー", 3, listOf(0), 0..5)
        assertEquals(3 to "スキー", start to r.results.first().reading)
    }

    @Test fun drawnOutSounds() {
        assertEquals("キシキシキシキシッ" to "きしきし", tap("キシキシキシキシッ", 5))
        assertEquals("キュッ" to "きゅっと", tap("キュッ", 0))
        assertEquals("ドンブラコッコ" to "どんぶらこ", tap("ドンブラコッコ", 6))
    }

    @Test fun katakanaSpellings() {
        assertEquals("キャッチ・ボール" to "キャッチボール", tap("キャッチ・ボールを", 6).let { it.first to it.second?.replace("・", "") })
        assertEquals("エレヴェーター" to "エレベーター", tap("エレヴェーター", 2))
        assertEquals("コーヒー", top("コーヒ").reading)
        assertEquals("プロセサー" to "プロセッサー", tap("プロセサー", 3))
        assertEquals("インタチェンジ" to "インターチェンジ", tap("インタチェンジ", 4))
        assertEquals("ピッチャー" to "ピッチャー", tap("ピッチャーズ・プレート", 5))
    }

    @Test fun katakanaLeavesOutSoundAlikes() {
        assertTrue(lookup.lookup("サーバー").results.none { it.reading == "さば" })
        assertTrue(lookup.lookup("カード").results.none { it.reading == "かど" })
        // Japanese words written in katakana are still found.
        assertEquals("やばい", top("ヤバーイ").reading)
        assertEquals("サボる", top("サボった").reading)
        assertTrue(lookup.lookup("ヒト").results.any { "人" == it.expression || it.otherForms.any { f -> f.first == "人" } })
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
