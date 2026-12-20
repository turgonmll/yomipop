package japreader.reader

import japreader.core.furigana.Word

/**
 * JLPT levels of words (assets/jlpt.tsv: N5–N1 vocabulary from open-anki-jlpt-decks,
 * MIT, based on Jonathan Waller's JLPT lists, CC BY), and a text's level from them.
 */
class Jlpt(tsv: String) {
    private val levels = HashMap<String, Int>()

    init {
        for (line in tsv.lineSequence()) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val f = line.split('\t')
            if (f.size < 3) continue
            val level = f[2].toIntOrNull() ?: continue
            val key = f[0]
            if (key.isEmpty() || '～' in key) continue
            // A word on two lists keeps its easier level (5 = N5).
            levels[key] = maxOf(levels[key] ?: 0, level)
        }
    }

    /** 5 (N5, easiest) … 1 (N1), or null when the word is not on the lists. */
    fun level(word: Word): Int? = listOfNotNull(levels[word.base], levels[word.text]).maxOrNull()

    /**
     * A text's level: the easiest N where at least [COVER] of its listed kanji words
     * are at that level or easier. Words off the lists (names, rare and old words) don't count.
     */
    fun estimate(words: List<Word>): Estimate? {
        val listed = words.filter { w -> w.pieces.any { it.reading != null } }.mapNotNull { level(it) }
        if (listed.size < 20) return null
        val level = (5 downTo 1).firstOrNull { n -> listed.count { it >= n } >= COVER * listed.size } ?: 1
        return Estimate(level, listed.size, Math.round(listed.count { it >= 4 } * 100f / listed.size))
    }

    /**
     * [level]: N5…N1 (see [estimate]); [easy]: percent of the [count] listed kanji words
     * at N5 or N4. The level alone says little (most stories come out N3 or N2, because a
     * few N2/N1 words are in nearly every one); [easy] tells stories apart.
     */
    data class Estimate(val level: Int, val count: Int, val easy: Int) {
        override fun toString() = "N$level · $easy% N5–N4 words"
    }

    companion object {
        const val COVER = 0.9f
    }
}
