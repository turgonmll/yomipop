package japreader.core

import japreader.core.dict.Glossary
import org.junit.Assert.assertEquals
import org.junit.Test

class GlossaryTest {
    // Sense 1 of 行く in JMdict for Yomitan, shortened.
    private val iku = """[{"content": [{"content": [{"content": "to go", "tag": "li"}, {"content": "to move (towards)", "tag": "li"}], "data": {"content": "glossary"}, "tag": "ul"}, {"content": {"content": ["see: ", {"content": "来る", "tag": "a"}, {"content": " 1. to come", "data": {"content": "refGlosses"}, "tag": "span"}], "tag": "li"}, "data": {"content": "references"}, "tag": "ul"}], "type": "structured-content"}]"""

    @Test fun structuredContent() {
        assertEquals(
            listOf(
                Glossary.Piece("glossary", "to go"),
                Glossary.Piece("glossary", "to move (towards)"),
                Glossary.Piece("references", "see: 来る 1. to come"),
            ),
            Glossary.pieces(iku),
        )
        assertEquals("to go; to move (towards)", Glossary.glossText(iku))
    }

    @Test fun plainStringsAndRubyAndFormsTable() {
        assertEquals("a; b", Glossary.glossText("""["a", {"type": "text", "text": "b"}]"""))
        val ruby = """[{"type": "structured-content", "content": {"tag": "li", "content": [{"tag": "ruby", "content": ["漢", {"tag": "rt", "content": "かん"}]}, "字"]}}]"""
        assertEquals("漢字", Glossary.glossText(ruby))
        val forms = """[{"type": "structured-content", "content": {"tag": "table", "data": {"content": "formsTable"}, "content": [{"tag": "tr", "content": [{"tag": "th", "content": "行く"}]}]}}]"""
        assertEquals(emptyList<Glossary.Piece>(), Glossary.pieces(forms))
    }
}

class GlossarySensesTest {
    // ヽ in Jitendex, shortened: one sense group with a word-class tag, one sense with a cross-reference.
    private val jitendex = """[{"type": "structured-content", "content": [{"tag": "div", "data": {"content": "sense-group"}, "content": [{"tag": "span", "data": {"content": "part-of-speech-info"}, "content": "unclass"}, {"tag": "div", "data": {"content": "sense"}, "content": [{"tag": "ul", "data": {"content": "glossary"}, "content": {"tag": "li", "content": "repetition mark in katakana"}}, {"tag": "div", "data": {"content": "example-sentence"}, "content": [{"tag": "div", "data": {"content": "example-sentence-a"}, "content": [{"tag": "ruby", "content": ["例", {"tag": "rt", "content": "れい"}]}, "です。"]}, {"tag": "div", "data": {"content": "example-sentence-b"}, "content": "An example."}]}, {"tag": "div", "data": {"content": "extra-info"}, "content": {"tag": "div", "data": {"content": "xref"}, "content": [{"tag": "div", "data": {"content": "xref-content"}, "content": [{"tag": "span", "data": {"content": "reference-label"}, "content": "See also"}, {"tag": "a", "content": [{"tag": "ruby", "content": ["一", {"tag": "rt", "content": "いち"}]}, "の字点"]}]}, {"tag": "div", "data": {"content": "xref-glossary"}, "content": "kana iteration mark"}]}}]}]}, {"tag": "div", "data": {"content": "attribution"}, "content": "JMdict"}]}]"""

    @Test fun jitendexSenses() {
        assertEquals(
            listOf(
                Glossary.Sense(
                    tags = listOf("unclass"),
                    glosses = listOf("repetition mark in katakana"),
                    examples = listOf(Glossary.Example("例です。", "An example.")),
                    notes = listOf("See also 一の字点: kana iteration mark"),
                ),
            ),
            Glossary.senses(jitendex),
        )
    }

    @Test fun jmdictStyleIsOneSense() {
        val s = Glossary.senses("""["to go", "to move"]""")
        assertEquals(listOf(Glossary.Sense(emptyList(), listOf("to go", "to move"))), s)
    }
}
