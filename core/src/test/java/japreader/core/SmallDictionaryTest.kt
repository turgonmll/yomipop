package japreader.core

import japreader.core.dict.Glossary
import japreader.core.dict.InMemoryTermStore
import japreader.core.dict.YomitanImporter
import japreader.core.furigana.Furigana
import japreader.core.furigana.Ruby
import japreader.core.lookup.Lookup
import japreader.core.text.TextFile
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Importer, store and lookup on a tiny dictionary written by the test itself, so
 * these run on a fresh clone without the downloads in testdata/.
 */
class SmallDictionaryTest {
    /** A Yomitan zip with [files] (name → JSON) inside [folder] ("" for the zip root). */
    private fun zip(folder: String, files: Map<String, String>): File {
        val file = File.createTempFile("dict", ".zip").apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { out ->
            for ((name, json) in files) {
                out.putNextEntry(ZipEntry(if (folder.isEmpty()) name else "$folder/$name"))
                out.write(json.toByteArray())
                out.closeEntry()
            }
        }
        return file
    }

    private fun index(title: String, sequenced: Boolean) =
        """{"title":"$title","revision":"1","format":3,"sequenced":$sequenced}"""

    // [expression, reading, definitionTags, rules, score, glossary, sequence, termTags]
    private val numbered = zip(
        "wrapped",
        mapOf(
            "index.json" to index("Numbered", true),
            "term_bank_1.json" to """[
                ["食べる","たべる","","v1",0,["to eat"],1,""],
                ["喰べる","たべる","","v1",0,["to eat"],1,""],
                ["𠮟る","しかる","","v5",0,["to scold"],2,""],
                ["〇","まる","","",0,["circle"],3,""],
                ["大統領","だいとうりょう","","",0,["president"],4,""],
                ["統領","とうりょう","","",0,["leader"],5,""],
                ["米","べい","","",0,["America"],6,""]
            ]""",
        ),
    )

    // Not sequenced: its numbers mean nothing, so 犬 and 猫 must stay apart.
    private val unnumbered = zip(
        "",
        mapOf(
            "index.json" to index("Unnumbered", false),
            "term_bank_1.json" to """[
                ["犬","いぬ","","",0,["dog"],1,""],
                ["猫","ねこ","","",0,["cat"],1,""]
            ]""",
        ),
    )

    private val lookup by lazy {
        TestData.requireTransforms()
        val store = InMemoryTermStore()
        YomitanImporter(store).import(numbered)
        YomitanImporter(store).import(unnumbered)
        Lookup(store, TestData.deinflector)
    }

    @Test fun spellingsWithOneEntryNumberMerge() {
        // Kana finds both spellings (by reading): they show as one result.
        val results = lookup.lookup("たべた").results
        assertEquals(1, results.size)
        assertEquals("食べる", results[0].expression)
        assertEquals(listOf("喰べる" to "たべる"), results[0].otherForms)
    }

    @Test fun numbersFromUnsequencedDictionariesAreIgnored() {
        assertEquals("犬", lookup.lookup("犬").results.single().expression)
        assertEquals("猫", lookup.lookup("猫").results.single().expression)
    }

    @Test fun kanjiOutsideTheBasicPlane() {
        assertEquals("𠮟る", lookup.lookup("𠮟られた").results.first().expression)
        assertEquals("〇", lookup.lookup("〇").results.first().expression)
        val pieces = Furigana.align("𠮟る", "しかる")
        assertEquals(listOf(Ruby("𠮟", "しか"), Ruby("る", null)), pieces)
    }

    @Test fun tapInTheMiddleOfAWordFindsTheWholeWord() {
        val text = "米大統領が来た"
        // As the tokenizer might split it: 米 | 大統 | 領 | が | 来 | た
        val starts = listOf(0, 1, 3, 4, 5, 6)
        val (start, result) = lookup.lookupAt(text, 2, starts) // tap on 統
        assertEquals(1, start)
        assertEquals("大統領", result.results.first().expression)
        // Tapped right at a word start, with nothing longer before it: from there.
        assertEquals(1, lookup.lookupAt(text, 1, starts).first)
        // Tap on 米: 米 itself.
        assertEquals("米", lookup.lookupAt(text, 0, starts).second.results.first().expression)
    }

    @Test fun tappingAgainNarrowsTheWord() {
        val text = "米大統領が来た"
        val starts = listOf(0, 1, 4, 5, 6) // 米 | 大統領 | が | 来 | た
        fun tap(i: Int, shown: IntRange?) = lookup.lookupTap(text, i, starts, shown)
            .let { (s, r) -> s until s + r.matchedLength }
        // 統: whole word, then from 統, then 統 alone (no word entry: the kanji itself), then the word.
        val word = tap(2, null)
        assertEquals(1..3, word)
        val fromTap = tap(2, word)
        assertEquals(2..3, fromTap) // 統領
        val alone = tap(2, fromTap)
        assertEquals(2..2, alone)
        assertEquals("統", lookup.lookupTap(text, 2, starts, fromTap).second.kanji)
        assertEquals(1..3, tap(2, alone))
        // 大: the word, then shorter from the right; no 大統 entry here, so 大 alone.
        assertEquals(1..1, tap(1, word))
        // Tapping 領 inside the word: no entry for 領, so the kanji.
        assertEquals(3..3, tap(3, word))
        // Outside the shown word: a fresh lookup.
        assertEquals(0..0, tap(0, word))
    }

    @Test fun listInsideDivGivesOnePiecePerItem() {
        val json = """[{"type":"structured-content","content":{"tag":"div","content":{"tag":"ul","content":[
            {"tag":"li","content":"to eat"},{"tag":"li","content":"to live on"}]}}}]"""
        assertEquals(listOf("to eat", "to live on"), Glossary.pieces(json).map { it.text })
    }

    @Test fun bookTitlesInDoubleAnglesAreNotAozoraMarkup() {
        val text = "《三国志》を読んだ。"
        assertEquals(text, TextFile.cleanAozora(text).text)
        assertEquals("漢字を読む", TextFile.cleanAozora("漢字《かんじ》を読む").text)
    }
}
