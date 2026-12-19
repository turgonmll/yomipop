package japreader.core

import japreader.core.dict.Glossary
import japreader.core.dict.InMemoryTermStore
import japreader.core.dict.YomitanImporter
import japreader.core.lookup.Lookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Jitendex and the JPDB frequency list, the two optional downloads (testdata/, see tools/fetch-test-data.sh). */
class ExtraDictionariesTest {
    private val jitendex = File(TestData.root, "testdata/jitendex-yomitan.zip")
    private val jpdb = File(TestData.root, "testdata/JPDB_freq.zip")

    @Test fun jitendexWithFrequencies() {
        assumeTrue(jitendex.exists() && jpdb.exists())
        val store = InMemoryTermStore()
        YomitanImporter(store).import(jitendex)
        YomitanImporter(store).import(jpdb)
        val lookup = Lookup(store, TestData.deinflector)
        for (word in listOf("食べさせられた", "行った", "ありがとう", "コーヒー")) {
            val first = lookup.lookup(word).results.first()
            assertTrue("$word has senses", Glossary.senses(first.senses.first().row.glossaryJson).isNotEmpty())
        }
        val thanks = lookup.lookup("ありがとう").results
        assertEquals("all spellings in one result", 1, thanks.count { it.reading == "ありがとう" })
        val ranks = lookup.frequencyRanks(listOf("食べる", "行く", "殺害", "ない言葉ｘ"))
        assertTrue(ranks.getValue("行く") < ranks.getValue("殺害"))
        assertTrue("ない言葉ｘ" !in ranks)
        val eat = lookup.lookup("食べる").results.first()
        assertEquals("食べる", eat.expression)
        assertTrue("JPDB gives 食べる a rank", (eat.frequencyRank ?: 0) in 1..2000)
    }
}
