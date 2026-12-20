package japreader.core.text

/** A reading the author gave for [start] until [end] (exclusive) of a paragraph: 洗濯《せんたく》. */
data class RubySpan(val start: Int, val end: Int, val reading: String)

/** One paragraph of a book: plain text, the author's readings in it, and whether it is a heading. */
data class BookParagraph(val text: String, val ruby: List<RubySpan> = emptyList(), val heading: Boolean = false)

/**
 * Reads Aozora Bunko (青空文庫) notation into paragraphs, keeping what
 * [TextFile.cleanAozora] throws away: the readings (漢字《かんじ》, ｜一羽《わ》) and
 * which lines are headings (［＃「一」は中見出し］). Same cleaning otherwise: notation
 * guide and the bibliography from 底本： on removed, empty lines dropped.
 */
object Aozora {
    private val RUBY = Regex("《([ぁ-ゖァ-ヺー・]+)》")

    /** Null when [text] has no Aozora notation. */
    fun paragraphs(text: String): List<BookParagraph>? {
        val isAozora = RUBY.containsMatchIn(text) || "［＃" in text || "底本：" in text
        if (!isAozora) return null
        var lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val dashes = lines.withIndex().filter { (i, l) -> i < 60 && l.trim().length >= 20 && l.trim().all { it == '-' } }.map { it.index }
        if (dashes.size >= 2) lines = lines.subList(0, dashes[0]) + lines.subList(dashes[1] + 1, lines.size)
        val footer = lines.indexOfFirst { it.startsWith("底本：") }
        if (footer > 0) lines = lines.subList(0, footer)
        return lines.mapNotNull(::line).filter { it.text.isNotEmpty() }
    }

    /** One line: markup removed, readings kept as spans, trimmed (spans moved to match). */
    fun line(raw: String): BookParagraph? {
        val out = StringBuilder()
        val spans = ArrayList<RubySpan>()
        var rubyStart = -1
        var heading = false
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '［' && raw.startsWith("［＃", i)) {
                val close = raw.indexOf('］', i)
                if (close > 0) {
                    if ("見出し" in raw.substring(i, close)) heading = true
                    i = close + 1
                    continue
                }
            }
            if (c == '｜') { rubyStart = out.length; i++; continue }
            if (c == '《') {
                val m = RUBY.matchAt(raw, i)
                if (m != null) {
                    val start = if (rubyStart >= 0) rubyStart else kanjiRunStart(out)
                    if (start < out.length) spans += RubySpan(start, out.length, JapaneseText.katakanaToHiragana(m.groupValues[1]))
                    rubyStart = -1
                    i += m.value.length
                    continue
                }
            }
            out.append(c)
            i++
        }
        val full = out.toString()
        val lead = full.length - full.trimStart().length
        val text = full.trim()
        val moved = spans.map { RubySpan(it.start - lead, it.end - lead, it.reading) }
            .filter { it.start >= 0 && it.end <= text.length && it.start < it.end }
        return BookParagraph(text, moved, heading)
    }

    /** Where the run of kanji just before the end of [s] starts (Aozora's readings cover that run). */
    private fun kanjiRunStart(s: CharSequence): Int {
        var i = s.length
        while (i > 0) {
            val cp = Character.codePointBefore(s, i)
            if (!(JapaneseText.isKanji(cp) || cp == '々'.code || cp == '〆'.code || cp == 'ヶ'.code || cp == 'ヵ'.code || cp == '〇'.code)) break
            i -= Character.charCount(cp)
        }
        return i
    }
}
