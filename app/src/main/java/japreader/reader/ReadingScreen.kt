package japreader.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import japreader.Engine
import japreader.core.furigana.Word
import japreader.core.lookup.LookupResult
import japreader.core.text.JapaneseText
import japreader.ui.LookupResults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Text size and furigana on/off, kept between sessions. */
object ReaderPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("reader", Context.MODE_PRIVATE)
    fun fontSize(c: Context) = prefs(c).getInt("font_size", 20)
    fun setFontSize(c: Context, v: Int) = prefs(c).edit().putInt("font_size", v).apply()
    const val ALL = 0
    const val UNCOMMON = 1
    const val OFF = 2
    /** ALL, UNCOMMON (only words outside the [commonTop] most common) or OFF. */
    fun furiganaMode(c: Context) = prefs(c).getInt("furigana_mode", if (prefs(c).getBoolean("furigana", true)) ALL else OFF)
    fun setFuriganaMode(c: Context, v: Int) = prefs(c).edit().putInt("furigana_mode", v).apply()
    fun mincho(c: Context) = prefs(c).getBoolean("mincho", false)
    fun setMincho(c: Context, v: Boolean) = prefs(c).edit().putBoolean("mincho", v).apply()
    /** Extra space between lines as a fraction of the text size. */
    fun lineGap(c: Context) = prefs(c).getFloat("line_gap", 0.15f)
    fun setLineGap(c: Context, v: Float) = prefs(c).edit().putFloat("line_gap", v).apply()
    fun commonTop(c: Context) = prefs(c).getInt("common_top", 5000)
    fun setCommonTop(c: Context, v: Int) = prefs(c).edit().putInt("common_top", v).apply()
    /** Furigana only on words you have tapped (see [revealed]). */
    const val TAPPED = 3
    /** Colour words by how common they are (needs a frequency dictionary). */
    fun colorWords(c: Context) = prefs(c).getBoolean("color_words", true)
    fun setColorWords(c: Context, v: Boolean) = prefs(c).edit().putBoolean("color_words", v).apply()

    /** Dictionary forms of the words you have tapped, for [TAPPED]: their furigana stays on. */
    val revealed = androidx.compose.runtime.mutableStateListOf<String>()
    private var revealedLoaded = false
    fun loadRevealed(c: Context) {
        if (revealedLoaded) return
        revealedLoaded = true
        revealed.addAll(prefs(c).getString("revealed", "").orEmpty().split('\n').filter { it.isNotEmpty() })
    }
    fun reveal(c: Context, base: String) {
        if (base.isEmpty() || base in revealed) return
        revealed += base
        while (revealed.size > 5000) revealed.removeAt(0)
        prefs(c).edit().putString("revealed", revealed.joinToString("\n")).apply()
    }
    fun forgetRevealed(c: Context) {
        revealed.clear()
        prefs(c).edit().remove("revealed").apply()
    }
}

/**
 * How rare a word is, as a colour (TangoRisto coloured words by JLPT level; this goes by
 * the frequency list instead). Null: common (top 5,000) or not in the list (mostly names).
 */
@Composable
private fun difficultyColor(rank: Int?): androidx.compose.ui.graphics.Color? {
    // The JPDB list comes from anime, dramas and novels, where everyday news words rank
    // lower than one would think (交通 ~10,000+, 大雪 ~28,000): so the top 5,000 stay plain.
    if (rank == null || rank <= 5000) return null
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (light, night) = when {
        rank <= 10000 -> 0xFF2E7D32 to 0xFF81C784 // green
        rank <= 20000 -> 0xFF9A7400 to 0xFFFFD54F // amber
        rank <= 40000 -> 0xFFD84315 to 0xFFFFB74D // orange
        else -> 0xFFC62828 to 0xFFEF9A9A // red
    }
    return androidx.compose.ui.graphics.Color(if (dark) night else light)
}

/** The word being looked up: which block (0 = title when shown), where it starts, and the result. */
private data class Selection(val block: Int, val start: Int, val result: LookupResult?)

/** [place]: where you were in the text (paragraph, share of its height), if newer than [doc] says; [onPlace] hears each move. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingScreen(
    doc: Doc, place: Pair<Int, Float>?, onPlace: (Pair<Int, Float>) -> Unit, onBack: () -> Unit, onSaved: (Doc) -> Unit, onOpenPage: (String) -> Unit, onNextChapter: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val start = remember(doc.id) { place ?: (doc.position to doc.offset) }
    val currentOnPlace by androidx.compose.runtime.rememberUpdatedState(onPlace)
    var fontSize by remember { mutableStateOf(ReaderPrefs.fontSize(context)) }
    var furiganaMode by remember { mutableStateOf(ReaderPrefs.furiganaMode(context)) }
    var commonTop by remember { mutableStateOf(ReaderPrefs.commonTop(context)) }
    var colorWords by remember { mutableStateOf(ReaderPrefs.colorWords(context)) }
    remember { ReaderPrefs.loadRevealed(context) }
    var mincho by remember { mutableStateOf(ReaderPrefs.mincho(context)) }
    var lineGap by remember { mutableStateOf(ReaderPrefs.lineGap(context)) }
    var menu by remember { mutableStateOf(false) }
    var chapters by remember { mutableStateOf(false) }
    var furiganaMenu by remember { mutableStateOf(false) }
    var selection by remember(doc.id) { mutableStateOf<Selection?>(null) }
    // What the panel shows; kept while it slides away after closing.
    var panelResult by remember(doc.id) { mutableStateOf<LookupResult?>(null) }
    var panelContext by remember(doc.id) { mutableStateOf<japreader.LookupContext?>(null) }

    val lyrics = doc.url?.let(Lyrics::isLyrics) == true
    val hasTitle = doc.title.isNotBlank()
    val blocks = remember(doc) { if (hasTitle) listOf(doc.title) + doc.paragraphs else doc.paragraphs }
    LaunchedEffect(selection) {
        selection?.let {
            panelResult = it.result
            panelContext = japreader.LookupContext(blocks[it.block], it.start, doc.displayTitle)
        }
    }
    // Words with readings, block by block: from where you left off onwards first, a few dozen
    // at a time, so a long book opens at once (blocks not done yet show as plain text).
    val words by produceState<List<List<Word>?>?>(null, doc) {
        fun wordsOf(i: Int, w: List<Word>): List<Word> {
            val b = blocks[i]
            val p = if (hasTitle) i - 1 else i
            return when {
                // A chapter number (一, 二…) needs no reading.
                p in doc.headings && b.all { it in "一二三四五六七八九十百〇0123456789０１２３４５６７８９" } ->
                    w.map { it.copy(pieces = it.pieces.map { r -> r.copy(reading = null) }) }
                else -> doc.ruby[p]?.let { applyAuthorReadings(w, it) } ?: w
            }
        }
        val out = arrayOfNulls<List<Word>>(blocks.size)
        val from = (start.first - 3).coerceIn(0, blocks.size)
        for (chunk in ((from until blocks.size) + (0 until from)).chunked(40)) {
            val split = Engine.words(chunk.map { blocks[it] })
            withContext(Dispatchers.Default) { chunk.forEachIndexed { n, i -> out[i] = wordsOf(i, split[n]) } }
            value = out.toList()
        }
        if (blocks.isEmpty()) value = emptyList()
    }
    val allWordsReady = words?.all { it != null } == true
    // How common each word is, for "only less common words" (empty without a frequency dictionary).
    val ranks by produceState<Map<String, Int>>(emptyMap(), allWordsReady) {
        if (!allWordsReady) return@produceState
        val w = words?.filterNotNull() ?: return@produceState
        value = Engine.frequencyRanks(w.flatten().filter { it.pieces.any { p -> p.reading != null } }.flatMap { listOf(it.base, it.text) }.toSet())
    }
    fun rankOf(word: Word): Int? = minOf(ranks[word.base] ?: Int.MAX_VALUE, ranks[word.text] ?: Int.MAX_VALUE)
        .takeIf { it != Int.MAX_VALUE }
    val revealedSet = ReaderPrefs.revealed.toSet()
    val shownWords = remember(words, ranks, furiganaMode, commonTop, revealedSet) {
        val w = words
        fun plain(word: Word) = word.copy(pieces = word.pieces.map { it.copy(reading = null) })
        when {
            w == null -> w
            furiganaMode == ReaderPrefs.TAPPED -> w.map { block -> block?.map { if (it.base in revealedSet) it else plain(it) } }
            furiganaMode != ReaderPrefs.UNCOMMON || ranks.isEmpty() -> w
            else -> w.map { block -> block?.map { if ((rankOf(it) ?: Int.MAX_VALUE) <= commonTop) plain(it) else it } }
        }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = start.first)
    /** Where you are: the paragraph at the top, and how far into it (0–1 of its height). */
    fun here(): Pair<Int, Float> {
        val i = listState.firstVisibleItemIndex
        val size = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.size ?: 0
        return i to if (size > 0) (listState.firstVisibleItemScrollOffset.toFloat() / size).coerceIn(0f, 1f) else 0f
    }
    // Back to the exact line: once the paragraph is laid out, scroll as far into it as you were
    // (a share of its height, so it still fits after a text size change).
    var placed by remember(doc.id) { mutableStateOf(start.second <= 0f) }
    if (!placed && words != null) LaunchedEffect(doc.id) {
        val item = snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == start.first } }
            .first { it != null }!!
        listState.scrollToItem(start.first, (start.second * item.size).toInt())
        placed = true
    }

    // For every text, saved or not: kept with the screen, so the app reopens at this line.
    LaunchedEffect(doc.id) {
        snapshotFlow { if (placed && listState.layoutInfo.visibleItemsInfo.isNotEmpty()) here() else null }
            .collectLatest { if (it != null) currentOnPlace(it) }
    }
    if (doc.saved) LaunchedEffect(doc.id) { Library.markRead(doc.id) }
    if (doc.saved) LaunchedEffect(doc.id) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collectLatest {
            delay(800)
            if (placed) here().let { (i, f) -> Library.setPosition(doc.id, i, f) }
        }
    }
    // Also on leaving, so a quick Back right after scrolling is not lost.
    if (doc.saved) androidx.compose.runtime.DisposableEffect(doc.id) {
        onDispose { if (placed) here().let { (i, f) -> Library.setPosition(doc.id, i, f) } }
    }

    /** Look up the word a tap at [index] of block [block] lands in (from its start, not the tapped character). */
    fun selectTapped(block: Int, index: Int) {
        val shown = selection?.takeIf { it.block == block && it.result != null }
            ?.let { it.start until it.start + it.result!!.matchedLength.coerceAtLeast(1) }
        selection = Selection(block, index, null)
        scope.launch {
            val (start, r) = Engine.lookupAt(blocks[block], index, words?.getOrNull(block), shown)
            // "Only words I've tapped": this word's furigana stays on from now on.
            words?.getOrNull(block)?.lastOrNull { it.start <= index }?.let { ReaderPrefs.reveal(context, it.base) }
            if (selection?.block == block && selection?.start == index) selection = Selection(block, start, r)
        }
    }

    /** Look up the word at [index] of block [block] and show it in the panel. */
    fun select(block: Int, index: Int) {
        selection = Selection(block, index, null)
        scope.launch {
            val r = Engine.lookupFrom(blocks[block], index, words?.getOrNull(block).orEmpty())
            if (selection?.block == block && selection?.start == index) selection = Selection(block, index, r)
        }
    }

    /** Move the panel to the previous (-1) or next (+1) word with Japanese in it, across paragraphs. */
    fun step(direction: Int) {
        val sel = selection ?: return
        val all = words ?: return
        val starts = all.flatMapIndexed { b, ws -> ws.orEmpty().filter { JapaneseText.hasJapanese(it.text) }.map { b to it.start } }
        val here = starts.indexOfLast { (b, st) -> b < sel.block || (b == sel.block && st <= sel.start) }
        val target = if (direction > 0) {
            val end = sel.start + (sel.result?.matchedLength ?: 1).coerceAtLeast(1)
            starts.firstOrNull { (b, st) -> b > sel.block || (b == sel.block && st >= end) }
        } else {
            starts.getOrNull(if (here >= 0 && starts[here] == (sel.block to sel.start)) here - 1 else here)
        }
        target?.let { (b, st) ->
            select(b, st)
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == b }) scope.launch { listState.animateScrollToItem(b) }
        }
    }

    Scaffold(
        topBar = { Column {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (!doc.saved) TextButton(onClick = { onSaved(Library.save(doc)) }) { Text("Save") }
                    Box {
                        TextButton(onClick = { furiganaMenu = true }) {
                            Text(
                                when (furiganaMode) {
                                    ReaderPrefs.ALL -> "ふりがな ✓"
                                    ReaderPrefs.UNCOMMON -> "ふりがな ½"
                                    ReaderPrefs.TAPPED -> "ふりがな tap"
                                    else -> "ふりがな"
                                },
                            )
                        }
                        DropdownMenu(expanded = furiganaMenu, onDismissRequest = { furiganaMenu = false }) {
                            fun setMode(m: Int) { furiganaMode = m; ReaderPrefs.setFuriganaMode(context, m); furiganaMenu = false }
                            fun mark(on: Boolean) = if (on) "✓ " else "    "
                            DropdownMenuItem(text = { Text(mark(furiganaMode == ReaderPrefs.ALL) + "All words") },
                                onClick = { setMode(ReaderPrefs.ALL) })
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(mark(furiganaMode == ReaderPrefs.UNCOMMON) + "Only less common words")
                                        if (ranks.isEmpty() && allWordsReady) Text(
                                            "    Needs Word frequency (JPDB): ☰ → Dictionaries & settings",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                onClick = { setMode(ReaderPrefs.UNCOMMON) },
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(mark(furiganaMode == ReaderPrefs.TAPPED) + "Only words I've tapped")
                                        Text("    A word's furigana shows once you've looked it up",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                onClick = { setMode(ReaderPrefs.TAPPED) },
                            )
                            DropdownMenuItem(text = { Text(mark(furiganaMode == ReaderPrefs.OFF) + "Off") },
                                onClick = { setMode(ReaderPrefs.OFF) })
                            if (furiganaMode == ReaderPrefs.TAPPED && ReaderPrefs.revealed.isNotEmpty()) {
                                androidx.compose.material3.HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Forget tapped words (${ReaderPrefs.revealed.size})") },
                                    onClick = { ReaderPrefs.forgetRevealed(context); furiganaMenu = false },
                                )
                            }
                            if (furiganaMode == ReaderPrefs.UNCOMMON) {
                                androidx.compose.material3.HorizontalDivider()
                                Text("No furigana on the most common…", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                for (n in listOf(1000, 3000, 5000, 10000, 20000)) {
                                    DropdownMenuItem(
                                        text = { Text(mark(commonTop == n) + "%,d words".format(n)) },
                                        onClick = { commonTop = n; ReaderPrefs.setCommonTop(context, n); furiganaMenu = false },
                                    )
                                }
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (doc.headings.size >= 2) DropdownMenuItem(text = { Text("Chapters…") }, onClick = {
                                menu = false; chapters = true
                            })
                            DropdownMenuItem(
                                text = { Text(if (mincho) "Font: 明朝 Mincho (tap for Gothic)" else "Font: ゴシック Gothic (tap for Mincho)") },
                                onClick = { mincho = !mincho; ReaderPrefs.setMincho(context, mincho) },
                            )
                            val gaps = listOf(0f to "compact", 0.15f to "normal", 0.45f to "loose")
                            val gapName = gaps.minBy { kotlin.math.abs(it.first - lineGap) }.second
                            DropdownMenuItem(
                                text = { Text("Line spacing: $gapName") },
                                onClick = {
                                    val i = gaps.indexOfFirst { it.second == gapName }
                                    lineGap = gaps[(i + 1) % gaps.size].first
                                    ReaderPrefs.setLineGap(context, lineGap)
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(if (colorWords) "Colour by difficulty: on" else "Colour by difficulty: off")
                                        Text(
                                            if (ranks.isEmpty() && allWordsReady) "Needs Word frequency (JPDB)"
                                            else "green, amber, orange, red: rarer and rarer",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                onClick = { colorWords = !colorWords; ReaderPrefs.setColorWords(context, colorWords) },
                            )
                            DropdownMenuItem(text = { Text("Larger text") }, enabled = fontSize < 36, onClick = {
                                fontSize += 2; ReaderPrefs.setFontSize(context, fontSize)
                            })
                            DropdownMenuItem(text = { Text("Smaller text") }, enabled = fontSize > 14, onClick = {
                                fontSize -= 2; ReaderPrefs.setFontSize(context, fontSize)
                            })
                            // A song's address is data for the app, not a page to open.
                            doc.url?.takeIf { !lyrics }?.let { url ->
                                if (!doc.book) DropdownMenuItem(text = { Text("Open page here (to sign in)") }, onClick = {
                                    menu = false; onOpenPage(url)
                                })
                                DropdownMenuItem(text = { Text("Open in browser") }, onClick = {
                                    menu = false
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                })
                            }
                        }
                    }
                },
            )
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } },
    ) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val total = blocks.size
            if (total > 1) {
                val progress by remember { androidx.compose.runtime.derivedStateOf {
                    val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    ((last + 1).toFloat() / total).coerceIn(0f, 1f)
                } }
                // Only for texts that scroll: a full bar on a short text looks like a divider.
                val scrolls by remember { androidx.compose.runtime.derivedStateOf {
                    listState.canScrollForward || listState.canScrollBackward
                } }
                if (scrolls) androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter),
                    drawStopIndicator = {},
                )
            }
            val panelHeight = maxHeight * 0.45f
            val density = LocalDensity.current
            val w = shownWords
            if (w == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = 0.dp,
                        bottom = if (selection != null) panelHeight + 24.dp else 48.dp,
                    ),
                ) {
                    itemsIndexed(w) { i, blockWords ->
                        val sel = selection
                        val range = if (sel != null && sel.block == i) {
                            sel.start until sel.start + (sel.result?.matchedLength ?: 1).coerceAtLeast(1)
                        } else null
                        val isTitle = hasTitle && i == 0
                        val isHeading = (if (hasTitle) i - 1 else i) in doc.headings
                        if (i == 0) ArticleHeader(doc)
                        val colors = if (!colorWords) emptyMap() else
                            words?.getOrNull(i).orEmpty().mapNotNull { wd -> difficultyColor(rankOf(wd))?.let { wd.start to it } }.toMap()
                        FuriganaParagraph(
                            words = blockWords ?: listOf(Word(0, blocks[i], listOf(japreader.core.furigana.Ruby(blocks[i], null)))),
                            wordColors = colors,
                            fontSize = if (isTitle) (fontSize * 1.25f).sp else if (isHeading) (fontSize * 1.15f).sp else fontSize.sp,
                            showFurigana = furiganaMode != ReaderPrefs.OFF,
                            highlight = range,
                            onTap = { index, y ->
                                val text = blocks[i]
                                if (!JapaneseText.hasJapanese(text[index].toString())) {
                                    selection = null
                                    return@FuriganaParagraph
                                }
                                selectTapped(i, index)
                                // Keep the tapped line above the panel.
                                val panelTop = with(density) { (maxHeight - panelHeight).toPx() + padding.calculateTopPadding().toPx() }
                                val margin = with(density) { 48.dp.toPx() }
                                if (y > panelTop - margin) scope.launch { listState.animateScrollBy(y - panelTop + margin * 2) }
                            },
                            mincho = mincho,
                            lineGap = lineGap,
                            // Paragraph gap in step with the text size (as TangoRisto did), so
                            // paragraphs stay apart at large sizes too.
                            modifier = Modifier.padding(horizontal = 20.dp).padding(
                                top = if (i == 0) 12.dp else if (isHeading) with(density) { (fontSize.sp * 1.2f).toDp() } else 0.dp,
                                bottom = with(density) { (fontSize.sp * if (isTitle) 0.9f else if (lyrics) 0.3f else 0.8f).toDp() },
                            ),
                        )
                        if (isTitle) androidx.compose.material3.HorizontalDivider(
                            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                        )
                    }
                    doc.next?.let { next ->
                        item {
                            androidx.compose.material3.Button(
                                onClick = { onNextChapter(next) },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            ) { Text("Next chapter") }
                        }
                    }
                    doc.url?.takeIf { !doc.book && !lyrics }?.let { url -> item { Box(Modifier.padding(horizontal = 20.dp)) { PartialStoryHint(doc, url, onOpenPage) } } }
                }
            }
            if (chapters) androidx.compose.material3.AlertDialog(
                onDismissRequest = { chapters = false },
                title = { Text("Chapters") },
                text = {
                    LazyColumn {
                        itemsIndexed(doc.headings) { _, p ->
                            // The heading, and the chapter's first words when the heading is only a number.
                            val heading = doc.paragraphs.getOrNull(p).orEmpty()
                            val first = doc.paragraphs.getOrNull(p + 1).orEmpty()
                            Text(
                                if (heading.length <= 3 && first.isNotEmpty()) "$heading　${first.take(14)}…" else heading,
                                fontSize = 18.sp,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    chapters = false
                                    scope.launch { listState.scrollToItem(if (hasTitle) p + 1 else p) }
                                }.padding(vertical = 12.dp),
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { chapters = false }) { Text("Close") } },
            )
            AnimatedVisibility(
                visible = selection != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    tonalElevation = 3.dp,
                    shadowElevation = 12.dp,
                    modifier = Modifier.fillMaxWidth().height(panelHeight),
                ) {
                    Column(Modifier.padding(start = 20.dp, end = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { step(-1) }) { Text("‹ Previous") }
                            TextButton(onClick = { step(1) }) { Text("Next ›") }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { selection = null }) { Icon(Icons.Filled.Close, "Close") }
                        }
                        LookupResults(panelResult, Modifier.padding(end = 12.dp), context = panelContext)
                    }
                }
            }
        }
    }
}

/** Above the title: the page's picture across the full width, then when and where it is from. */
@Composable
private fun ArticleHeader(doc: Doc) {
    doc.picture?.let {
        japreader.ui.NetImage(it, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
    }
    val host = doc.url?.let { Uri.parse(it).host?.removePrefix("www.") }
    val date = formatDate(doc.created)
    if (doc.picture != null || host != null) Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(date, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        host?.let {
            Text(it, fontSize = 13.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Under web articles: a way to open the page in the in-app browser, e.g. to sign in
 * to NHK ONE, which shows only the start of a story until you do.
 */
@Composable
private fun PartialStoryHint(doc: Doc, url: String, onOpenPage: (String) -> Unit) {
    val cut = NewsStore.isCut(doc)
    val nhk = isNhk(url)
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            when {
                cut && nhk -> "This is only the start of the story. NHK shows the full text after you sign in " +
                    "to NHK ONE. Open the page here, sign in once, then tap Read."
                cut -> "This may be only the start of the story. If the site needs you to sign in, " +
                    "open the page here, sign in, then tap Read."
                else -> "Text missing? Open the page here, then tap Read."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (cut) androidx.compose.material3.Button(onClick = { onOpenPage(url) }, modifier = Modifier.padding(top = 8.dp)) {
            Text("Open page here")
        } else TextButton(onClick = { onOpenPage(url) }) { Text("Open page here") }
    }
}
