package japreader.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** ☰ → Lyrics: find a song by name or by what is playing; the songs you saved are listed until you search. */
@Composable
internal fun LyricsScreen(open: (Doc) -> Unit, openPage: (String) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val docs by Library.docs.collectAsState()
    val saved = docs.filter { shelfOf(it) == LYRICS_SHELF }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var askAccess by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Doc?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun find(search: suspend () -> List<Lyrics.Song>) {
        focus.clearFocus()
        job?.cancel()
        message = null; Lyrics.results = null; loading = true
        job = scope.launch {
            try {
                val found = search()
                Lyrics.results = found
                if (found.isEmpty()) message = "No lyrics found on LRCLIB. Try only the title, one of the sites above, or the artist's name written another way " +
                    "(あいみょん, aimyon)."
            } catch (e: CancellationException) {
                throw e // a newer search took over
            } catch (e: Exception) {
                message = if (japreader.isOffline(e)) japreader.OFFLINE_MESSAGE + " Songs you saved still open."
                else "Couldn't search: " + (e.message ?: e.toString())
            }
            loading = false
        }
    }
    fun playing() {
        if (!NowPlaying.allowed(context)) { askAccess = true; return }
        val track = runCatching { NowPlaying.track(context) }.getOrNull()
        if (track == null) {
            job?.cancel(); loading = false; Lyrics.results = null
            message = "No song found. Start one in your music app, then come back and tap again."
            return
        }
        Lyrics.setPlaying(track)
        find { Lyrics.search(track) }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            value = Lyrics.query,
            onValueChange = { Lyrics.query = it },
            placeholder = { Text("Song title or artist") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                Lyrics.query.trim().takeIf { it.isNotEmpty() }?.let { words -> find { Lyrics.search(words) } }
            }),
            trailingIcon = {
                if (Lyrics.query.isNotEmpty()) IconButton(onClick = {
                    job?.cancel(); loading = false; message = null; Lyrics.query = ""; Lyrics.results = null
                }) { Icon(Icons.Filled.Close, "Clear") }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        TextButton(onClick = ::playing, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.Outlined.PlayArrow, null)
            Text("Song playing now", Modifier.padding(start = 6.dp))
        }
        if (Lyrics.query.isNotBlank()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Title on:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (site in Lyrics.SITES) TextButton(onClick = { focus.clearFocus(); openPage(site.searchUrl(Lyrics.siteWords())) }) {
                Text(site.name, textDecoration = TextDecoration.Underline)
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        val results = Lyrics.results
        when {
            message != null -> Hint(message!!)
            loading -> {}
            results != null -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(results, key = { it.id }) { song ->
                    ListDivider()
                    Column(Modifier.fillMaxWidth().clickable { open(saved.firstOrNull { it.url == Lyrics.toDoc(song).url } ?: Lyrics.toDoc(song)) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(song.title, fontSize = 16.sp, lineHeight = 23.sp, maxLines = 2)
                        Text(
                            listOfNotNull(song.artist, song.seconds.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60, it % 60) },
                                "no Japanese text".takeIf { !song.japanese }).joinToString(" · "),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            saved.isEmpty() -> Hint("Search for a song to read its lyrics with furigana; tap a word to look it up. " +
                "Tap Save on a song to keep it here, also without a connection.\n\n" +
                "Lyrics come from LRCLIB, where users add them, so some have mistakes or are missing. " +
                "Your search words are sent there. After typing a title you can also open it on Uta-Net or J-Lyric.")
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(saved, key = { it.id }) { doc ->
                    ListDivider()
                    DocRow(doc, extra = null, onClick = { open(doc) }, onLongClick = { confirmDelete = doc })
                }
            }
        }
    }
    if (askAccess) AlertDialog(
        onDismissRequest = { askAccess = false },
        title = { Text("Allow notification access?") },
        text = {
            Text("Android lets an app see what is playing only with notification access. It is a broad permission, " +
                "but YomiPop uses it only when you tap this button, and never reads your notifications. " +
                "The song's title and artist are sent to LRCLIB to find the lyrics.\n\n" +
                "Turn on YomiPop on the next screen, come back and tap the button again. If the switch is greyed out: " +
                "Android's Settings → Apps → YomiPop → ⋮ → Allow restricted settings.")
        },
        confirmButton = { TextButton(onClick = { askAccess = false; NowPlaying.openSettings(context) }) { Text("Open settings") } },
        dismissButton = { TextButton(onClick = { askAccess = false }) { Text("Not now") } },
    )
    confirmDelete?.let { doc ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete?") },
            text = { Text(doc.displayTitle) },
            confirmButton = { TextButton(onClick = { Library.delete(doc.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}
