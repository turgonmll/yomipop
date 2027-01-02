// Term lookup after Yomitan's ext/js/language/translator.js (GPL-3.0):
// try the longest text first, deinflect every spelling variant, keep dictionary
// entries whose word class fits the deinflection, sort like Yomitan.
package japreader.core.lookup

import japreader.core.deinflect.Deinflector
import japreader.core.dict.TermRecord
import japreader.core.dict.TermStore
import japreader.core.text.JapaneseText

/** One headword in the results: all senses for one (expression, reading). */
data class TermResult(
    val expression: String,
    val reading: String,
    /** The text from the source that matched, e.g. 食べさせられた. */
    val matchedText: String,
    /** Transforms that lead from the matched text to the expression, in reading order. */
    val inflections: List<String>,
    /** Senses in dictionary order, grouped by dictionary in priority order. */
    val senses: List<TermRecord>,
    /** Frequency rank from a frequency dictionary, lower = more common; null if none installed. */
    val frequencyRank: Int?,
    /** Other spellings of the same dictionary entry (same sequence number), e.g. 珈琲 for コーヒー. */
    val otherForms: List<Pair<String, String>> = emptyList(),
)

/**
 * [kanji]: set when no word matched but the text starts with a kanji, so the app can show
 * that kanji from a kanji dictionary (KANJIDIC) instead of "no match".
 */
data class LookupResult(val results: List<TermResult>, val kanji: String? = null, private val length: Int? = null) {
    /** Length of the longest match (or of [kanji], or [length] when set): how much text the popup should highlight. */
    val matchedLength: Int get() = length ?: results.maxOfOrNull { it.matchedText.length } ?: kanji?.length ?: 0
}

class Lookup(private val store: TermStore, private val deinflector: Deinflector) {

    private class Candidate(
        val originalText: String,
        val variantChanged: Boolean,
        val deinflected: Deinflector.Candidate,
        /** The text itself or another way to write the same foreign word, not its hiragana or a shortened form. */
        val close: Boolean,
    )

    private class Hit(val record: TermRecord, val candidate: Candidate) {
        /** A foreign word found as written: サーバー → サーバー, not 鯖. */
        val katakana get() = candidate.close && candidate.deinflected.transforms.isEmpty() && candidate.deinflected.text.all(JapaneseText::inKatakanaWord)
    }

    /**
     * Look up the word that a tap on [text] at [index] lands in, rather than only what
     * starts there (a tap on 統 in 大統領 should find 大統領, not 統領). [wordStarts] are
     * where the tokenizer's words begin. Tries the start of the tapped word and of up to
     * [WORDS_BACK] words before it, earliest first, and takes the first match that
     * reaches the tapped character; failing that, looks up from [index] itself.
     * Inside a katakana word, see [lookupKatakana].
     * Returns where the match starts and the result.
     */
    fun lookupAt(text: String, index: Int, wordStarts: List<Int>): Pair<Int, LookupResult> {
        val inWord = if (index in text.indices && JapaneseText.joinsKatakana(text, index)) index - 1 else index
        JapaneseText.katakanaRun(text, inWord)?.let { run -> if (run.last > run.first) return lookupKatakana(text, inWord, run, wordStarts) }
        val before = wordStarts.filter { it <= index }.sorted()
        val tries = before.takeLast(WORDS_BACK + 1).filter { index - it < MAX_BACK }
        for (start in tries) {
            if (start == index) break
            val r = lookup(text.substring(start))
            if (r.matchedLength > 0 && start + r.matchedLength > index) return start to r
        }
        return index to lookup(text.substring(index))
    }

    /**
     * A tap at [index] inside the katakana [run] (without ・). The tokenizer leaves compounds
     * it does not know in one piece (スマートフォンアプリ), so they are split into dictionary
     * words here. A name no dictionary has (ゼレンスキー without JMnedict) is marked whole,
     * without results, rather than showing the Japanese words its syllables happen to spell.
     */
    private fun lookupKatakana(text: String, index: Int, run: IntRange, wordStarts: List<Int>): Pair<Int, LookupResult> {
        // The whole run, with what belongs to it: キャッチ・ボール, サボった, 超カッコいい.
        var first = run.first
        while (first >= 2 && text[first - 1] == '・') first = JapaneseText.katakanaRun(text, first - 2)?.first ?: break
        val parts = (first until run.first).filter { it == first || text[it - 1] == '・' }
        val before = wordStarts.filter { it < run.first }.sorted().takeLast(WORDS_BACK)
        for (start in (before + parts + run.first).distinct().sorted().filter { index - it < LONGEST_KATAKANA }) {
            val r = lookup(text.substring(start))
            if (start + r.matchedLength > run.last) return start to r
        }
        val word = text.substring(run.first, run.last + 1)
        (soundEffect(word) ?: nearSpelling(word))?.let { return run.first to it }
        val pieces = splitKatakana(word)
        val piece = pieces.firstOrNull { index - run.first in it }
            // The ズ of ピッチャーズ・プレート belongs to ピッチャー.
            ?: pieces.lastOrNull()?.takeIf { word.last() == 'ズ' && index == run.last && it.last == word.length - 2 }
            ?: return run.first to LookupResult(emptyList(), length = word.length)
        val start = run.first + piece.first
        val length = piece.last - piece.first + 1
        val r = lookup(text.substring(start))
        return start to if (r.matchedLength == length) r else lookup(text.substring(start), maxLength = length)
    }

    /**
     * Sounds are drawn out at will: キシキシキシキシッ is きしきし, ドンブラコッコ is どんぶらこ.
     * The dictionary's form, with all of [word] marked; null when it is not one.
     */
    private fun soundEffect(word: String): LookupResult? {
        val unit = REPEATED.matchEntire(word)?.groupValues?.get(1)
        val tries = listOfNotNull(unit?.let { it + it }, word.takeIf { ECHO.containsMatchIn(it) })
        for (t in tries) {
            val found = lookup(t, everything = true).results.filter {
                it.inflections.isEmpty() && it.matchedText.length >= (if (t == word) word.length - 2 else t.length) && it.matchedText.length >= 4
            }
            if (found.isNotEmpty()) return LookupResult(found, length = word.length)
        }
        // Short sounds are listed with their と: キュッ is きゅっと, ガクン is がくんと.
        if (word.length in 3..4 && word.last() in "ッンリ") {
            val adverb = JapaneseText.katakanaToHiragana(word) + 'と'
            val found = lookup(adverb).results.filter { it.matchedText == adverb && it.inflections.isEmpty() && it.expression == adverb }
            if (found.isNotEmpty()) return LookupResult(found, length = word.length)
        }
        return null
    }

    /** An ordinary word spelled with one ッ or ー more or less: プロセサー is プロセッサー, インタチェンジ is インターチェンジ. */
    private fun nearSpelling(word: String): LookupResult? {
        if (word.length < 5) return null
        val near = LinkedHashSet<String>()
        for (i in 1 until word.length) {
            if (word[i] in SHORTENED) near += word.removeRange(i, i + 1)
            else if (word[i - 1] !in SHORTENED && word[i] !in NOT_FIRST) { near += word.substring(0, i) + 'ー' + word.substring(i); near += word.substring(0, i) + 'ッ' + word.substring(i) }
        }
        val names = nameDictionaries()
        val found = store.findTerms(near).filter { it.second.dictionaryId !in names }.mapTo(HashSet()) { it.first }
        val spelling = near.firstOrNull { it in found } ?: return null
        val results = lookup(spelling).results.filter { it.matchedText == spelling }
        return if (results.isEmpty()) null else LookupResult(results, length = word.length)
    }

    /** The dictionary words [word] (all katakana) is made of; parts that are in no dictionary are left out. */
    private fun splitKatakana(word: String): List<IntRange> {
        val parts = HashMap<String, MutableList<IntRange>>()
        for (from in word.indices) {
            if (word[from] in NOT_FIRST) continue
            for (to in from + 1 until minOf(word.length, from + LONGEST_KATAKANA)) {
                if (to + 1 < word.length && word[to + 1] in NOT_FIRST) continue
                val part = word.substring(from, to + 1)
                for (s in JapaneseText.katakanaSpellings(part)) parts.getOrPut(s) { mutableListOf() } += from..to
            }
        }
        val names = nameDictionaries()
        val found = store.findTerms(parts.keys)
        val words = found.filter { it.second.dictionaryId !in names }.flatMapTo(HashSet()) { parts.getValue(it.first) }
        val endingAt = (words + found.flatMap { parts.getValue(it.first) }.filter { it.last - it.first >= 2 }).groupBy { it.last }
        // The cheapest split. Two letters match by chance too easily, so they cost more than a
        // long word; a name (トランプ of ドナルドトランプ) costs a little more than a word.
        val cost = IntArray(word.length + 1)
        val last = arrayOfNulls<IntRange>(word.length + 1)
        for (end in 1..word.length) {
            cost[end] = cost[end - 1] + 4
            for (p in endingAt[end - 1].orEmpty()) {
                val c = cost[p.first] + if (p.last - p.first < 2) 6 else if (p in words) 2 else 3
                if (c < cost[end]) { cost[end] = c; last[end] = p }
            }
        }
        val out = ArrayList<IntRange>()
        var at = word.length
        while (at > 0) { val p = last[at]; if (p == null) at-- else { out += p; at = p.first } }
        // Short words only, or next to an unknown part, are probably pieces of a name (プー|チン, ゼレン|スキー).
        fun length(p: IntRange) = p.last - p.first + 1
        val unknown = word.length - out.sumOf(::length)
        if (unknown == 0 && out.count { length(it) == 2 } <= 1) return out
        return out.filter { if (it.first == 0) length(it) >= 3 else length(it) >= 4 && unknown >= 2 }
    }

    /**
     * A tap at [index] while [current] (start until end) is shown. The first tap finds
     * the whole word ([lookupAt]); tapping again inside the shown word narrows it, so
     * every part can be reached: from the tapped character when it is inside the word
     * (大統領 → 統領), else shorter from the right (大統領 → 大統 → 大), and after a
     * single character, back to the whole word. Returns the match's start and result.
     */
    fun lookupTap(text: String, index: Int, wordStarts: List<Int>, current: IntRange?): Pair<Int, LookupResult> {
        if (current == null || index !in current) return lookupAt(text, index, wordStarts)
        if (index > current.first) {
            val rest = text.substring(index)
            return index to lookup(rest).let { if (it.matchedLength > 0) it else lookup(rest, everything = true) }
        }
        var length = current.last - current.first // one shorter than shown
        while (length > 0) {
            val r = lookup(text.substring(index), maxLength = length, everything = true)
            if (r.matchedLength > 0) return index to r
            length--
        }
        return lookupAt(text, index, wordStarts)
    }

    /**
     * Look up the word at the start of [text]. Only the first [maxLength]
     * characters are considered, as in Yomitan's scan length. [everything]: also show
     * what [keep] would leave out.
     */
    fun lookup(text: String, maxLength: Int = 20, everything: Boolean = false): LookupResult {
        val source = text.trimStart().take(maxLength).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.let { s ->
            // Stop at the first character that cannot be part of a word.
            val end = s.indices.firstOrNull { (s[it].isWhitespace() || s[it] in STOP_CHARS) && !JapaneseText.joinsKatakana(s, it) } ?: -1
            if (end >= 0) s.substring(0, end) else s
        }
        val first = if (source.isEmpty()) "" else source.substring(0, Character.charCount(source.codePointAt(0)))
        if (source.isEmpty() || !JapaneseText.hasJapanese(first) && !Character.isLetterOrDigit(source.codePointAt(0))) {
            return LookupResult(emptyList())
        }

        // 1. Every prefix (longest first) × spelling variant × deinflection.
        val candidates = mutableListOf<Candidate>()
        for (len in source.length downTo 1) {
            if (len < source.length && source[len - 1].isHighSurrogate()) continue
            val raw = source.substring(0, len)
            // Inside a word, a missing or extra ー is another word (ファー|スト is not ファ).
            val inside = len < source.length && JapaneseText.inKatakanaWord(source[len])
            val spellings = JapaneseText.katakanaSpellings(raw, ending = !inside)
            for (variant in spellings + (JapaneseText.variants(raw) - spellings)) {
                for (d in deinflector.deinflect(variant)) {
                    candidates += Candidate(raw, variant != raw, d, variant in spellings)
                }
            }
        }
        val byText = candidates.groupBy { it.deinflected.text }

        // 2. Look up all distinct deinflected texts at once; keep entries whose word class fits.
        val hits = mutableListOf<Hit>()
        for ((matched, record) in store.findTerms(byText.keys)) {
            val entryFlags = deinflector.flagsForPartsOfSpeech(record.row.rules)
            for (c in byText[matched].orEmpty()) {
                if (Deinflector.conditionsMatch(c.deinflected.conditions, entryFlags)) hits += Hit(record, c)
            }
        }

        // 3. Best explanation per entry: longest source, then fewest changes.
        val best = keep(source, hits, everything).groupBy { it.record.id }.values.map { group -> group.minWith(hitOrder) }

        // 4. Group senses into headwords, then sort headwords.
        val dictionaries = store.dictionaries()
        val priority = dictionaries.associate { it.id to it.priority }
        val sequenced = dictionaries.filter { it.sequenced }.map { it.id }.toSet()
        val ranks = FrequencyData.ranks(store, best.map { it.record.row.expression }.distinct())
        val results = best.groupBy { it.record.row.expression to it.record.row.reading }.map { (key, group) ->
            val top = group.minWith(hitOrder)
            TermResult(
                expression = key.first,
                reading = key.second,
                matchedText = top.candidate.originalText,
                inflections = top.candidate.deinflected.transforms,
                senses = group.map { it.record }.sortedWith(
                    compareBy<TermRecord>({ priority[it.dictionaryId] ?: Int.MAX_VALUE }, { -it.row.score }),
                ),
                frequencyRank = ranks[key.first to key.second] ?: ranks[key.first to ""],
            )
        }
        if (results.isEmpty() && JapaneseText.isKanji(first.codePointAt(0))) return LookupResult(emptyList(), kanji = first)
        return LookupResult(mergeSpellings(results.sortedWith(resultOrder(priority)), sequenced))
    }

    /**
     * Katakana is mostly foreign words, and looking them up as hiragana or without ー and ッ
     * (for クルマ and スゴーイ) also finds Japanese words that only sound alike. Leaves out
     * those (サーバー → 鯖, カード → 角) when the word itself is known, and matches that
     * stop inside a katakana word by chance (ゼ|レンスキー → 是).
     */
    private fun keep(source: String, hits: List<Hit>, everything: Boolean): List<Hit> {
        if (everything || !JapaneseText.inKatakanaWord(source[0])) return hits
        val run = source.indexOfFirst { !JapaneseText.inKatakanaWord(it) }.let { if (it < 0) source.length else it }
        val known = hits.filter { it.katakana }.maxOfOrNull { it.candidate.originalText.length } ?: 0
        val names = nameDictionaries()
        fun endsLong(s: String) = s.last() in "ーｰ"
        fun otherEnding(h: Hit) = h.katakana && endsLong(h.candidate.deinflected.text) != endsLong(h.candidate.originalText)
        val asWritten = hits.filter { it.katakana && !otherEnding(it) }.maxOfOrNull { it.candidate.originalText.length } ?: 0
        return hits.filter { h ->
            val raw = h.candidate.originalText
            val inside = raw.length < source.length && JapaneseText.inKatakanaWord(raw.last()) && JapaneseText.inKatakanaWord(source[raw.length])
            val shortened = !h.candidate.close && raw.any { it in SHORTENED } &&
                h.candidate.deinflected.text.count { it in LONG } < raw.count { it in LONG }
            when {
                !inside -> !(shortened && known >= raw.length) && !(otherEnding(h) && asWritten >= raw.length)
                raw.length == 1 || '・' in raw || h.record.dictionaryId in names -> false
                h.katakana -> true
                else -> known < 2 && !shortened && h.candidate.deinflected.transforms.isEmpty() && run - raw.length > 1
            }
        }
    }

    /**
     * Dictionaries list each spelling of a word as its own row (ありがとう, 有難う,
     * 有り難う), all with the same entry number. Show them as one result: the
     * best-placed spelling, with the others in [TermResult.otherForms]. Entry numbers
     * count only in dictionaries that say they are meaningful ([sequenced]); two
     * spellings that share an entry in any one dictionary are merged.
     */
    private fun mergeSpellings(sorted: List<TermResult>, sequenced: Set<Long>): List<TermResult> {
        val out = mutableListOf<TermResult>()
        val byEntry = mutableMapOf<Pair<Long, Long>, Int>()
        fun numbered(s: TermRecord) = s.dictionaryId in sequenced && s.row.sequence > 0
        for (r in sorted) {
            val entry = r.senses.filter(::numbered).map { it.dictionaryId to it.row.sequence }.toSet()
            val at = entry.firstNotNullOfOrNull { byEntry[it] }
            if (at == null) {
                entry.forEach { byEntry[it] = out.size }
                out += r
            } else {
                var first = out[at]
                val form = r.expression to r.reading
                if (form != (first.expression to first.reading) && form !in first.otherForms) {
                    first = first.copy(otherForms = first.otherForms + form)
                }
                // Senses from dictionaries without entry numbers belong to this spelling only: keep them.
                val extra = r.senses.filter { !numbered(it) && it !in first.senses }
                if (extra.isNotEmpty()) first = first.copy(senses = first.senses + extra)
                entry.forEach { byEntry.putIfAbsent(it, at) }
                out[at] = first
            }
        }
        return out
    }

    private fun nameDictionaries() = store.dictionaries().filter { it.isNames }.mapTo(HashSet()) { it.id }

    private val hitOrder = compareBy<Hit>(
        { -it.candidate.originalText.length },
        { if (it.candidate.variantChanged) 1 else 0 },
        { it.candidate.deinflected.transforms.size },
    )

    private fun resultOrder(priority: Map<Long, Int>) = compareBy<TermResult>(
        { -it.matchedText.length },
        { it.inflections.size },
        // Exact spelling match first (e.g. kana text prefers the kana headword).
        { if (it.expression == it.matchedText || it.reading == it.matchedText) 0 else 1 },
        { it.frequencyRank ?: Int.MAX_VALUE },
        { it.senses.minOf { s -> priority[s.dictionaryId] ?: Int.MAX_VALUE } },
        { -it.senses.maxOf { s -> s.row.score } },
    )

    /** Best (lowest) frequency rank per word, from installed frequency dictionaries; words without one are left out. */
    fun frequencyRanks(words: Collection<String>): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        for ((key, rank) in FrequencyData.ranks(store, words)) out[key.first] = minOf(out[key.first] ?: Int.MAX_VALUE, rank)
        return out
    }

    private companion object {
        const val STOP_CHARS = "。、！？「」『』（）()［］[]【】・…‥,.!?\"'：:；;〜～"
        const val SHORTENED = "ーッｰｯ"
        const val LONG = "ーッっｰｯ"
        /** No word starts with these. */
        const val NOT_FIRST = "ーッンァィゥェォャュョヮ"
        const val LONGEST_KATAKANA = 20
        /** キシ|キシ|キシッ: two to four letters, at least twice. */
        val REPEATED = Regex("(.{2,4}?)\\1+[ッー]*")
        /** The last sound comes again: ドンブラコ|ッコ. */
        val ECHO = Regex("(.)ッ\\1[ッー]*$")
    }
}

/** [Lookup.lookupAt]: how many words, and characters, before a tap a match may start. */
private const val WORDS_BACK = 2
private const val MAX_BACK = 8
