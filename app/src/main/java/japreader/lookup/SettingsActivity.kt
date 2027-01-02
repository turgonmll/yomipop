package japreader.lookup

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import japreader.Engine
import japreader.LookupHistory
import japreader.ImportState
import japreader.core.dict.DictionaryInfo
import japreader.ui.AppTheme
import japreader.ui.LookupPanel

/** Dictionaries, settings (auto-popup), help and about; opened from the ☰ menu on YomiPop's main screen. */
class SettingsActivity : ComponentActivity() {
    /** Bumped on every resume, so permission status is re-read after visiting Android's settings. */
    private var resumes by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumes++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        val dictionaries by Engine.dictionaries.collectAsState()
                        var tab by rememberSaveable { mutableIntStateOf(intent.getIntExtra(EXTRA_TAB, TAB_DICTIONARIES)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                            // Tabs as wide as their words (scrolling if the text size makes them
                            // too wide), so a label never breaks over two lines ("Dictionarie / s").
                            androidx.compose.material3.ScrollableTabRow(
                                selectedTabIndex = tab, modifier = Modifier.weight(1f), edgePadding = 0.dp,
                            ) {
                                listOf("Dictionaries", "Settings", "Help", "About").forEachIndexed { i, title ->
                                    Tab(selected = tab == i, onClick = { tab = i },
                                        text = { Text(title, maxLines = 1, softWrap = false) })
                                }
                            }
                        }
                        when (tab) {
                            TAB_DICTIONARIES -> DictionariesScreen(dictionaries, ::displayName)
                            TAB_SETTINGS -> SettingsScreen(resumes)
                            TAB_HELP -> HelpScreen()
                            else -> AboutScreen()
                        }
                    }
                }
            }
        }
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "dictionary.zip"

    companion object {
        const val EXTRA_TAB = "japreader.TAB"
        const val TAB_DICTIONARIES = 0
        const val TAB_SETTINGS = 1
        const val TAB_HELP = 2
        const val TAB_ABOUT = 3
    }
}

/** Type or paste Japanese to look it up (Search, on YomiPop's main screen). */
@Composable
fun SearchScreen(words: androidx.compose.runtime.MutableState<String>) {
    var query by words
    Column(Modifier.fillMaxSize().padding(16.dp).imePadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Type or paste Japanese") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        if (query.isBlank()) RecentLookups(onPick = { query = it })
        else LookupPanel(query.trim(), Modifier.fillMaxWidth())
    }
}

/** What you looked up in the popup lately: tap one to look it up again. */
@Composable
private fun RecentLookups(onPick: (String) -> Unit) {
    val entries by LookupHistory.entries.collectAsState()
    if (entries.isEmpty()) {
        Text(
            "Words you look up from other apps (selection menu, Share, the tile or auto-popup) are listed here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Recent lookups", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { LookupHistory.clear() }) { Text("Clear") }
    }
    val zone = java.time.ZoneId.systemDefault()
    val fmt = java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm")
    androidx.compose.foundation.lazy.LazyColumn {
        items(entries.size) { i ->
            val e = entries[i]
            Row(
                Modifier.fillMaxWidth().clickable { onPick(e.text) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(e.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(java.time.Instant.ofEpochMilli(e.time).atZone(zone).format(fmt),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** One-tap downloads; [titlePrefix] matches the dictionary's own title once installed. */
private class Download(
    val name: String, val titlePrefix: String, val about: String, val url: String,
    val keepTerm: (japreader.core.dict.TermRow) -> Boolean = { true },
)

// Small ones first, so "Get standard dictionaries" gives kanji and frequency within a minute.
private val DOWNLOADS = listOf(
    Download(
        "Kanji (KANJIDIC)", "KANJIDIC",
        "Meaning, readings, school grade and stroke count for each kanji, shown under each result. 1 MB.",
        "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/KANJIDIC_english.zip",
    ),
    Download(
        "Word frequency (JPDB)", "JPDB",
        "Ranks results by how common a word is and shows the rank (#184). 6 MB.",
        "https://raw.githubusercontent.com/Kuuuube/yomitan-dictionaries/main/dictionaries/JPDB_v2.2_Frequency_Kana_2024-10-13.zip",
    ),
    Download(
        "Jitendex", "Jitendex",
        "English meanings with example sentences and notes. 39 MB download, about 200 MB " +
            "and 5–6 minutes to import.",
        "https://github.com/stephenmk/stephenmk.github.io/releases/latest/download/jitendex-yomitan.zip",
    ),
    // After Jitendex, so a name never comes before an ordinary word.
    Download(
        "Foreign names (JMnedict)", "JMnedict",
        "People, places and companies written in katakana (ゼレンスキー, ホンダ). 11 MB download; only the 79,000 katakana names are kept.",
        "https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/JMnedict.zip",
        japreader.core.dict.YomitanImporter::isKatakanaName,
    ),
)

@Composable
private fun DictionariesScreen(dictionaries: List<DictionaryInfo>, displayName: (Uri) -> String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val importState by Engine.importState.collectAsState()
    val queue by Engine.queue.collectAsState()
    val results by Engine.results.collectAsState()
    val running = queue.isNotEmpty()
    var confirmDelete by remember { mutableStateOf<DictionaryInfo?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Engine.importFromUri(uri, displayName(uri))
    }
    // The progress notification needs this on Android 13+; downloads work without it.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun get(downloads: List<Download>) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        for (d in downloads) Engine.importFromUrl(d.url, d.name, d.keepTerm)
    }
    fun installed(d: Download) = dictionaries.any { it.title.startsWith(d.titlePrefix) }
    val missing = DOWNLOADS.filter { !installed(it) && it.name !in queue }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(
            "Dictionaries in Yomitan format (.zip), the same files the Yomitan browser extension uses. " +
                "Results show dictionaries in this order.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (missing.isNotEmpty()) {
            Button(onClick = { get(missing) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text("Get standard dictionaries")
            }
            Text(
                missing.joinToString(", ") { it.name } + ". Downloads in the background: you can leave this screen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        for (d in DOWNLOADS) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.titleSmall)
                    Text(d.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                val label = when {
                    installed(d) -> "Installed"
                    d.name == (importState as? ImportState.Running)?.title -> "Getting…"
                    d.name in queue -> "Waiting"
                    else -> null
                }
                if (label != null) Text(label, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Button(onClick = { get(listOf(d)) }) { Text("Get") }
            }
        }
        OutlinedButton(
            enabled = !running,
            onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream")) },
            modifier = Modifier.padding(top = 4.dp),
        ) { Text("Import another .zip…") }

        val s = importState
        if (running && s is ImportState.Running) {
            Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("${s.title}: ${s.step}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    if (s.fraction != null) LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    val next = queue.drop(1)
                    Text(
                        (if (next.isEmpty()) "" else "Next: ${next.joinToString(", ")}. ") +
                            "You can leave this screen; progress shows in the notification.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        if (results.isNotEmpty()) StatusCard(results.joinToString("\n"))

        Spacer(Modifier.height(16.dp))
        if (dictionaries.isEmpty() && !running) {
            Text("No dictionaries yet.", style = MaterialTheme.typography.bodyLarge)
        }
        dictionaries.forEachIndexed { i, d ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.title, style = MaterialTheme.typography.titleMedium)
                            Text("%,d entries".format(d.termCount), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = d.enabled, onCheckedChange = { Engine.setEnabled(d.id, it) })
                    }
                    d.attribution?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                    Row {
                        TextButton(enabled = i > 0, onClick = { Engine.move(d.id, up = true) }) { Text("Up") }
                        TextButton(enabled = i < dictionaries.lastIndex, onClick = { Engine.move(d.id, up = false) }) { Text("Down") }
                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = !running, onClick = { confirmDelete = d }) { Text("Delete") }
                    }
                }
            }
        }
    }

    confirmDelete?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${d.title}?") },
            text = { Text("You can import it again later.") },
            confirmButton = { TextButton(onClick = { Engine.delete(d.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StatusCard(text: String) {
    Card(onClick = { Engine.clearImportState() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun HelpScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        HelpItem("From any app", "Select text, then choose \"Look up\" in the menu that appears (you may need ⋮ to see it).")
        HelpItem("Share", "Share text from any app and pick \"Look up\" for the popup, or \"Read in YomiPop\" to read it with furigana.")
        HelpItem(
            "Quick Settings tile",
            "Copy text, pull down the notification shade, tap \"Look up clipboard\". " +
                "To add the tile: pull down twice, tap the pencil (edit), drag \"Look up clipboard\" into your tiles.",
        )
        HelpItem(
            "Reading websites",
            "Web (top bar) → Browse the web, or + → Browse the web, opens DuckDuckGo; the list button has sites to read " +
                "(Aozora Bunko, folktales, Tadoku easy readers, Kakuyomu web novels, NHK News Web Easy, ITmedia NEWS). On any page, tap Read to read it with furigana; " +
                "Back returns you to the page. A Kakuyomu chapter ends with a Next chapter button. An Aozora story (its web page or its .zip download) opens as a book.",
        )
        HelpItem(
            "Books",
            "Books (top bar): Aozora stories you downloaded and easy stories that come with the app. " +
                "Web: pages and articles you saved. Texts: pasted text and .txt files. " +
                "News: news stories you saved (the news feed in ☰ → News keeps stories offline for a week by itself). " +
                "\"Continue reading\" takes you back to where you stopped; long-press a book to delete it. " +
                "Aozora stories show the author's own readings as furigana, and ⋮ → Chapters jumps to a chapter. " +
                "Each text shows a JLPT level and its share of N5–N4 words (from the JLPT word lists).",
        )
        HelpItem(
            "Lyrics",
            "☰ → Lyrics finds a song by title or artist, or the song playing in your music app (needs notification access, " +
                "which you turn on yourself). It opens with furigana; Save keeps it on the Lyrics page. " +
                "Title on: opens the song's title on Uta-Net or J-Lyric, as those sites show it.",
        )
        HelpItem("Auto-popup on copy", "Optional: copied Japanese opens the popup by itself. Set it up in Settings.")
        HelpItem(
            "In the popup",
            "Tap a word to look it up. Tap again inside the highlighted word for a part of it " +
                "(大統領 → 統領 → 統); once more starts over. Tap outside the card or press Back to close. " +
                "Long text gets a \"Read with furigana\" button that opens it in YomiPop.",
        )
        HelpItem(
            "Saving words",
            "Tap ★ on a result to save the word with its sentence. Words (☰ menu) lists them; its share button exports a " +
                "file Anki can import (File → Import, tab-separated: word, reading, meaning, sentence, source). " +
                "▶ next to a word says it aloud (the phone's text-to-speech). " +
                "Review (top of Words) shows them as flashcards; words you know come back after 1, 3, 7, 14, 30, then 90 days.",
        )
        HelpItem(
            "Better results",
            "In Dictionaries, Jitendex adds example sentences and notes, and Word frequency ranks results " +
                "by how common they are. It also lets YomiPop show furigana only on less common words. " +
                "Foreign names finds names in katakana.",
        )
    }
}

@Composable
internal fun HelpItem(title: String, body: String) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}
