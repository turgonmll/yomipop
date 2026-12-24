package japreader.core

import androidx.test.core.app.ApplicationProvider
import japreader.core.dict.SqliteTermStore
import japreader.core.dict.YomitanImporter
import japreader.core.lookup.Lookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The phone's SQLite store, run on the laptop with Robolectric: same lookups as the in-memory store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SqliteTermStoreTest {
    @Test fun importAndLookup() {
        TestData.requireJmdict()
        TestData.requireTransforms()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = SqliteTermStore(context)

        val start = System.nanoTime()
        val id = YomitanImporter(store).import(TestData.jmdictZip)
        val seconds = (System.nanoTime() - start) / 1e9
        val dbFile = context.getDatabasePath("dictionaries.db")
        println("Import: %.1f s, database %.0f MB".format(seconds, dbFile.length() / 1e6))

        val info = store.dictionaries().single()
        assertEquals(id, info.id)
        assertTrue(info.termCount > 150_000)

        val lookup = Lookup(store, TestData.deinflector)
        val t = lookup.lookup("食べさせられたくなかった。").results.first()
        assertEquals("食べる", t.expression)
        assertEquals("to eat", japreader.core.dict.Glossary.glossText(t.senses.first().row.glossaryJson))
        assertEquals("日本語", lookup.lookup("日本語を勉強").results.first().expression)
        assertEquals("コーヒー", lookup.lookup("コーヒー").results.first().reading)

        assertTrue(store.findReadings(listOf("人気")).map { it.reading }.containsAll(listOf("にんき", "ひとけ")))
        assertTrue("v5" in store.findReadings(listOf("向う")).first { it.reading == "むかう" }.rules)

        // Disabling the dictionary hides it from lookups; deleting removes it.
        store.setEnabled(id, false)
        assertEquals(0, lookup.lookup("食べる").results.size)
        store.deleteDictionary(id)
        assertEquals(0, store.dictionaries().size)
        store.close()
    }

    /** Jitendex (the recommended download) plus JPDB frequencies through the real store. */
    @Test fun jitendexImport() {
        val jitendex = File(TestData.root, "testdata/jitendex-yomitan.zip")
        val jpdb = File(TestData.root, "testdata/JPDB_freq.zip")
        org.junit.Assume.assumeTrue(jitendex.exists() && jpdb.exists())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = SqliteTermStore(context)
        var start = System.nanoTime()
        YomitanImporter(store).import(jitendex)
        val jitSeconds = (System.nanoTime() - start) / 1e9
        start = System.nanoTime()
        YomitanImporter(store).import(jpdb)
        val freqSeconds = (System.nanoTime() - start) / 1e9
        val dbFile = context.getDatabasePath("dictionaries.db")
        println("Jitendex %.1f s, JPDB %.1f s, database %.0f MB".format(jitSeconds, freqSeconds, dbFile.length() / 1e6))
        val lookup = Lookup(store, TestData.deinflector)
        val t = lookup.lookup("食べさせられた").results.first()
        assertEquals("食べる", t.expression)
        assertEquals(184, t.frequencyRank)
        val ms = (1..50).map { val s = System.nanoTime(); lookup.lookup("行ってきます"); (System.nanoTime() - s) / 1e6 }.drop(5).average()
        println("Lookup %.1f ms".format(ms))
        store.close()
    }
}
