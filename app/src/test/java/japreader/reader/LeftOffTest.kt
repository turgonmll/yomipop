package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The screens written when the app closes come back the same, at the place you were. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LeftOffTest {
    private val file = File.createTempFile("screens", ".json").apply { deleteOnExit() }

    private fun reopen(stack: List<Screen>, home: HomePlace = HomePlace()): Pair<List<Screen>?, HomePlace> {
        file.delete() // Java on Windows cannot rename over an existing file (Android can)
        ScreenStore.write(file, stack, home)
        val back = HomePlace()
        return ScreenStore.read(file, back) to back
    }

    @Test fun textOpensAtTheLineYouReached() {
        val doc = Doc.fromText("一つ目。\n二つ目。\n三つ目。", "題")
        val (screens, _) = reopen(listOf(Screen.Home, Screen.Read(doc).apply { place = 2 to 0.5f }))
        assertEquals(listOf(Screen.Home, Screen.Read(doc.copy(position = 2, offset = 0.5f))), screens)
    }

    @Test fun browserOpensAtThePageYouWereOn() {
        val (screens, _) = reopen(listOf(Screen.Home, Screen.Web("https://a.example/").apply { current = "https://a.example/b" }))
        assertEquals("https://a.example/b", (screens!!.last() as Screen.Web).url)
    }

    @Test fun typedTextAndTabsAreKept() {
        val home = HomePlace().apply { section.value = 1; shelf.value = 2; source.value = 3; feed.value = 1; query.value = "猫" }
        val (screens, back) = reopen(listOf(Screen.Home, Screen.Paste(7).apply { title = "題"; text = "猫がいる" }), home)
        val paste = screens!!.last() as Screen.Paste
        assertEquals("題" to "猫がいる", paste.title to paste.text)
        assertEquals(listOf(1, 2, 3, 1), listOf(back.section, back.shelf, back.source, back.feed).map { it.value })
        assertEquals("猫", back.query.value)
    }

    @Test fun noFileOrADamagedOneStartsFresh() {
        file.writeText("{\"screens\": [")
        assertNull(ScreenStore.read(file, HomePlace()))
        file.delete()
        assertNull(ScreenStore.read(file, HomePlace()))
    }
}
