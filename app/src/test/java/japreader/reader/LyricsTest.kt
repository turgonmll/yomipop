package japreader.reader

import org.junit.Assert.assertEquals
import org.junit.Test

/** Made-up songs only: no real lyrics in the code. */
class LyricsTest {
    private fun song(id: Long, text: String, seconds: Int = 200) = Lyrics.Song(id, "曲", "歌手", "", seconds, text)
    private fun first(title: String, artist: String) = Lyrics.queries(Lyrics.Track(title, artist, 0)).first()

    @Test fun titlesFromMusicApps() {
        assertEquals("青い空 山田花子", first("青い空", "山田花子"))
        assertEquals("青い空 山田花子", first("青い空 (feat. 鈴木)", "山田花子, 鈴木"))
        assertEquals("青い空 山田花子", first("山田花子「青い空」 Official Music Video", "山田花子 Official YouTube Channel"))
        assertEquals("青い空 山田花子", first("山田花子『青い空』【公式MV】", ""))
        assertEquals("Blue Sky Hanako", first("Blue Sky", "Hanako - Topic"))
        assertEquals(listOf("青い空"), Lyrics.queries(Lyrics.Track("青い空", "", 0)))
    }

    @Test fun japaneseFirstThenClosestLengthAndNoCopies() = assertEquals(
        listOf(3L, 2L, 1L),
        Lyrics.rank(listOf(song(1, "aoi sora"), song(2, "青い空と海", 260), song(3, "青い空だ", 201), song(4, "青い 空だ", 230)), 200).map { it.id },
    )

    @Test fun versesStayApart() = assertEquals(
        listOf("一行目", "二行目", "　", "三行目"), Lyrics.lines("一行目\r\n二行目 \n\n\n三行目\n\n"),
    )

    @Test fun timesAreRemoved() = assertEquals("一行目\n\n二行目", Lyrics.withoutTimes("[00:01.20] 一行目\n[00:03.00]\n[00:04.10][00:20.10]二行目"))

    @Test fun sitesAreSearchedByTitle() {
        Lyrics.setPlaying(Lyrics.Track("青い空", "山田花子", 0))
        assertEquals("青い空", Lyrics.siteWords())
        Lyrics.query = "赤い空 "
        assertEquals("赤い空", Lyrics.siteWords())
        assertEquals(true, Lyrics.SITES.first().searchUrl("空").endsWith("Keyword=%E7%A9%BA"))
    }
}
