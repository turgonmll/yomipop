package japreader.core

import japreader.core.dict.DictionaryInfo
import japreader.core.dict.InMemoryTermStore
import japreader.core.dict.TermMetaRow
import japreader.core.dict.TermRow
import japreader.core.dict.YomitanImporter
import japreader.core.furigana.DictionaryReadings
import japreader.core.furigana.Furigana
import japreader.core.furigana.Word
import japreader.core.lookup.Lookup
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Furigana and dictionary results show the same reading. */
class DictionaryReadingsTest {
    private val furigana by lazy { Furigana() }

    private fun store(vararg terms: Triple<String, String, String>, ranks: List<Pair<String, String>> = emptyList()) =
        InMemoryTermStore().apply {
            val id = beginDictionary(DictionaryInfo(title = "t", revision = "1", format = 3))
            addTerms(id, terms.mapIndexed { i, (e, r, rules) ->
                TermRow(e, r, emptyList(), rules.split(' ').filter { it.isNotEmpty() }, 0, "[\"x\"]", i + 1L, emptyList())
            })
            addTermMeta(id, ranks.map { (e, json) -> TermMetaRow(e, "freq", json) })
            commitDictionary(id)
        }

    private fun rank(reading: String, value: Int, kana: Boolean = false) =
        """{"reading":"$reading","frequency":{"value":$value,"displayValue":"$value${if (kana) "㋕" else ""}"}}"""

    private fun show(words: List<Word>) =
        words.joinToString("") { w -> w.pieces.joinToString("") { p -> p.text + (p.reading?.let { "[$it]" } ?: "") } }

    private fun corrected(store: InMemoryTermStore, text: String): List<Word> {
        val words = DictionaryReadings(store, TestData.deinflector).correct(listOf(furigana.words(text))).single()
        assertEquals(text, words.joinToString("") { it.text })
        words.forEach { assertEquals(it.text, text.substring(it.start, it.start + it.text.length)) }
        return words
    }

    @Test fun wordsTheTokenizerSplitsAreReadWhole() {
        val s = store(Triple("一人", "ひとり", ""), Triple("一日", "ついたち", ""), Triple("二十", "はたち", ""))
        assertEquals("一人[ひとり]で", show(corrected(s, "一人で")))
        // Part of a longer number is not a word of its own, nor is a number an age.
        assertEquals("二[に]十[じゅう]一[いち]日[にち]", show(corrected(s, "二十一日")))
        assertEquals("二[に]十[じゅう]本[ほん]", show(corrected(s, "二十本")))
    }

    @Test fun theMoreCommonReadingWins() {
        val terms = arrayOf(Triple("日本", "にっぽん", ""), Triple("日本", "にほん", ""))
        assertEquals("日本[にほん]", show(corrected(store(*terms, ranks = listOf("日本" to rank("にほん", 800))), "日本")))
        // How common a word is in kana says nothing about its kanji; without ranks nothing changes.
        assertEquals("日本[にっぽん]", show(corrected(store(*terms, ranks = listOf("日本" to rank("にほん", 800, kana = true))), "日本")))
        assertEquals("日本[にっぽん]", show(corrected(store(*terms), "日本")))
    }

    @Test fun otherWordsWithTheSameSpellingAreLeftOut() {
        // むかう is the verb; 向う here is the noun むこう.
        assertEquals("向[むこ]うを見[み]る", show(corrected(store(Triple("向う", "むかう", "v5")), "向うを見る")))
        assertEquals("今日[きょう]は", show(corrected(store(Triple("今日は", "こんにちは", "")), "今日は")))
        assertEquals("何[なん]と言[い]う", show(corrected(store(Triple("何", "なに", "")), "何と言う")))
    }

    @Test fun wordsTheTokenizerDoesNotKnowAreReadFromTheDictionary() {
        TestData.requireTransforms()
        val s = store(
            Triple("怺える", "こらえる", "v1"), Triple("怺", "こ", ""), Triple("賞める", "ほめる", "v1"),
            Triple("中々", "なかなか", ""), Triple("木葉微塵", "こっぱみじん", ""), Triple("這入る", "はいる", "v5"),
            ranks = listOf("這入る" to rank("はいる", 5000)),
        )
        assertEquals("怺[こら]えた。", show(corrected(s, "怺えた。")))
        assertEquals("賞[ほ]めている。", show(corrected(s, "賞めている。")))
        assertEquals("中々[なかなか]口[くち]には", show(corrected(s, "中々口には")))
        assertEquals("木葉微塵[こっぱみじん]に", show(corrected(s, "木葉微塵に")))
        assertEquals("中[なか]へ這入[はい]った。", show(corrected(s, "中へ這入った。")))
    }

    @Test fun bigBeforeKana() {
        val s = store(Triple("水", "みず", ""))
        assertEquals("水[みず]だと大[おお]さわぎをした。", show(corrected(s, "水だと大さわぎをした。")))
    }

    @Test fun withoutDictionariesNothingChanges() {
        val words = furigana.words("一人で日本へ行く。")
        assertEquals(words, DictionaryReadings(InMemoryTermStore(), TestData.deinflector).correct(listOf(words)).single())
    }

    @Test fun lookupListsTheShownReadingFirst() {
        TestData.requireTransforms()
        val s = store(Triple("開く", "あく", "v5"), Triple("開く", "ひらく", "v5"), Triple("今日は", "こんにちは", ""), Triple("今日", "きょう", ""))
        val d = DictionaryReadings(s, TestData.deinflector)
        fun first(text: String, words: List<Word> = furigana.words(text)) = d.agree(Lookup(s, TestData.deinflector).lookup(text), words, 0)
        assertEquals("ひらく", first("開いた").results.first().reading)
        val today = first("今日は寒い")
        assertEquals("きょう", today.results.first().reading)
        assertEquals(2, today.matchedLength)
    }

    /** The real dictionaries (tools/fetch-test-data.sh). */
    @Test fun realDictionaries() {
        val jpdb = File(TestData.root, "testdata/JPDB_freq.zip")
        TestData.requireJmdict()
        assumeTrue(jpdb.exists())
        val s = InMemoryTermStore().also { YomitanImporter(it).import(TestData.jmdictZip); YomitanImporter(it).import(jpdb) }
        for ((text, expected) in listOf(
            "明日は一人で日本へ行きます。" to "明日[あした]は一人[ひとり]で日本[にほん]へ行[い]きます。",
            "昨日、二人の大人が来た。" to "昨日[きのう]、二人[ふたり]の大人[おとな]が来[き]た。",
            "三日の夜中、大勢の人が来た。" to "三日[みっか]の夜中[よなか]、大勢[おおぜい]の人[ひと]が来[き]た。",
            "その後、向うへ行った。" to "その後[ご]、向[むこ]うへ行[い]った。",
            "繁昌を極めた都です。東京都の人。" to "繁昌[はんじょう]を極[きわ]めた都[みやこ]です。東京[とうきょう]都[と]の人[ひと]。",
            "大きな音がして、怒鳴り声がした。" to "大[おお]きな音[おと]がして、怒鳴[どな]り声[ごえ]がした。",
            "帯の間に土を入れた。" to "帯[おび]の間[あいだ]に土[つち]を入[い]れた。",
            "二十人が一日中寝た。" to "二[に]十[じゅう]人[にん]が一日中[いちにちじゅう]寝[ね]た。",
        )) assertEquals(expected, show(corrected(s, text)))
    }
}