package japreader.core

import androidx.test.core.app.ApplicationProvider
import japreader.core.dict.InMemoryTermStore
import japreader.core.dict.SqliteTermStore
import japreader.core.dict.YomitanImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** KANJIDIC (kanji banks), in memory and in the phone's SQLite store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KanjiTest {
    private val kanjidic = File(TestData.root, "testdata/KANJIDIC_english.zip")

    @Test fun inMemory() {
        assumeTrue(kanjidic.exists())
        val store = InMemoryTermStore()
        YomitanImporter(store).import(kanjidic)
        check(store.findKanji(listOf("食", "x")))
        assertTrue(store.dictionaries().single().termCount > 10_000)
    }

    @Test fun sqlite() {
        assumeTrue(kanjidic.exists())
        val store = SqliteTermStore(ApplicationProvider.getApplicationContext(), "kanji-test.db")
        val id = YomitanImporter(store).import(kanjidic)
        check(store.findKanji(listOf("食", "x")))
        store.deleteDictionary(id)
        assertEquals(0, store.findKanji(listOf("食")).size)
        store.close()
    }

    private fun check(found: List<japreader.core.dict.KanjiRecord>) {
        val k = found.single().row
        assertEquals("食", k.character)
        assertTrue("eat" in k.meanings)
        assertTrue("ショク" in k.onyomi)
        assertTrue(k.kunyomi.any { it.startsWith("た.べる") })
        assertEquals("9", k.stats["strokes"])
    }
}
