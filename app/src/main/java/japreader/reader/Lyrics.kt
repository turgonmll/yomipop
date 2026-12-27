package japreader.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import japreader.core.text.JapaneseText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Song lyrics from LRCLIB (lrclib.net), a free database filled in by its users. Asked only
 * when you search or tap "Song playing now"; the app itself comes with no lyrics.
 */
internal object Lyrics {
    data class Song(val id: Long, val title: String, val artist: String, val album: String, val seconds: Int, val text: String) {
        val japanese = text.any { JapaneseText.isKana(it) }
    }

    /** What a music app says it is playing; [seconds] 0 when it does not say. */
    data class Track(val title: String, val artist: String, val seconds: Int)

    /** The last search, kept so Back from a song returns to the results. */
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Song>?>(null)

    /**
     * Japanese lyrics sites, opened at their own search page in the in-app browser. The app never
     * takes lyrics from them by itself: Uta-Net's terms forbid scraping and copying.
     * [search] + the song's title is the site's own search address.
     */
    class Site(val name: String, private val search: String) {
        fun searchUrl(title: String) = search + URLEncoder.encode(title, "UTF-8")
    }
    val SITES = listOf(
        Site("Uta-Net", "https://www.uta-net.com/search/?Aselect=2&Bselect=3&Keyword="),
        Site("J-Lyric", "https://j-lyric.net/search.php?ct=2&kt="),
    )

    /** The playing song's search words and its title alone: the sites search by title. */
    private var playing: Pair<String, String>? = null
    fun setPlaying(track: Track) {
        val q = queries(track)
        query = q.first()
        playing = q.first() to q.last()
    }
    /** What to search the sites for: the title, if [query] is still the playing song's. */
    fun siteWords(): String = query.trim().let { q -> playing?.takeIf { it.first == q }?.second ?: q }

    private const val SONG_URL = "https://lrclib.net/api/get/"
    fun isLyrics(url: String) = url.startsWith(SONG_URL)

    suspend fun search(words: String): List<Song> = rank(fetch(words), 0)

    /** The playing song: title and artist first; the title alone if that finds nothing (names are often written differently). */
    suspend fun search(track: Track): List<Song> {
        var found = emptyList<Song>()
        for ((i, words) in queries(track).withIndex()) {
            if (i > 0) delay(300) // LRCLIB asks for one request at a time, with a pause between
            found = rank(fetch(words), track.seconds)
            if (found.isNotEmpty()) break
        }
        return found
    }

    private suspend fun fetch(words: String): List<Song> = withContext(Dispatchers.IO) {
        val conn = japreader.openHttp("https://lrclib.net/api/search?q=" + URLEncoder.encode(words, "UTF-8"))
        try {
            conn.setRequestProperty("User-Agent", "JapaneseReaderAndroid/1.0")
            when (val code = conn.responseCode) {
                200 -> parse(conn.inputStream.use { readLimited(it) }.decodeToString())
                429 -> error("LRCLIB is busy. Try again in a minute.")
                else -> error("LRCLIB answered with an error (HTTP $code). Try again later.")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(json: String): List<Song> {
        val a = JSONArray(json)
        return List(a.length()) { a.getJSONObject(it) }.mapNotNull { o ->
            fun text(key: String) = if (o.isNull(key)) "" else o.optString(key)
            val lyrics = text("plainLyrics").ifBlank { withoutTimes(text("syncedLyrics")) }
            if (lyrics.isBlank()) null // instrumental, or an entry without its text
            else Song(o.getLong("id"), text("trackName").trim(), text("artistName").trim(), text("albumName").trim(),
                o.optDouble("duration", 0.0).takeIf { it.isFinite() }?.toInt() ?: 0, lyrics)
        }
    }

    private val TIME = Regex("""^(\[[0-9:.]+])+[ \t]*""", RegexOption.MULTILINE)
    fun withoutTimes(lrc: String) = lrc.replace(TIME, "")

    /**
     * Japanese lyrics before romanised or translated ones, then the closest length to the
     * song playing ([seconds], 0 = unknown); the same text only once.
     */
    fun rank(songs: List<Song>, seconds: Int): List<Song> = songs
        .sortedWith(compareBy({ !it.japanese }, { if (seconds > 0) abs(it.seconds - seconds) else 0 }))
        .distinctBy { s -> s.text.filterNot { it.isWhitespace() } }

    private val EXTRAS = Regex(
        """[(\[（【［〔][^)\]）】］〕]*(?:official|music|video|lyric|audio|\bmv\b|\bpv\b|live|feat|ver|remaster|公式|歌詞|主題歌|テーマ)[^)\]）】］〕]*[)\]）】］〕]""",
        RegexOption.IGNORE_CASE,
    )
    private val TAIL = Regex("""\s*(?:official\s+)?(?:music\s+video|lyric\s+video|\bmv\b|\bpv\b|official\s+audio|official\s+video)\s*$""", RegexOption.IGNORE_CASE)
    private val QUOTED = Regex("""[「『]([^」』]+)[」』]""")

    /**
     * Searches to try for [track]. Video titles carry more than the song's name:
     * 歌手「曲名」 Official Music Video → 曲名.
     */
    fun queries(track: Track): List<String> {
        val plain = track.title.replace(EXTRAS, " ").replace(TAIL, "").trim().ifEmpty { track.title.trim() }
        val quoted = QUOTED.find(plain)
        val title = quoted?.groupValues?.get(1)?.trim() ?: plain
        val artist = track.artist.removeSuffix(" - Topic").replace(Regex("""(?i)\s*(official|vevo|公式).*$"""), "")
            .split(',', '、', '&', '/', ';').first().trim()
            .ifEmpty { quoted?.let { plain.substring(0, it.range.first).trim() }.orEmpty() }
        return listOf("$title $artist".trim(), title).distinct().filter { it.isNotEmpty() }
    }

    /** One line of the song per paragraph; a wide space keeps the gap between verses. */
    fun lines(text: String): List<String> = text.replace("\r", "").trim().split('\n').map { it.trim() }
        .fold(ArrayList<String>()) { out, line ->
            if (line.isNotEmpty()) out += line else if (out.lastOrNull() != GAP) out += GAP
            out
        }
    private const val GAP = "　"

    fun toDoc(song: Song): Doc = Doc.fromText("", song.title, SONG_URL + song.id, song.artist).copy(paragraphs = lines(song.text))
}
