// Text variants tried before deinflection, after Yomitan's
// ext/js/language/ja/japanese-text-preprocessors.js (GPL-3.0).
package japreader.core.text

import java.text.Normalizer

object JapaneseText {
    private const val HIRAGANA_START = 0x3041
    private const val HIRAGANA_END = 0x3096
    private const val KATAKANA_START = 0x30A1
    private const val KATAKANA_END = 0x30F6
    private const val KATAKANA_OFFSET = 0x60 // ア (30A2) - あ (3042)

    fun isHiragana(c: Char) = c.code in HIRAGANA_START..HIRAGANA_END
    fun isKatakana(c: Char) = c.code in KATAKANA_START..KATAKANA_END
    fun isKana(c: Char) = isHiragana(c) || isKatakana(c) || c == 'ー'

    /** A letter of a katakana word: katakana, ー, or their half-width forms. */
    fun inKatakanaWord(c: Char) = isKatakana(c) || c == 'ー' || c in '\uFF66'..'\uFF9F'

    /** Whether the character at [at] is a ・ inside a foreign word or name: キャッチ・ボール. */
    fun joinsKatakana(text: String, at: Int) = text[at] == '・' && at > 0 && at < text.length - 1 &&
        inKatakanaWord(text[at - 1]) && inKatakanaWord(text[at + 1])

    /** The unbroken katakana around [at], or null when there is none. */
    fun katakanaRun(text: String, at: Int): IntRange? {
        if (at !in text.indices || !inKatakanaWord(text[at])) return null
        var first = at
        var last = at
        while (first > 0 && inKatakanaWord(text[first - 1])) first--
        while (last < text.length - 1 && inKatakanaWord(text[last + 1])) last++
        return first..last
    }

    /**
     * Ways to write the foreign word [text], itself first: without ・, with バ for ヴァ,
     * ウィ or ウイ, イヤ or イア, and, with [ending], with or without ー at the end (コンピュータ).
     * Only [text] when it is not all katakana.
     */
    fun katakanaSpellings(text: String, ending: Boolean = true): List<String> {
        if (text.isEmpty() || !text.all { inKatakanaWord(it) || it == '・' } || text.last() == '・') return listOf(text)
        val plain = Normalizer.normalize(text, Normalizer.Form.NFKC)
        var set = linkedSetOf(text, plain, plain.replace("・", ""))
        if (plain.length < 3) return set.toList()
        fun also(change: (String) -> String) { set = set.flatMapTo(linkedSetOf()) { listOf(it, change(it)) } }
        also { V_SOUNDS.fold(it) { s, (v, b) -> s.replace(v, b) } }
        also { s -> W_SOUNDS.fold(s) { t, (small, big) -> t.replace(small, big) } }
        also { s -> W_SOUNDS.fold(s) { t, (small, big) -> t.replace(big, small) } }
        also { it.replace("イア", "イヤ") }
        also { it.replace("イヤ", "イア") }
        if (ending) also { if (it.endsWith('ー')) it.dropLast(1) else it + 'ー' }
        return set.toList()
    }

    private val V_SOUNDS = listOf("ヴァ" to "バ", "ヴィ" to "ビ", "ヴェ" to "ベ", "ヴォ" to "ボ", "ヴュ" to "ビュ", "ヴ" to "ブ")
    private val W_SOUNDS = listOf("ウィ" to "ウイ", "ウェ" to "ウエ", "ウォ" to "ウオ")

    /** Kanji in the Basic Multilingual Plane; for text, prefer [containsKanji] or the code point version. */
    fun isKanji(c: Char) = isKanji(c.code)

    /**
     * A kanji code point: the main and extension A blocks, compatibility ideographs,
     * the supplementary blocks (𠮟, 𩸽, ...) and the marks 々 〆 〇.
     */
    fun isKanji(codePoint: Int) = codePoint in 0x4E00..0x9FFF || codePoint in 0x3400..0x4DBF ||
        codePoint in 0xF900..0xFAFF || codePoint in 0x20000..0x323AF ||
        codePoint == '々'.code || codePoint == '〆'.code || codePoint == '〇'.code

    fun containsKanji(text: String) = text.codePoints().anyMatch(::isKanji)

    /** True for text worth looking up: contains kana or kanji. */
    fun hasJapanese(text: String) = text.codePoints().anyMatch { isKanji(it) || (it <= 0xFFFF && isKana(it.toChar())) }

    fun katakanaToHiragana(text: String): String = buildString(text.length) {
        for (c in text) append(if (isKatakana(c)) (c.code - KATAKANA_OFFSET).toChar() else c)
    }

    fun hiraganaToKatakana(text: String): String = buildString(text.length) {
        for (c in text) append(if (isHiragana(c)) (c.code + KATAKANA_OFFSET).toChar() else c)
    }

    /**
     * Collapse emphatic repeats: すっっごーーい → すっごーい (collapsed) or すごい (removed).
     * Same idea as Yomitan's collapseEmphaticSequences.
     */
    fun collapseEmphatic(text: String, removeAll: Boolean): String {
        val emphatic = setOf('っ', 'ッ', 'ー')
        // Leading and trailing emphatic characters are kept, as in Yomitan.
        val start = text.indexOfFirst { it !in emphatic }.let { if (it < 0) return text else it }
        val end = text.indexOfLast { it !in emphatic } + 1
        val middle = buildString {
            var prev: Char? = null
            for (c in text.substring(start, end)) {
                if (c in emphatic) {
                    if (removeAll) { prev = c; continue }
                    if (c == prev) continue
                }
                append(c)
                prev = c
            }
        }
        return text.substring(0, start) + middle + text.substring(end)
    }

    /**
     * The spellings to try for [text], original first. Combines: Unicode NFKC
     * (half-width katakana → full-width, full-width letters → ASCII, combining
     * dakuten), katakana ↔ hiragana, and emphatic collapsing.
     */
    fun variants(text: String): List<String> {
        var set = linkedSetOf(text, Normalizer.normalize(text, Normalizer.Form.NFKC))
        set = set.flatMapTo(linkedSetOf()) { listOf(it, katakanaToHiragana(it), hiraganaToKatakana(it)) }
        set = set.flatMapTo(linkedSetOf()) { listOf(it, collapseEmphatic(it, false), collapseEmphatic(it, true)) }
        return set.toList()
    }
}
