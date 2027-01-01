package japreader.reader

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import japreader.Engine
import japreader.lookup.SearchScreen
import japreader.lookup.SettingsActivity
import japreader.lookup.WordsScreen
import japreader.ui.NetImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class Section(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

internal val SECTIONS = listOf(
    Section("Library", Icons.AutoMirrored.Outlined.List),
    Section("News", Icons.Outlined.DateRange),
    Section("Search", Icons.Outlined.Search),
    Section("Words", Icons.Outlined.Star),
    Section("Lyrics", Icons.Outlined.PlayArrow),
)

/**
 * The start screen: ☰ opens the sections, a large bold
 * title says where you are, lists are flat with hairline dividers.
 */
@Composable
internal fun HomeScreen(
    section: androidx.compose.runtime.MutableState<Int>, open: (Doc) -> Unit, openUrl: (String) -> Unit, paste: () -> Unit,
    browse: () -> Unit, openPage: (String) -> Unit, review: () -> Unit,
) {
    var tab by section
    // Library's shelves: 0 Books, 1 Web (saved pages), 2 Texts (pasted text, .txt files), 3 News (saved stories).
    var shelf by rememberSaveable { mutableStateOf(0) }
    var addMenu by remember { mutableStateOf(false) }
    var urlDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    // Index into News.SITES (0 NHK), and into News.nhkTabs (0 = All).
    var source by rememberSaveable { mutableStateOf(0) }
    var feedIndex by rememberSaveable { mutableStateOf(0) }
    var newsRefresh by remember { mutableStateOf(0) }
    var fileError by remember { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val doc = withContext(Dispatchers.IO) { runCatching { docFromFile(context, uri) } }
            doc.onSuccess { open(Library.save(it)) }.onFailure { fileError = it.message ?: it.toString() }
        }
    }
    fileError?.let {
        AlertDialog(
            onDismissRequest = { fileError = null },
            title = { Text("Couldn't open the file") },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { fileError = null }) { Text("OK") } },
        )
    }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    // Back from News, Search, Words or Lyrics returns to the library (the shelf you were on).
    BackHandler(enabled = !drawer.isOpen && tab != 0) { tab = 0 }
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(280.dp), drawerShape = RectangleShape) {
                // Scrolls when the screen is too low for every item (a phone held sideways).
                Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("YomiPop", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 28.dp, top = 28.dp, bottom = 16.dp))
                SECTIONS.forEachIndexed { i, s ->
                    NavigationDrawerItem(
                        label = { Text(s.title) },
                        icon = { Icon(s.icon, null) },
                        selected = tab == i,
                        onClick = { tab = i; scope.launch { drawer.close() } },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                NavigationDrawerItem(
                    label = { Text("Dictionaries & settings") },
                    icon = { Icon(Icons.Outlined.Settings, null) },
                    selected = false,
                    onClick = { scope.launch { drawer.close() }; openSettings(context, SettingsActivity.TAB_DICTIONARIES) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                NavigationDrawerItem(
                    label = { Text("Help") },
                    icon = { Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { Text("?", fontSize = 18.sp) } },
                    selected = false,
                    onClick = { scope.launch { drawer.close() }; openSettings(context, SettingsActivity.TAB_HELP) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                NavigationDrawerItem(
                    label = { Text("About") },
                    icon = { Icon(Icons.Outlined.Info, null) },
                    selected = false,
                    onClick = { scope.launch { drawer.close() }; openSettings(context, SettingsActivity.TAB_ABOUT) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                }
            }
        },
    ) {
        Scaffold(
            topBar = {
                Column(Modifier.statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
                        // The library's shelves as tabs next to ☰ (the user's wish 2026-12-20). News here is
                        // the stories you saved; the live feed (kept offline a week) is ☰ → News.
                        // The live feed has its sources there the same way.
                        when (tab) {
                            0 -> TopTabs(SHELVES, shelf, { shelf = it }, Modifier.weight(1f))
                            1 -> TopTabs(News.SITES.map { it.name }, source, { source = it }, Modifier.weight(1f))
                            else -> Spacer(Modifier.weight(1f))
                        }
                        when (tab) {
                            0 -> Box {
                                IconButton(onClick = { addMenu = true }) { Icon(Icons.Filled.Add, "Add a text") }
                                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                                    DropdownMenuItem(text = { Text("Paste text") }, onClick = { addMenu = false; paste() })
                                    DropdownMenuItem(text = { Text("Browse the web") }, onClick = { addMenu = false; browse() })
                                    DropdownMenuItem(text = { Text("Open web page") }, onClick = { addMenu = false; urlDialog = true })
                                    DropdownMenuItem(text = { Text("Open text file (.txt)") }, onClick = {
                                        addMenu = false
                                        filePicker.launch(arrayOf("text/plain"))
                                    })
                                }
                            }
                            1 -> IconButton(onClick = { newsRefresh++ }) { Icon(Icons.Filled.Refresh, "Refresh") }
                            3 -> {
                                val words by japreader.WordList.words.collectAsState()
                                val due = japreader.WordList.due(words).size
                                TextButton(enabled = words.isNotEmpty(), onClick = review) {
                                    Text(if (due > 0) "Review ($due)" else "Review")
                                }
                                IconButton(enabled = words.isNotEmpty(), onClick = {
                                    context.startActivity(japreader.WordList.exportIntent(context))
                                }) { Icon(Icons.Outlined.Share, "Export for Anki (TSV)") }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                val dictionaries by Engine.dictionaries.collectAsState()
                PageTitle(
                    when (tab) { 0 -> SHELVES[shelf]; 1 -> News.SITES[source].title; else -> SECTIONS[tab].title },
                    subtitle(tab, source, feedIndex, shelf),
                )
                if (dictionaries.isEmpty()) NoDictionaryBanner { openSettings(context, SettingsActivity.TAB_DICTIONARIES) }
                when (tab) {
                    0 -> LibraryList(open, shelf, browse, openNews = { tab = 1 })
                    1 -> androidx.compose.runtime.key(source) { // each source starts at its newest story
                        NewsList(if (source == 0) News.nhkTabs else News.SITES[source].feeds, if (source == 0) feedIndex else 0,
                            { feedIndex = it }, newsRefresh, openUrl)
                    }
                    2 -> SearchScreen()
                    3 -> WordsScreen()
                    else -> LyricsScreen(open, openPage)
                }
            }
        }
    }
    if (urlDialog) UrlDialog(onDismiss = { urlDialog = false }, onOpen = { urlDialog = false; openUrl(it) })
}

@Composable
private fun subtitle(tab: Int, source: Int, feedIndex: Int, shelf: Int): String = when (tab) {
    0 -> Library.docs.collectAsState().value.let { docs ->
        val n = docs.count { shelfOf(it) == shelf }
        when (shelf) {
            0 -> if (n == 0) "your books and easy reads" else "$n ${if (n == 1) "book" else "books"} · easy reads below"
            1 -> if (n == 0) "web pages and articles you save" else "$n saved · newest first"
            2 -> if (n == 0) "pasted text and .txt files" else "$n ${if (n == 1) "text" else "texts"} · newest first"
            else -> if (n == 0) "news stories you save" else "$n saved · newest first"
        }
    }
    // NewsStore keeps stories offline for a week; they are not in the library.
    1 -> (if (source != 0) "newest first" else News.nhkTabs[feedIndex.coerceIn(0, News.nhkTabs.lastIndex)].name + " · newest first") +
        NewsStore.saved.keys.count { News.SITES[source].isStory(it) }.let { if (it > 0) " · $it kept offline for a week" else "" }
    2 -> "dictionary search"
    3 -> japreader.WordList.words.collectAsState().value.size.let { if (it == 0) "saved with ★" else "$it saved with ★" }
    else -> Library.docs.collectAsState().value.count { shelfOf(it) == LYRICS_SHELF }.let { if (it == 0) "read along with your music" else "$it saved" }
}

/** Tabs next to ☰: plain words, the chosen one bold and underlined. */
@Composable
private fun TopTabs(names: List<String>, chosen: Int, onChoose: (Int) -> Unit, modifier: Modifier) {
    LazyRow(modifier, verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(names) { i, name ->
            Text(
                name,
                fontSize = 17.sp,
                fontWeight = if (i == chosen) FontWeight.Bold else FontWeight.Normal,
                textDecoration = if (i == chosen) androidx.compose.ui.text.style.TextDecoration.Underline else null,
                color = if (i == chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.clickable { onChoose(i) }.padding(horizontal = 10.dp, vertical = 12.dp),
            )
        }
    }
}

/** Page heading: big and bold, with a quiet grey line under it. */
@Composable
private fun PageTitle(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 10.dp)) {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)
        Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun openSettings(context: Context, tab: Int) =
    context.startActivity(Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, tab))

/** Lookups need a dictionary: shown until one is installed. */
@Composable
private fun NoDictionaryBanner(onGet: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(6.dp))
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("No dictionary yet: tapping words needs one.", style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f))
        TextButton(onClick = onGet) { Text("Get one") }
    }
}

/** A rounded 100 × 70 thumbnail. */
@Composable
private fun Thumbnail(url: String) {
    NetImage(url, Modifier.size(100.dp, 70.dp).clip(RoundedCornerShape(5.dp)), maxWidthPx = 400)
}

@Composable
internal fun ListDivider() = HorizontalDivider(
    Modifier.padding(horizontal = 12.dp),
    color = MaterialTheme.colorScheme.outlineVariant,
)

internal val SHELVES = listOf("Books", "Web", "Texts", "News")

/**
 * Which shelf a library text is on: 0 Books (Aozora stories, bundled or downloaded),
 * 1 Web (pages and articles you saved), 2 Texts (pasted text, .txt files, shared text),
 * 3 News (stories of [News.SITES] you saved; the feed's week-long offline copies are not in the library),
 * [LYRICS_SHELF] songs you saved, listed under ☰ → Lyrics instead.
 */
internal fun shelfOf(doc: Doc) = when {
    doc.url == null -> 2
    doc.book -> 0
    Lyrics.isLyrics(doc.url) -> LYRICS_SHELF
    News.siteOf(doc.url) != null -> 3
    else -> 1
}

/** Not one of [SHELVES]: saved songs are on the Lyrics page. */
internal const val LYRICS_SHELF = 4

internal fun isNhk(url: String) = Uri.parse(url).host.orEmpty().let { it.endsWith("nhk.or.jp") || it.endsWith("web.nhk") }

/** The library: one shelf ([SHELVES]); Books also lists the easy stories that come with the app. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryList(open: (Doc) -> Unit, shelf: Int, browse: () -> Unit, openNews: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val docs by Library.docs.collectAsState()
    val dictionaries by Engine.dictionaries.collectAsState()
    remember { Difficulty.load(context) }
    val scores by Difficulty.scores.collectAsState()
    var confirmDelete by remember { mutableStateOf<Doc?>(null) }
    val books = docs.filter { shelfOf(it) == 0 }
    val list = docs.filter { shelfOf(it) == shelf }
    val extra = BUNDLED_BOOKS.filter { b -> books.none { it.url == b.url } }
    var fetching by remember { mutableStateOf<String?>(null) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    // JLPT levels, one text at a time in the background.
    LaunchedEffect(shelf, list.size) {
        for (d in list) Difficulty.measure(context, Difficulty.key(d)) { d.paragraphs }
        if (shelf == 0) for (b in extra) if (b.download == null) Difficulty.measure(context, b.url) { loadBundled(context, b).paragraphs }
    }
    fun level(key: String) = scores[key]?.toString()
    // Story lengths, for the easy reads list.
    val bundledChars by androidx.compose.runtime.produceState(emptyMap<String, Int>(), shelf) {
        if (shelf == 0) value = withContext(Dispatchers.IO) {
            BUNDLED_BOOKS.filter { it.download == null }.associate { b -> b.id to loadBundled(context, b).paragraphs.sumOf { it.length } }
        }
    }
    Column {
        if (shelf != 0 && list.isEmpty()) {
            if (shelf == 1) TextButton(onClick = browse, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Browse the web") }
            if (shelf == 3) TextButton(onClick = openNews, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Today's news") }
            Hint(
                (when (shelf) {
                    1 -> "Nothing saved yet.\n\nBrowse the web and tap Read on a page, then tap Save."
                    3 -> "No saved stories yet.\n\nOpen today's news, read a story and tap Save to keep it here for good. " +
                        "The news feed keeps stories offline for a week by itself; those stay in the feed."
                    else -> "No texts yet.\n\nTap + to paste text or open a .txt file, or share text from another app to YomiPop " +
                        "and tap Save."
                }) +
                    "\n\nWhile reading: tap a word to look it up (tap again inside it for a part of it), " +
                    "ふりがな chooses which words get readings, ⋮ colours words by how rare they are, " +
                    "‹ › to step through words, ★ to save a word.",
            )
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (shelf == 1) item(key = "browse") {
                TextButton(onClick = browse, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Browse the web") }
            }
            if (shelf == 3) item(key = "feed") {
                TextButton(onClick = openNews, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Today's news") }
            }
            // The book or text you were reading, unless finished.
            val current = if (shelf == 0 || shelf == 2) list.filter { it.lastRead > 0 && (it.position > 0 || it.offset > 0f) && percentRead(it) <= 95 }.maxByOrNull { it.lastRead } else null
            if (current != null) item(key = "continue") {
                androidx.compose.material3.Card(
                    onClick = { open(current) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Continue reading", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(current.displayTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
                        Text(readLabel(current), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { percentRead(current) / 100f },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            drawStopIndicator = {},
                        )
                    }
                }
            }
            itemsIndexed(list, key = { _, d -> d.id }) { i, doc ->
                if (i > 0) ListDivider()
                DocRow(doc, extra = level(Difficulty.key(doc)), onLongClick = { confirmDelete = doc }, onClick = {
                    val bundled = BUNDLED_BOOKS.firstOrNull { it.url == doc.url && it.download == null }
                    if (bundled == null) open(doc) else scope.launch {
                        // A story that comes with the app: refresh its readings and chapters
                        // (they improve with app updates), keeping your place.
                        val fresh = withContext(Dispatchers.IO) { runCatching { loadBundled(context, bundled) }.getOrNull() }
                        open(if (fresh == null || fresh.paragraphs.size != doc.paragraphs.size) doc
                            else Library.save(doc.copy(ruby = fresh.ruby, headings = fresh.headings, site = fresh.site)))
                    }
                })
            }
            for (modern in listOf(false, true)) {
                val group = extra.filter { it.modern == modern }
                if (shelf != 0 || group.isEmpty()) continue
                item(key = if (modern) "modern" else "easy") {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = if (books.isEmpty()) 4.dp else 20.dp, bottom = 4.dp)) {
                        Text(if (modern) "Modern Japanese" else "Easy reads", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (modern) "Fiction from the last 50 years, shared on Aozora Bunko by its authors, who keep the copyright. " +
                                "Some are whole novels."
                            else "Short stories from Aozora Bunko (青空文庫), easiest first. More in the browser: " +
                                "Web → Browse the web → list button → Aozora Bunko; a story's .zip download opens here. " +
                                "N5–N1: the JLPT level that covers 90% of a story's kanji words; the share of N5–N4 " +
                                "words tells stories apart best.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(group, key = { _, b -> "aozora:" + b.id }) { i, b ->
                    if (i > 0) ListDivider()
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            if (fetching == null) scope.launch {
                                fetching = b.id; fetchError = null
                                val doc = withContext(Dispatchers.IO) { runCatching { loadBundled(context, b) } }
                                fetching = null
                                doc.onSuccess { open(Library.save(it)) }.onFailure {
                                    if (it is kotlinx.coroutines.CancellationException) throw it
                                    fetchError = b.id + "\n" + if (japreader.isOffline(it)) japreader.OFFLINE_MESSAGE
                                        else "Couldn't download it: ${it.message ?: it}"
                                }
                            }
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text("${b.title}　${b.author}", fontSize = 16.sp, lineHeight = 23.sp)
                        Text(listOfNotNull("Published ${b.published}", level(b.url), bundledChars[b.id]?.let { "%,d字".format(it) }, b.about,
                            if (b.download != null) "Downloads when you open it" else null).joinToString(" · "), fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        val status = if (fetching == b.id && b.download != null) "Downloading…"
                            else fetchError?.takeIf { it.startsWith(b.id + "\n") }?.substringAfter("\n")
                        if (status != null) Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
    confirmDelete?.let { doc ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete?") },
            text = { Text(doc.displayTitle, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton(onClick = { Library.delete(doc.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

/** "37% read", or "under 1% read" in a long book you have only just started. */
private fun readLabel(doc: Doc) = percentRead(doc).let { if (it == 0) "under 1% read" else "$it% read" }

/** How far into [doc] you are, 0–100. */
private fun percentRead(doc: Doc): Int {
    val total = doc.paragraphs.size + if (doc.title.isNotBlank()) 1 else 0
    return if (total > 1 && doc.position > 0) (doc.position * 100 / (total - 1)).coerceAtMost(100) else 0
}

/** One library entry: picture, title, where it is from, when, and how far you have read. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DocRow(doc: Doc, extra: String?, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        doc.picture?.let { Thumbnail(News.thumbnail(it)); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(doc.displayTitle, fontSize = 16.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val published = remember(doc.id, doc.url) { publishedLabel(doc) }
            val progress = if (doc.position > 0 || doc.offset > 0f) readLabel(doc) else null
            Text(
                listOfNotNull(doc.site, published, formatDate(doc.created), "%,d字".format(doc.paragraphs.sumOf { it.length }), progress, extra)
                    .joinToString(" · "),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** One source's news: [feeds] are its categories (one: no row of categories). */
@Composable
private fun NewsList(feeds: List<News.Feed>, feedIndex: Int, onFeed: (Int) -> Unit, refreshRequests: Int, openUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val feed = feeds[feedIndex.coerceIn(0, feeds.lastIndex)]
    var items by remember(feed) { mutableStateOf(News.cache[feed]) }
    var loading by remember(feed) { mutableStateOf(false) }
    var error by remember(feed) { mutableStateOf<String?>(null) }
    fun refresh() = scope.launch {
        loading = true; error = null
        try { items = News.fetch(feed) } catch (e: Exception) {
            error = if (japreader.isOffline(e)) japreader.OFFLINE_MESSAGE + " Connect and tap ↻ to load the news."
            else "Couldn't load the news: " + (e.message ?: e.toString())
        }
        loading = false
    }
    LaunchedEffect(feed) { if (items == null) refresh() }
    var seenRefresh by remember { mutableStateOf(refreshRequests) }
    LaunchedEffect(refreshRequests) { if (refreshRequests != seenRefresh) { seenRefresh = refreshRequests; refresh() } }

    Column {
        // Feeds as plain words: the chosen one bold and underlined.
        if (feeds.size > 1) LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(feeds) { i, f ->
                val chosen = i == feedIndex
                Column(
                    Modifier.clickable { onFeed(i) }.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        f.name,
                        fontSize = 15.sp,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                        color = if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(Modifier.padding(top = 4.dp).width(20.dp).height(2.dp)
                        .background(if (chosen) MaterialTheme.colorScheme.onSurface else androidx.compose.ui.graphics.Color.Transparent))
                }
            }
        }
        if (loading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        else Spacer(Modifier.height(2.dp))
        val list = items
        when {
            loading && list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null && list == null -> Hint(error!!)
            list != null -> LazyColumn(contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
                itemsIndexed(list, key = { _, it -> it.link }) { i, item ->
                    if (i > 0) ListDivider()
                    LaunchedEffect(item.link) { News.findPicture(item.link) }
                    val seen = item.link in News.visited
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .alpha(if (seen) 0.5f else 1f)
                            .clickable { News.markVisited(item.link); openUrl(item.link) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        val picture = News.pictures[item.link]
                        // Space is kept while the picture is still being looked up, so rows don't jump.
                        if (if (picture == null) News.siteOf(item.link)?.automatic != false else picture.isNotEmpty()) {
                            if (picture == null) Box(Modifier.size(100.dp, 70.dp).clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant))
                            else Thumbnail(News.thumbnail(picture))
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(Modifier.weight(1f).heightIn(min = 70.dp)) {
                            Text(item.title, fontSize = 16.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.weight(1f))
                            item.published?.let {
                                Text(
                                    ago(it),
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 5分前, 3時間前, 2日前: how long ago, the way Japanese news sites say it. */
private fun ago(time: java.time.ZonedDateTime): String {
    val minutes = java.time.Duration.between(time.toInstant(), Instant.now()).toMinutes().coerceAtLeast(0)
    return when {
        minutes < 1 -> "たった今"
        minutes < 60 -> "${minutes}分前"
        minutes < 24 * 60 -> "${minutes / 60}時間前"
        minutes < 7 * 24 * 60 -> "${minutes / (24 * 60)}日前"
        else -> time.withZoneSameInstant(ZoneId.systemDefault()).format(DATE)
    }
}

@Composable
internal fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

internal fun clipboardText(context: Context): String? {
    val cm = context.getSystemService(ClipboardManager::class.java)
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}

private val DATE = DateTimeFormatter.ofPattern("yyyy/M/d")
internal fun formatDate(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DATE)
