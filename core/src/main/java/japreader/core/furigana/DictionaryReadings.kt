package japreader.core.furigana

import japreader.core.deinflect.Deinflector
import japreader.core.dict.TermReading
import japreader.core.dict.TermStore
import japreader.core.lookup.FrequencyData
import japreader.core.lookup.LookupResult
import japreader.core.lookup.TermResult
import japreader.core.text.JapaneseText

/**
 * Makes the furigana and the dictionary popup agree. The tokenizer has its own word
 * list: it splits words the dictionaries know whole (一|人 → いちにん) and gives some a
 * reading the dictionaries lack or list as the rare one (日本 → にっぽん).
 */
class DictionaryReadings(private val store: TermStore, private val deinflector: Deinflector) {

    /** The words of several paragraphs with their readings checked against the dictionaries (one query for all). */
    fun correct(paragraphs: List<List<Word>>): List<List<Word>> {
        val texts = HashSet<String>()
        for (words in paragraphs) for (i in words.indices) for (j in i..lastOf(words, i)) {
            if (mayCorrect(words, i, j)) texts += textOf(words, i, j)
        }
        for (words in paragraphs) for (i in words.indices) for ((_, c) in conjugated(words, i)) texts += c.text
        for (words in paragraphs) for (w in words) if (hasStem(w)) texts += w.base
        if (texts.isEmpty()) return paragraphs
        val readings = store.findReadings(texts).filter { it.reading.isNotEmpty() }.groupBy { it.expression }
        if (readings.isEmpty()) return paragraphs
        // Only words with a choice of readings need frequencies.
        val stems = paragraphs.flatMapTo(HashSet()) { words -> words.filter(::hasStem).map { it.base } }
        val ranks = FrequencyData.ranks(store, readings.filter { (e, r) -> e in stems || r.distinctBy { it.reading }.size > 1 }.keys, written = true)
        return paragraphs.map { correct(it, readings, ranks) }
    }

    private fun correct(
        words: List<Word>, readings: Map<String, List<TermReading>>, ranks: Map<Pair<String, String>, Int>,
    ): List<Word> {
        val out = ArrayList<Word>(words.size)
        var i = 0
        while (i < words.size) {
            (unknownVerb(words, i, readings, ranks) ?: big(words, i))?.let { out += words[i++].copy(pieces = listOf(it)); continue }
            stem(words[i], readings, ranks)?.let { out += words[i++].copy(pieces = it); continue }
            // The longest run of words that the dictionaries know as one word.
            val j = (lastOf(words, i) downTo i).firstOrNull { mayCorrect(words, i, it) && textOf(words, i, it) in readings }
            if (j == null || i == j && words[i].text == "何") {
                val w = words[i++]
                val nan = w.text == "何" && words.getOrNull(i)?.text?.firstOrNull()?.let { it in NAN } == true
                out += if (nan) w.copy(pieces = listOf(Ruby("何", "なん"))) else w
                continue
            }
            val text = textOf(words, i, j)
            val shown = words.subList(i, j + 1).map { it.kana }.let { k -> if (null in k) null else k.joinToString("") }
            val better = if (i == j && standsAlone(words, i)) alone(words[i], shown, readings.getValue(text), ranks)
            else choose(text, shown, words.subList(i, j + 1), readings.getValue(text), ranks)
            if (better == null) for (k in i..j) out += words[k]
            else out += Word(words[i].start, text, Furigana.align(text, better), if (i == j) words[i].base else text, words[j].pos)
            i = j + 1
        }
        return out
    }

    /** The reading to show instead of [shown], or null to keep it. */
    private fun choose(
        text: String, shown: String?, words: List<Word>, all: List<TermReading>, ranks: Map<Pair<String, String>, Int>,
    ): String? {
        val last = words.last().pos
        // 向う as a noun is むこう: the verb むかう is another word.
        val entries = if (last.startsWith("動詞") || last.startsWith("形容詞")) all else all.filter { it.rules.isEmpty() }
        if (entries.isEmpty()) return null
        fun rank(reading: String) = ranks[text to reading] ?: Int.MAX_VALUE
        val best = entries.minWith(compareBy({ rank(it.reading) }, { it.priority }, { -it.score })).reading
        val bestKana = JapaneseText.katakanaToHiragana(best)
        if (bestKana == shown) return null
        // One kanji alone depends on the sentence (人 ひと, じん, にん), which the tokenizer looks at.
        if (shown != null && text.codePointCount(0, text.length) < 2 || text in KEEP) return null
        // Several words the dictionaries know as one (木葉|微塵 こっぱみじん) are that word, not a name.
        val name = words.size == 1 && words[0].pos.startsWith(PROPER_NOUN)
        // A place or company the dictionaries read differently is probably another name.
        if (entries.none { JapaneseText.katakanaToHiragana(it.reading) == shown }) return if (name) null else bestKana
        // Both readings are in the dictionaries: the more common one.
        if (!last.startsWith("名詞") && !last.startsWith("副詞")) return null
        val shownRank = entries.filter { JapaneseText.katakanaToHiragana(it.reading) == shown }.minOf { rank(it.reading) }
        return bestKana.takeIf { rank(best) != Int.MAX_VALUE && rank(best) < shownRank }
    }

    /**
     * The longest texts first that start at [i], a kanji the tokenizer has no reading for,
     * and go on in kana, with the dictionary forms they may be conjugated from (怺|え → 怺える).
     */
    private fun conjugated(words: List<Word>, i: Int): List<Pair<Int, Deinflector.Candidate>> {
        val w = words[i]
        if (!w.text.codePoints().allMatch(JapaneseText::isKanji)) return emptyList()
        // Or one it took for a noun, cut off from its ending (賞|め|て, 凄|じい).
        if (w.kana != null) {
            if (w.text.codePointCount(0, w.text.length) != 1 || w.pos.startsWith("名詞,サ変") ||
                !w.pos.startsWith("名詞") && !w.pos.startsWith("形容詞")
            ) return emptyList()
            val next = words.getOrNull(i + 1) ?: return emptyList()
            if (next.pos.startsWith("助") || !w.pos.startsWith("形容詞") && next.text in SEPARATE) return emptyList()
        }
        val kana = StringBuilder()
        val ends = HashSet<Int>()
        for (k in i + 1 until minOf(i + MAX_WORDS, words.size)) {
            val t = words[k].text
            kana.append(t.takeWhile(JapaneseText::isHiragana))
            if (!t.all(JapaneseText::isHiragana)) break
            ends += kana.length
        }
        return (minOf(kana.length, MAX_ENDING) downTo 1).filter { w.kana == null || it in ends }.flatMap { n ->
            deinflector.deinflect(w.text + kana.substring(0, n)).filter { it.text.startsWith(w.text) && it.text.length > w.text.length }.map { n to it }
        }
    }

    /** 大 before a word in kana is おお (大さわぎ), but 大へん, 大そう, 大てい and 大じ are たい and だい. */
    private fun big(words: List<Word>, i: Int): Ruby? {
        if (words[i].text != "大" || !words[i].pos.startsWith("接頭詞")) return null
        val next = words.getOrNull(i + 1)?.text ?: return null
        return Ruby("大", "おお").takeIf { next.all(JapaneseText::isHiragana) && listOf("へん", "そう", "てい", "じ").none(next::startsWith) }
    }

    /** Conjugated words whose kanji are read the same in every form. */
    private fun hasStem(w: Word) = (w.pos.startsWith("動詞,自立") || w.pos.startsWith("形容詞,自立")) && w.kana != null &&
        w.pieces.first().reading != null && w.text.none { it in "来得為" }

    /** The pieces of a conjugated word that the tokenizer reads as no dictionary does (這入っ はいいっ → はいっ). */
    private fun stem(w: Word, readings: Map<String, List<TermReading>>, ranks: Map<Pair<String, String>, Int>): List<Ruby>? {
        if (!hasStem(w) || w.base in KEEP) return null
        val shown = w.pieces.first()
        fun kanji(r: TermReading) = Furigana.align(w.base, JapaneseText.katakanaToHiragana(r.reading)).first()
        val known = readings[w.base].orEmpty().filter { it.rules.isNotEmpty() && kanji(it).text == shown.text }
        if (known.any { kanji(it).kana == shown.kana }) return null
        // Only a reading people use: some spellings are listed just for a rare one (懐しい ゆかしい).
        val best = known.filter { (it.expression to it.reading) in ranks }.minByOrNull { ranks.getValue(it.expression to it.reading) } ?: return null
        return listOf(kanji(best)) + w.pieces.drop(1)
    }

    /** The kanji of a verb or adjective only the dictionaries know, with its reading there. */
    private fun unknownVerb(words: List<Word>, i: Int, readings: Map<String, List<TermReading>>, ranks: Map<Pair<String, String>, Int>): Ruby? {
        val found = conjugated(words, i).flatMap { (n, c) ->
            readings[c.text].orEmpty()
                .filter { Deinflector.conditionsMatch(c.conditions, deinflector.flagsForPartsOfSpeech(it.rules)) }
                .map { n to it }
        }
        // The tokenizer's reading is one of them (没|し ぼっし).
        if (found.any { (_, r) -> Furigana.align(r.expression, JapaneseText.katakanaToHiragana(r.reading)).first().kana == words[i].kana }) return null
        val longest = found.maxOfOrNull { it.first } ?: return null
        val best = found.filter { it.first == longest }.map { it.second }
            .minWith(compareBy({ ranks[it.expression to it.reading] ?: Int.MAX_VALUE }, { it.priority }, { -it.score }))
        return Furigana.align(best.expression, JapaneseText.katakanaToHiragana(best.reading)).first()
            .takeIf { it.text == words[i].text && it.reading != null }
    }

    /**
     * A kanji the tokenizer read as an ending (東京都 と, 笑顔 がお) or with a rare reading,
     * though it stands alone (都 みやこ, 顔 かお): its reading as a word of its own.
     */
    private fun alone(word: Word, shown: String?, entries: List<TermReading>, ranks: Map<Pair<String, String>, Int>): String? {
        val known = entries.map { JapaneseText.katakanaToHiragana(it.reading) }
        ALONE[word.text]?.let { return it.takeIf { it in known && it != shown } }
        if (!word.pos.startsWith(ENDING)) return null
        val best = entries.minBy { ranks[word.text to it.reading] ?: Int.MAX_VALUE }.reading
        return JapaneseText.katakanaToHiragana(best).takeIf { (word.text to best) in ranks && it != shown }
    }

    /** Whether [i] is one kanji with no word before or after it that it could belong to. */
    private fun standsAlone(words: List<Word>, i: Int): Boolean {
        val w = words[i]
        if (w.text.codePointCount(0, w.text.length) != 1 || !JapaneseText.containsKanji(w.text) || w.text == "方") return false
        if (w.text !in ALONE && !w.pos.startsWith(ENDING) || w.pos.startsWith(PROPER_NOUN) && w.text != "露") return false
        if (w.pos.startsWith("名詞,接尾,人名") || w.pos.startsWith("名詞,接尾,助数詞")) return false
        if (words.getOrNull(i + 1)?.text?.let { JapaneseText.isKanji(it.codePointAt(0)) } == true) return false
        val before = words.getOrNull(i - 1) ?: return true
        return when {
            before.pos.startsWith("記号") -> before.text.last() in "、。「『（　！？"
            before.pos.startsWith("助詞") -> before.text != "など"
            // 裂ける音, but 怒鳴り声.
            before.pos.startsWith("動詞") -> before.text == before.base
            // Kana the tokenizer does not know become one "noun", particle included (じぶんの|家, するような|顔).
            before.pos.startsWith("名詞") -> before.text.length > 1 && before.text.last() in "のとなたいる"
            else -> listOf("助動詞", "形容詞", "連体詞", "副詞").any { before.pos.startsWith(it) }
        }
    }

    private fun lastOf(words: List<Word>, i: Int) = minOf(i + MAX_WORDS, words.size) - 1

    private fun textOf(words: List<Word>, i: Int, j: Int) =
        if (i == j) words[i].text else buildString { for (k in i..j) append(words[k].text) }

    /** Whether words [i]..[j] may be read as one dictionary word. */
    private fun mayCorrect(words: List<Word>, i: Int, j: Int): Boolean {
        val run = words.subList(i, j + 1)
        if (run.sumOf { it.text.length } > MAX_LENGTH || run.none { JapaneseText.containsKanji(it.text) }) return false
        if (run.any { w -> w.pos.startsWith(PERSON) || w.pos.startsWith("記号") && w.text != "々" || w.text.any { it.isWhitespace() || it in '0'..'9' || it in '０'..'９' } }) return false
        // Inside a longer number: 二十|一日 is not ついたち.
        if (run.first().pos.startsWith(NUMBER) && i > 0 && (words[i - 1].pos.startsWith(NUMBER) || words[i - 1].text.last().isDigit())) return false
        val last = run.last().pos
        if (i == j) {
            // Conjugated words, and endings like 〜人 and 〜月, are read by the tokenizer's rules.
            return standsAlone(words, i) || NOT_ALONE.none { last.startsWith(it) }
        }
        // 今日|は is きょうは, not the greeting こんにちは; 二|十 is にじゅう, not はたち.
        return !last.startsWith(NUMBER) && NOT_AT_AN_END.none { last.startsWith(it) || run.first().pos.startsWith(it) }
    }

    /**
     * [result], a lookup at [start] in the paragraph [words] is from, with the word read as
     * the furigana shows it first (人気: にんき before ひとけ).
     */
    fun agree(result: LookupResult, words: List<Word>, start: Int): LookupResult {
        if (result.results.size < 2) return result
        val forms = HashMap<Int, Set<String>?>()
        fun agrees(r: TermResult): Boolean {
            val length = r.matchedText.length
            val f = forms.getOrPut(length) { kanaBetween(words, start, start + length)?.let { k -> deinflector.deinflect(k).mapTo(HashSet()) { it.text } } }
            return if (f == null) !cutsReading(words, start + length) else JapaneseText.katakanaToHiragana(r.reading.ifEmpty { r.expression }) in f
        }
        // It takes in a particle (今日は), or stops in the middle of a word's reading (今|日本).
        fun badEnd(r: TermResult): Boolean {
            val end = start + r.matchedText.length
            return words.any { it.start > start && it.start + it.text.length == end && it.pos.startsWith("助詞") } || cutsReading(words, end)
        }
        val good = result.results.associateWith(::agrees)
        // Longer matches stay first, except one with a bad end that is read differently.
        val sorted = result.results.sortedWith(
            compareBy({ if (!good.getValue(it) && badEnd(it)) 1 else 0 }, { -it.matchedText.length }, { if (good.getValue(it)) 0 else 1 }),
        )
        return if (sorted == result.results) result else result.copy(results = sorted, length = sorted.first().matchedText.length)
    }

    private fun cutsReading(words: List<Word>, at: Int) = words.any { w ->
        var from = w.start
        w.pieces.any { p -> val s = from; from += p.text.length; p.reading != null && at > s && at < from }
    }

    /** The reading shown over [from] until [to], or null when they cut through a reading. */
    private fun kanaBetween(words: List<Word>, from: Int, to: Int): String? {
        val out = StringBuilder()
        for (w in words) {
            var at = w.start
            for (p in w.pieces) {
                val end = at + p.text.length
                if (at < to && end > from) {
                    if (at >= from && end <= to) out.append(p.kana ?: return null)
                    else if (p.reading != null) return null
                    else {
                        val part = p.text.substring(maxOf(from, at) - at, minOf(to, end) - at)
                        if (JapaneseText.containsKanji(part)) return null
                        out.append(JapaneseText.katakanaToHiragana(part))
                    }
                }
                at = end
            }
        }
        return out.toString().ifEmpty { null }
    }

    private companion object {
        /** The longest run of the tokenizer's words, and of characters, looked for as one dictionary word. */
        const val MAX_WORDS = 5
        const val MAX_LENGTH = 10
        /** The most kana after an unknown kanji taken as its conjugation. */
        const val MAX_ENDING = 6
        /** Words of their own after a noun, not its ending (今いる, 時ある). */
        val SEPARATE = setOf("いる", "い", "ある", "あり", "あっ", "なる", "なり", "なっ", "する", "ない", "なく", "なし")
        const val ENDING = "名詞,接尾"
        /** Nouns the tokenizer reads wrongly, or whose reading as an ending is the more common one. */
        val ALONE = mapOf("都" to "みやこ", "寺" to "てら", "間" to "あいだ", "後" to "あと", "土" to "つち", "他" to "ほか",
            "露" to "つゆ", "勢" to "いきおい",
            "獣" to "けもの", "隙" to "すき", "薪" to "まき", "蓮" to "はす")
        const val NUMBER = "名詞,数"
        const val PROPER_NOUN = "名詞,固有名詞"
        const val PERSON = "名詞,固有名詞,人名"
        val NOT_ALONE = listOf("動詞", "形容詞", "助動詞", "助詞", "接頭詞", "名詞,接尾", "名詞,非自立", NUMBER)
        val NOT_AT_AN_END = listOf("助詞", "助動詞", "動詞,接尾")
        /** そのた, そのご and なつかしい: the JPDB list counts these only as そのほか, そのあと and ゆかしい. */
        val KEEP = setOf("その他", "その後", "懐しい")
        /** 何 is なん before these (何と, 何の, 何で, 何だ), else なに. */
        const val NAN = "とのでだて"
    }
}
