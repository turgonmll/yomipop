package japreader.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
)

/**
 * The start screen: ☰ opens the sections, a large bold
 * title says where you are, lists are flat with hairline dividers.
 */
@Composable
internal fun HomeScreen(
    section: androidx.compose.runtime.MutableState<Int>, open: (Doc) -> Unit, openUrl: (String) -> Unit, paste: () -> Unit,
) {
    var tab by section
    var addMenu by remember { mutableStateOf(false) }
    var urlDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    // Index into News.tabs (0 = All).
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
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(280.dp), drawerShape = RectangleShape) {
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
                    icon = { Icon(Icons.Outlined.Info, null) },
                    selected = false,
                    onClick = { scope.launch { drawer.close() }; openSettings(context, SettingsActivity.TAB_HELP) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                Column(Modifier.statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
                        Spacer(Modifier.weight(1f))
                        when (tab) {
                            0 -> Box {
                                IconButton(onClick = { addMenu = true }) { Icon(Icons.Filled.Add, "Add a text") }
                                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                                    DropdownMenuItem(text = { Text("Paste text") }, onClick = { addMenu = false; paste() })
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
                PageTitle(SECTIONS[tab].title, subtitle(tab, feedIndex))
                if (dictionaries.isEmpty()) NoDictionaryBanner { openSettings(context, SettingsActivity.TAB_DICTIONARIES) }
                when (tab) {
                    0 -> LibraryList(open)
                    1 -> NewsList(feedIndex, { feedIndex = it }, newsRefresh, openUrl)
                    2 -> SearchScreen()
                    else -> WordsScreen()
                }
            }
        }
    }
    if (urlDialog) UrlDialog(onDismiss = { urlDialog = false }, onOpen = { urlDialog = false; openUrl(it) })
}

@Composable
private fun subtitle(tab: Int, feedIndex: Int): String = when (tab) {
    0 -> Library.docs.collectAsState().value.size.let { if (it == 0) "your saved texts" else "$it saved · newest first" }
    1 -> "NHK · ${News.tabs[feedIndex].name} · newest first" +
        NewsStore.saved.size.let { if (it > 0) " · $it saved" else "" }
    2 -> "dictionary search"
    else -> japreader.WordList.words.collectAsState().value.size.let { if (it == 0) "saved with ★" else "$it saved with ★" }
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
private fun ListDivider() = HorizontalDivider(
    Modifier.padding(horizontal = 12.dp),
    color = MaterialTheme.colorScheme.outlineVariant,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryList(open: (Doc) -> Unit) {
    val docs by Library.docs.collectAsState()
    var confirmDelete by remember { mutableStateOf<Doc?>(null) }
    if (docs.isEmpty()) {
        Hint("Nothing saved yet.\n\nTap + to paste text, open a web page or a .txt file (Aozora Bunko works), " +
            "pick an article in News, or share a link or text from another app to YomiPop.\n\n" +
            "While reading: tap a word to look it up (tap again inside it for a part of it), " +
            "ふりがな chooses which words get readings, ⋮ colours words by how rare they are, " +
            "‹ › to step through words, ★ to save a word.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(docs, key = { _, d -> d.id }) { i, doc ->
            if (i > 0) ListDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = { open(doc) }, onLongClick = { confirmDelete = doc })
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                doc.picture?.let { Thumbnail(News.thumbnail(it)); Spacer(Modifier.width(12.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(doc.displayTitle, fontSize = 16.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val total = doc.paragraphs.size + if (doc.title.isNotBlank()) 1 else 0
                    val progress = if (total > 1 && doc.position > 0) " · ${(doc.position * 100 / (total - 1)).coerceAtMost(100)}%" else ""
                    Text(
                        listOfNotNull(doc.site, formatDate(doc.created)).joinToString(" · ") + progress,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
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

@Composable
private fun NewsList(feedIndex: Int, onFeed: (Int) -> Unit, refreshRequests: Int, openUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val feed = News.tabs[feedIndex.coerceIn(0, News.tabs.lastIndex)]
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
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(News.tabs) { i, f ->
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
                        if (picture == null || picture.isNotEmpty()) {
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
