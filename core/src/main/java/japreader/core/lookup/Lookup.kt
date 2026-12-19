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
data class LookupResult(val results: List<TermResult>, val kanji: String? = null) {
    /** Length of the longest match (or of [kanji]): how much text the popup should highlight. */
    val matchedLength: Int get() = results.maxOfOrNull { it.matchedText.length } ?: kanji?.length ?: 0
}

class Lookup(private val store: TermStore, private val deinflector: Deinflector) {

    private class Candidate(
        val originalText: String,
        val variantChanged: Boolean,
        val deinflected: Deinflector.Candidate,
    )

    private class Hit(val record: TermRecord, val candidate: Candidate)

    /**
     * Look up the word that a tap on [text] at [index] lands in, rather than only what
     * starts there (a tap on 統 in 大統領 should find 大統領, not 統領). [wordStarts] are
     * where the tokenizer's words begin. Tries the start of the tapped word and of up to
     * [WORDS_BACK] words before it, earliest first, and takes the first match that
     * reaches the tapped character; failing that, looks up from [index] itself.
     * Returns where the match starts and the result.
     */
    fun lookupAt(text: String, index: Int, wordStarts: List<Int>): Pair<Int, LookupResult> {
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
     * A tap at [index] while [current] (start until end) is shown. The first tap finds
     * the whole word ([lookupAt]); tapping again inside the shown word narrows it, so
     * every part can be reached: from the tapped character when it is inside the word
     * (大統領 → 統領), else shorter from the right (大統領 → 大統 → 大), and after a
     * single character, back to the whole word. Returns the match's start and result.
     */
    fun lookupTap(text: String, index: Int, wordStarts: List<Int>, current: IntRange?): Pair<Int, LookupResult> {
        if (current == null || index !in current) return lookupAt(text, index, wordStarts)
        if (index > current.first) return index to lookup(text.substring(index))
        var length = current.last - current.first // one shorter than shown
        while (length > 0) {
            val r = lookup(text.substring(index), maxLength = length)
            if (r.matchedLength > 0) return index to r
            length--
        }
        return lookupAt(text, index, wordStarts)
    }

    /**
     * Look up the word at the start of [text]. Only the first [maxLength]
     * characters are considered, as in Yomitan's scan length.
     */
    fun lookup(text: String, maxLength: Int = 20): LookupResult {
        val source = text.trimStart().take(maxLength).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.let { s ->
            // Stop at the first character that cannot be part of a word.
            val end = s.indexOfFirst { it.isWhitespace() || it in STOP_CHARS }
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
            for (variant in JapaneseText.variants(raw)) {
                for (d in deinflector.deinflect(variant)) {
                    candidates += Candidate(raw, variant != raw, d)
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
        val best = hits.groupBy { it.record.id }.values.map { group -> group.minWith(hitOrder) }

        // 4. Group senses into headwords, then sort headwords.
        val dictionaries = store.dictionaries()
        val priority = dictionaries.associate { it.id to it.priority }
        val sequenced = dictionaries.filter { it.sequenced }.map { it.id }.toSet()
        val ranks = rankTable(best.map { it.record.row.expression }.distinct())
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
        for ((key, rank) in rankTable(words)) out[key.first] = minOf(out[key.first] ?: Int.MAX_VALUE, rank)
        return out
    }

    /**
     * Frequency ranks from "freq" metadata, keyed by (expression, reading); reading ""
     * when the dictionary gives none. Lower is more common.
     */
    private fun rankTable(expressions: Collection<String>): Map<Pair<String, String>, Int> {
        val out = mutableMapOf<Pair<String, String>, Int>()
        for (meta in store.findTermMeta(expressions)) {
            if (meta.row.mode != "freq") continue
            val (reading, value) = FrequencyData.parse(meta.row.dataJson) ?: continue
            val key = meta.row.expression to (reading ?: "")
            out[key] = minOf(out[key] ?: Int.MAX_VALUE, value)
        }
        return out
    }

    private companion object {
        const val STOP_CHARS = "。、！？「」『』（）()［］[]【】・…‥,.!?\"'：:；;〜～"
    }
}

/** [Lookup.lookupAt]: how many words, and characters, before a tap a match may start. */
private const val WORDS_BACK = 2
private const val MAX_BACK = 8
