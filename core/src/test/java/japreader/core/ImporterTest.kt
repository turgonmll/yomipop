package japreader.core

import japreader.core.dict.Glossary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImporterTest {
    @Test fun importsJmdict() {
        TestData.requireJmdict()
        val store = TestData.jmdict
        val info = store.dictionaries().single()
        assertTrue(info.title, info.title.startsWith("JMdict"))
        assertTrue(info.termCount > 150_000)

        val taberu = store.findTerms(listOf("食べる")).map { it.second.row }.filter { it.reading == "たべる" }
        assertEquals(listOf("v1"), taberu.first().rules)
        assertTrue(taberu.any { Glossary.glossText(it.glossaryJson) == "to eat" })

        // Reading lookups work too.
        assertTrue(store.findTerms(listOf("たべる")).any { it.second.row.expression == "食べる" })
        assertTrue(store.findTags(info.id, listOf("uk")).isNotEmpty())
    }
}
