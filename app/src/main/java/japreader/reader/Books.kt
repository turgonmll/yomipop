package japreader.reader

import android.content.Context
import japreader.core.text.TextFile

/**
 * A short story from Aozora Bunko (青空文庫) that comes with the app, in
 * assets/books/[id].txt: the Aozora file as published (Shift_JIS, ruby notation,
 * credits at the end), in modern spelling (新字新仮名). The easy reads are out of copyright.
 * [card]: its Aozora page, which also tells the library it is already there.
 * [published]: when the work first came out (not the edition Aozora typed in).
 * [modern]: from the last 50 years, still in copyright. The ones in assets are CC BY-NC-ND
 * (never edit those files); the others allow only personal copies, so they are not in the
 * app: [download] is the .zip it gets from the author's site when you open the book.
 */
internal class BundledBook(
    val id: String, val title: String, val author: String, val published: String, val about: String, card: String,
    val modern: Boolean = false, val download: String? = null,
) {
    val url = "https://www.aozora.gr.jp/cards/$card"
}

/**
 * Easiest first: by the share of their kanji words at JLPT N5–N4 (83% for ごん狐 down to
 * 62% for 走れメロス, measured by JlptTest). The notes are a rough guide.
 */
internal val BUNDLED_BOOKS = listOf(
    BundledBook("628", "ごん狐", "新美南吉", "1932", "A lonely fox and the man he wronged; read in every Japanese school.", "000121/card628.html"),
    BundledBook("3390", "浦島太郎", "楠山正雄", "1948–49", "The fisherman who visits the palace under the sea.", "000329/card3390.html"),
    BundledBook("637", "手袋を買いに", "新美南吉", "1943", "A fox cub goes into town to buy mittens.", "000121/card637.html"),
    BundledBook("473", "よだかの星", "宮沢賢治", "1934", "The ugly nighthawk who wants to become a star.", "000081/card473.html"),
    BundledBook("470", "セロ弾きのゴーシュ", "宮沢賢治", "1934", "A clumsy cellist and the animals who visit him at night.", "000081/card470.html"),
    BundledBook("18376", "桃太郎", "楠山正雄", "1922", "Peach Boy, the best-known folktale.", "000329/card18376.html"),
    BundledBook("43752", "どんぐりと山猫", "宮沢賢治", "1924", "A boy is asked to judge the acorns' quarrel.", "000081/card43752.html"),
    BundledBook("43016", "トロッコ", "芥川龍之介", "1922", "A boy rides a mine cart too far from home.", "000879/card43016.html"),
    BundledBook("18377", "かちかち山", "楠山正雄", "1922", "The rabbit takes revenge on the tanuki.", "000329/card18377.html"),
    BundledBook("43754", "注文の多い料理店", "宮沢賢治", "1924", "Two hunters find a restaurant with many requests.", "000081/card43754.html"),
    BundledBook("54372", "赤い蝋燭と人魚", "小川未明", "1921", "A mermaid's daughter raised by candle makers.", "001475/card54372.html"),
    BundledBook("799", "夢十夜", "夏目漱石", "1908", "Ten strange dreams; the first is famous.", "000148/card799.html"),
    BundledBook("92", "蜘蛛の糸", "芥川龍之介", "1918", "The Buddha lowers a spider's thread into hell. Very short.", "000879/card92.html"),
    BundledBook("43015", "杜子春", "芥川龍之介", "1920", "A young man in old China and a hermit's test.", "000879/card43015.html"),
    BundledBook("1567", "走れメロス", "太宰治", "1940", "Melos runs to save his friend; a school classic.", "000035/card1567.html"),
    // Modern: also easiest first (70% for 夏と少年の短篇 down to 54% for くじらようかん).
    BundledBook("56182", "夏と少年の短篇", "片岡義男", "1988–92", "Seven short stories of boys, girls and summer.", "001506/card56182.html", modern = true),
    BundledBook("56911", "彼のオートバイ、彼女の島", "片岡義男", "1977", "A summer love story with motorbikes; made into a film.", "001506/card56911.html", modern = true),
    BundledBook("56796", "道順は彼女に訊く", "片岡義男", "1997", "A woman vanished five years ago; a writer asks why. A long novel.", "001506/card56796.html", modern = true),
    BundledBook("434", "神さんが降りてきた。", "植松眞人", "1999", "A man buys a god from a vending machine. Told in Osaka dialect.", "000032/card434.html", modern = true,
        download = "http://www.vesta.dti.ne.jp/~isana/aozora/kamisan/kamisan.zip"),
    BundledBook("887", "われらリフター", "佐野良二", "1980–81", "A librarian loses at arm wrestling and takes up weightlifting. A comic novel.", "000054/card887.html", modern = true,
        download = "https://ryoji-kobo.jp/warera/warera.zip"),
    BundledBook("61170", "くじらようかん", "澤西祐典", "2019", "A short literary piece around a whale-shaped sweet from Onomichi.", "001918/card61170.html", modern = true),
)

/**
 * When [doc] was published, for the library: known for the books above, else read from the
 * credits at the end of an Aozora text. Those often name only the edition it was typed from,
 * which can be decades newer than the work, so that is called an edition. Null: not known.
 */
internal fun publishedLabel(doc: Doc): String? {
    if (!doc.book) return null
    BUNDLED_BOOKS.firstOrNull { it.url == doc.url }?.let { return "Published ${it.published}" }
    val credits = doc.paragraphs.subList(doc.paragraphs.indexOfLast { it.startsWith("底本：") }.takeIf { it >= 0 } ?: return null, doc.paragraphs.size)
    /** The years in the block that starts with [label], up to the next label or note. */
    fun years(label: String): List<Int> {
        val start = credits.indexOfFirst { it.startsWith(label) }
        if (start < 0) return emptyList()
        val rest = credits.drop(start + 1).takeWhile { !CREDIT_LABEL.containsMatchIn(it) }
        return (listOf(credits[start]) + rest).flatMap { l -> CREDIT_YEAR.findAll(l).map { it.groupValues[1].toInt() } }
    }
    val first = years("初出：")
    if (first.isNotEmpty()) {
        val from = first.min(); val to = first.max()
        return if (from == to) "Published $from" else "Published $from–$to"
    }
    val edition = years("底本の親本：").ifEmpty { years("親本：") }.ifEmpty { years("底本：") }
    return edition.firstOrNull()?.let { "$it edition" }
}

/** 1932（昭和7）年 */
private val CREDIT_YEAR = Regex("""(1[0-9]{3}|20[0-9]{2})（[^）]{2,8}）年""")
private val CREDIT_LABEL = Regex("""^(底本|親本|初出|入力|校正|※|\d{4}年)""")

/** One of [BUNDLED_BOOKS] as a book, ready to save in the library. Goes online if it has a [BundledBook.download]. */
internal fun loadBundled(context: Context, b: BundledBook): Doc {
    if (b.download != null) return downloadBook(b.download, b.title, b.author).copy(url = b.url, site = b.author)
    val bytes = context.assets.open("books/${b.id}.txt").use { it.readBytes() }
    return bookFromBytes(bytes, b.title, author = b.author).copy(url = b.url, site = b.author)
}

/**
 * A text file as a book: Aozora Bunko markup turned into the author's readings and
 * chapter headings, its title (first line) and [author] line taken off the top, and
 * Aozora's credits (底本, 入力, 校正…) kept at the end.
 */
internal fun bookFromBytes(bytes: ByteArray, fallbackTitle: String, author: String? = null): Doc {
    val raw = TextFile.decode(bytes)
    val aozora = japreader.core.text.Aozora.paragraphs(raw)
    var paras = aozora
        ?: Doc.splitParagraphs(raw).map { japreader.core.text.BookParagraph(it, heading = PLAIN_HEADING.matches(it)) }
    // Aozora files start with the title; other files are named by their file name.
    val title = if (aozora != null && paras.size > 1 && paras.first().text.length <= 60) paras.first().text else ""
    if (title.isNotEmpty()) paras = paras.drop(1)
    // A file from the author's own site may have no Aozora notation but the same first lines.
    if (aozora == null && author != null && paras.size > 1 && paras.first().text == fallbackTitle) paras = paras.drop(1)
    // Aozora's second line is the author (宮沢賢治), sometimes with a translator line after it.
    var byLine = author
    if (author != null && paras.firstOrNull()?.text == author) paras = paras.drop(1)
    else if (author == null && aozora != null && paras.size > 1 && paras.first().text.let { it.length <= 12 && it.none { c -> c in "。、！？「」" } }) {
        byLine = paras.first().text
        paras = paras.drop(1)
    }
    if (paras.isEmpty()) error("The file has no text.")
    // Aozora asks that the volunteers' credits travel with the text.
    val credits = raw.replace("\r\n", "\n").lines().dropWhile { !it.startsWith("底本：") }
        .map { it.replace(Regex("《[ぁ-ゖァ-ヺー・]+》|［＃[^］]*］|｜"), "").trim() }.filter { it.isNotEmpty() }
    val ruby = reuseReadings(paras.map { it.text }, paras.map { it.ruby })
    return Doc.fromText("", title.ifEmpty { fallbackTitle }).copy(
        paragraphs = paras.map { it.text } + credits,
        ruby = ruby.withIndex().filter { it.value.isNotEmpty() }.associate { it.index to it.value },
        headings = paras.withIndex().filter { it.value.heading || isChapterLine(it.value.text) }.map { it.index },
        book = true,
        site = byLine,
    )
}

/**
 * Aozora gives a word's reading usually only the first time it appears (兵十《へいじゅう》).
 * Words of two or more characters with one reading in the whole book get it wherever
 * else they appear too, instead of a guess (加助 read か|すけ). Single kanji are left
 * alone: 中 is なか in one place and ちゅう in another.
 */
internal fun reuseReadings(texts: List<String>, spans: List<List<japreader.core.text.RubySpan>>): List<List<japreader.core.text.RubySpan>> {
    val readings = HashMap<String, MutableSet<String>>()
    for ((i, list) in spans.withIndex()) for (sp in list) {
        val word = texts[i].substring(sp.start, sp.end)
        if (word.length >= 2) readings.getOrPut(word) { HashSet() } += sp.reading
    }
    val known = readings.filterValues { it.size == 1 }.mapValues { it.value.first() }
        .entries.sortedByDescending { it.key.length } // longer words first: 小狐 before 狐
    if (known.isEmpty()) return spans
    return texts.mapIndexed { i, text ->
        val out = spans[i].toMutableList()
        for ((word, reading) in known) {
            var at = text.indexOf(word)
            while (at >= 0) {
                val end = at + word.length
                if (out.none { it.start < end && at < it.end }) out += japreader.core.text.RubySpan(at, end, reading)
                at = text.indexOf(word, end)
            }
        }
        out.sortedBy { it.start }
    }
}

/** A chapter line in a plain text file: 第一章, 第3話 (with an optional name after it). */
private val PLAIN_HEADING = Regex("""第[一二三四五六七八九十百〇0-9０-９]+[章話回節部幕].{0,25}""")

/** A line that is only a chapter number (一, 十二), as some Aozora files mark chapters, or 第一章. */
private fun isChapterLine(text: String) =
    text.length <= 4 && text.all { it in "一二三四五六七八九十百〇" } || PLAIN_HEADING.matches(text)

/** Places to find more to read, for the browser's bookmarks. */
internal val BOOKMARKS = listOf(
    "DuckDuckGo (search)" to BROWSE_HOME,
    "Aozora Bunko 青空文庫 (free classics)" to "https://www.aozora.gr.jp/",
    "Fukumusume 福娘童話集 (folktales for children)" to "https://hukumusume.com/",
    "Tadoku たどく (free easy readers, PDF)" to "https://tadoku.org/japanese/free-books/",
    "Kakuyomu カクヨム (new web novels)" to "https://kakuyomu.jp/",
    "NHK News Web Easy (news in easy Japanese)" to "https://news.web.nhk/news/easy/",
    "ITmedia NEWS (tech news)" to "https://www.itmedia.co.jp/news/",
    "Japanese Wikipedia" to "https://ja.m.wikipedia.org/",
)

internal const val BROWSE_HOME = "https://duckduckgo.com/?kl=jp-jp"

/**
 * A text file or Aozora .zip the browser was asked to download, as a book: the
 * first .txt in a zip. Uses the page's cookies; at most 8 MB.
 */
internal fun downloadBook(url: String, fallbackTitle: String, author: String? = null): Doc {
    val conn = japreader.openHttp(url, readTimeoutMs = 60_000)
    android.webkit.CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
    try {
        if (conn.responseCode != 200) error("Download failed: HTTP ${conn.responseCode}")
        val bytes = conn.inputStream.use { readLimited(it) }
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        val text = if (!isZip) bytes else java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name.endsWith(".txt", ignoreCase = true) }
                ?.let { readLimited(zip) } ?: error("No text file (.txt) in the download.")
        }
        return bookFromBytes(text, fallbackTitle, author).copy(url = url)
    } finally {
        conn.disconnect()
    }
}

/** Downloads the browser opens as books; anything else goes to the phone's browser. */
internal fun isBookDownload(url: String, mimeType: String?): Boolean {
    val path = android.net.Uri.parse(url).path.orEmpty().lowercase()
    return path.endsWith(".zip") || path.endsWith(".txt") ||
        mimeType == "application/zip" || mimeType == "text/plain"
}

/**
 * Puts the author's readings ([spans], from Aozora Bunko) over the words in place of
 * the guessed ones. A reading that covers several words (川上《かわかみ》 split as 川|上)
 * joins them into one word, so it sits over the whole of it.
 */
internal fun applyAuthorReadings(words: List<japreader.core.furigana.Word>, spans: List<japreader.core.text.RubySpan>): List<japreader.core.furigana.Word> {
    if (spans.isEmpty() || words.isEmpty()) return words
    // Join words that one reading spans.
    val joined = ArrayList<japreader.core.furigana.Word>()
    var i = 0
    while (i < words.size) {
        val w = words[i]
        val end = w.start + w.text.length
        val span = spans.firstOrNull { it.start >= w.start && it.start < end && it.end > end }
        var j = i
        if (span != null) {
            while (j + 1 < words.size && words[j].start + words[j].text.length < span.end) j++
            if (words[j].start + words[j].text.length < span.end) j = i // runs past the paragraph: leave as is
        }
        if (j == i) { joined += w; i++; continue }
        val group = words.subList(i, j + 1)
        val text = group.joinToString("") { it.text }
        joined += japreader.core.furigana.Word(w.start, text, group.flatMap { it.pieces }, text)
        i = j + 1
    }
    return joined.map { w ->
        val end = w.start + w.text.length
        val inside = spans.filter { it.start >= w.start && it.end <= end }.sortedBy { it.start }
        if (inside.isEmpty()) w else w.copy(pieces = withReadings(w, inside))
    }
}

/** [w]'s pieces with [spans] as pieces of their own; guessed readings kept only on pieces left whole. */
private fun withReadings(w: japreader.core.furigana.Word, spans: List<japreader.core.text.RubySpan>): List<japreader.core.furigana.Ruby> {
    val original = ArrayList<Triple<Int, Int, String?>>()
    var o = w.start
    for (p in w.pieces) { original += Triple(o, o + p.text.length, p.reading); o += p.text.length }
    val out = ArrayList<japreader.core.furigana.Ruby>()
    fun text(from: Int, to: Int) = w.text.substring(from - w.start, to - w.start)
    fun plain(from: Int, to: Int) {
        for ((ps, pe, reading) in original) {
            val s = maxOf(from, ps); val e = minOf(to, pe)
            if (s < e) out += japreader.core.furigana.Ruby(text(s, e), if (s == ps && e == pe) reading else null)
        }
    }
    var cur = w.start
    for (sp in spans) {
        if (sp.start < cur) continue
        plain(cur, sp.start)
        out += japreader.core.furigana.Ruby(text(sp.start, sp.end), sp.reading)
        cur = sp.end
    }
    plain(cur, w.start + w.text.length)
    return out
}

private val KAKUYOMU_CHAPTER = Regex("""https://kakuyomu\.jp/works/(\d+)/episodes/\d+""")

/**
 * [next] (the page's own "next" link) if it is the next chapter of the Kakuyomu novel
 * [page] belongs to. Other sites use that link for other things, such as page 2 of a list.
 */
internal fun nextChapter(page: String, next: String?): String? {
    val novel = KAKUYOMU_CHAPTER.matchEntire(page.substringBefore('?').substringBefore('#'))?.groupValues?.get(1) ?: return null
    return next?.takeIf { KAKUYOMU_CHAPTER.matchEntire(it)?.groupValues?.get(1) == novel }
}
