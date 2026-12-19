package japreader.core.text

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Reading .txt files: guessing the encoding, and cleaning Aozora Bunko (青空文庫) markup. */
object TextFile {
    /** UTF-8 or UTF-16 (with a byte-order mark), UTF-8, else Shift_JIS (Windows-31J, as Aozora Bunko uses). */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ||
                bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())) {
            return String(bytes, Charsets.UTF_16)
        }
        strict(bytes, Charsets.UTF_8)?.let { return it }
        // EUC-JP bytes are mostly also valid Shift_JIS, so decide by its byte ranges first:
        // EUC-JP uses only A1–FE (and 8E/8F lead bytes) above 7F; Shift_JIS lead bytes include 81–9F.
        var highBytes = 0
        var eucOnly = true
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 0x80) continue
            highBytes++
            if (v !in 0xA1..0xFE && v != 0x8E && v != 0x8F) { eucOnly = false; break }
        }
        val looksEuc = highBytes > 0 && eucOnly
        val order = if (looksEuc) listOf("EUC-JP", "windows-31j", "Shift_JIS") else listOf("windows-31j", "Shift_JIS", "EUC-JP")
        for (name in order) {
            val cs = runCatching { Charset.forName(name) }.getOrNull() ?: continue
            strict(bytes, cs)?.let { return it }
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun strict(bytes: ByteArray, cs: Charset): String? = try {
        cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /** A cleaned text with the title (first line, for Aozora files) split off when there is one. */
    data class Cleaned(val title: String, val text: String)

    /** A reading in Aozora notation: kana between 《》 (book titles in 《》 are left alone). */
    private val RUBY = Regex("《[ぁ-ゖァ-ヺー・]+》")
    private val NOTE = Regex("［＃[^］]*］")

    /**
     * Removes Aozora Bunko markup: readings 《かんじ》, the ｜ that marks where they
     * start, editor's notes ［＃…］, the notation guide between dashed lines at the
     * top and the bibliography from 底本： on. Other text passes through unchanged.
     */
    fun cleanAozora(text: String): Cleaned {
        val isAozora = RUBY.containsMatchIn(text) || "［＃" in text || "底本：" in text
        if (!isAozora) return Cleaned("", text)
        var lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        // Notation guide: a block between two lines of dashes near the top.
        val dashes = lines.withIndex().filter { (i, l) -> i < 60 && l.trim().length >= 20 && l.trim().all { it == '-' } }.map { it.index }
        if (dashes.size >= 2) lines = lines.subList(0, dashes[0]) + lines.subList(dashes[1] + 1, lines.size)
        val footer = lines.indexOfFirst { it.startsWith("底本：") }
        if (footer > 0) lines = lines.subList(0, footer)
        val cleaned = lines.joinToString("\n") { line ->
            line.replace(RUBY, "")
                .replace(NOTE, "")
                .replace("｜", "")
        }.trim()
        val title = cleaned.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return Cleaned(title, cleaned)
    }
}
