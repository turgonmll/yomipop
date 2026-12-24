package japreader.core.furigana

import com.atilika.kuromoji.ipadic.Tokenizer
import japreader.core.text.JapaneseText

/** A run of text with an optional reading (hiragana) to show above it. */
data class Ruby(val text: String, val reading: String?) {
    /** How it is read, in hiragana; null for kanji without a reading. */
    val kana: String? get() = reading?.let(JapaneseText::katakanaToHiragana)
        ?: if (JapaneseText.containsKanji(text)) null else JapaneseText.katakanaToHiragana(text)
}

/**
 * One word as the tokenizer split it: where it starts in the paragraph, its ruby
 * pieces, and its dictionary form (食べ → 食べる), used to look up how common it is.
 * [pos]: the tokenizer's word class, from general to specific ("名詞,固有名詞,人名,姓").
 */
data class Word(val start: Int, val text: String, val pieces: List<Ruby>, val base: String = text, val pos: String = "") {
    /** The whole word in hiragana; null when part of it has no known reading. */
    val kana: String? get() = pieces.map { it.kana ?: return null }.joinToString("")
}

/**
 * Splits Japanese text into words and puts readings over the kanji parts only
 * (食べ物 → 食[た]べ物[もの]), using Kuromoji with the IPADIC dictionary.
 * Creating one loads the dictionary (about a second on a phone): make one and keep it.
 */
class Furigana {
    private val tokenizer = Tokenizer()

    fun words(text: String): List<Word> {
        // IPADIC only knows full-width digits as numbers: with "12月" it reads 月 as つき.
        // Same length, so positions still match the original text.
        val input = toFullWidthDigits(text)
        val out = ArrayList<Word>()
        var pos = 0
        for (token in tokenizer.tokenize(input)) {
            // Kuromoji skips nothing, but stay safe if its positions ever drift.
            val start = input.indexOf(token.surface, pos).takeIf { it >= 0 } ?: pos
            val surface = text.substring(start, (start + token.surface.length).coerceAtMost(text.length))
            val reading = token.reading.takeIf { it != "*" && it.isNotEmpty() }
            val base = token.baseForm?.takeIf { it != "*" && it.isNotEmpty() } ?: surface
            out += Word(start, surface, align(surface, reading?.let(JapaneseText::katakanaToHiragana)), base, pos(token))
            pos = start + surface.length
        }
        return out
    }

    companion object {
        private fun pos(t: com.atilika.kuromoji.ipadic.Token) =
            listOf(t.partOfSpeechLevel1, t.partOfSpeechLevel2, t.partOfSpeechLevel3, t.partOfSpeechLevel4)
                .filter { it != null && it != "*" }.joinToString(",")

        private fun toFullWidthDigits(text: String) =
            String(CharArray(text.length) { val c = text[it]; if (c in '0'..'9') c + ('０' - '0') else c })

        private fun kanjiLike(cp: Int) = JapaneseText.isKanji(cp) || cp == 'ヶ'.code || cp == 'ヵ'.code
        private fun kanjiLike(s: String) = kanjiLike(s.codePointAt(0))

        /**
         * Splits [surface] into kanji and non-kanji runs and matches the kana runs
         * against [reading] so only kanji get a reading. Falls back to one reading
         * over the whole word when the kana don't line up.
         */
        fun align(surface: String, reading: String?): List<Ruby> {
            if (reading == null || surface.codePoints().noneMatch(::kanjiLike)) return listOf(Ruby(surface, null))
            // Runs of kanji and of other characters, by code point (𠮟 is two chars).
            val runs = ArrayList<String>()
            var runKanji = false
            surface.codePoints().forEach { cp ->
                val c = String(Character.toChars(cp))
                if (runs.isNotEmpty() && runKanji == kanjiLike(cp)) runs[runs.size - 1] = runs.last() + c
                else { runs += c; runKanji = kanjiLike(cp) }
            }
            val pattern = runs.joinToString("", "^", "$") {
                if (kanjiLike(it)) "(.+?)" else Regex.escape(JapaneseText.katakanaToHiragana(it))
            }
            val match = Regex(pattern).find(reading) ?: return listOf(Ruby(surface, reading))
            var group = 1
            return runs.map { run ->
                if (kanjiLike(run)) Ruby(run, match.groupValues[group++]) else Ruby(run, null)
            }
        }
    }
}
