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
