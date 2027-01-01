package japreader.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasteScreen(draft: Screen.Paste, onBack: () -> Unit, onRead: (Doc) -> Unit) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf(draft.title) }
    var text by rememberSaveable { mutableStateOf(draft.text) }
    androidx.compose.runtime.SideEffect { draft.title = title; draft.text = text }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Paste text") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    TextButton(enabled = text.isNotBlank(), onClick = { onRead(Doc.fromText(text, title)) }) { Text("Read") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp).imePadding()) {
            OutlinedTextField(title, { title = it }, label = { Text("Title (optional)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { clipboardText(context)?.let { text = it } }) { Text("Paste from clipboard") }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(text, { text = it }, label = { Text("Japanese text") },
                modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoadScreen(url: String, onBack: () -> Unit, onLoaded: (Doc) -> Unit, onNeedsYou: (String) -> Unit) {
    val context = LocalContext.current
    var failed by remember(url) { mutableStateOf<String?>(null) }
    // A news story saved in the last week (NewsStore) opens at once, without the network.
    var checkedSaved by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) {
        NewsStore.story(url)?.let { onLoaded(it); return@LaunchedEffect }
        checkedSaved = true
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (failed == null) "Opening…" else "Couldn't open") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val error = failed
            if (error == null) {
                if (checkedSaved) ArticleLoader(url, onLoaded = { doc ->
                    if (News.cache.values.any { list -> list.any { it.link == url } }) {
                        NewsStore.put(url, doc)
                        doc.picture?.let { News.pictureFound(url, it) } // for the list (GIGAZINE's are not looked up)
                    }
                    onLoaded(doc)
                }, onFailed = { failed = it }, onNeedsYou = onNeedsYou)
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
            } else {
                Text(error, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) {
                    Text("Open in browser")
                }
                Spacer(Modifier.height(16.dp))
            }
            Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun UrlDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var url by remember { mutableStateOf(clipboardText(context)?.let(::findUrl).orEmpty()) }
    val valid = URL_RE.matches(url.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open web page") },
        text = {
            OutlinedTextField(url, { url = it }, label = { Text("Address (https://…)") }, singleLine = true)
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onOpen(url.trim()) }) { Text("Open") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
