package japreader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeinflectorTest {
    @Before fun setUp() = TestData.requireTransforms()

    private fun chain(text: String, base: String) =
        TestData.deinflector.deinflect(text).filter { it.text == base }.minByOrNull { it.transforms.size }?.transforms

    @Test fun causativePassivePast() {
        // られる is ambiguous, so Yomitan names it "potential or passive".
        assertEquals(listOf("causative", "potential or passive", "-た"), chain("食べさせられた", "食べる"))
    }

    @Test fun commonForms() {
        assertEquals(listOf("-た"), chain("行った", "行く"))
        assertEquals(listOf("negative"), chain("食べない", "食べる"))
        assertEquals(listOf("-ます"), chain("読みます", "読む"))
        assertTrue(chain("食べてる", "食べる")!!.isNotEmpty())
        assertEquals(listOf("-く"), chain("高く", "高い"))
    }

    @Test fun firstCandidateIsSourceItself() {
        val first = TestData.deinflector.deinflect("食べた").first()
        assertEquals("食べた", first.text)
        assertEquals(0L, first.conditions)
    }
}
