package japreader.lookup

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import japreader.SavedWord
import japreader.WordList

/** Words saved with ★ in the popup, search or YomiPop. Long-press to remove one. */
@Composable
fun WordsScreen() {
    val words by WordList.words.collectAsState()
    var confirm by remember { mutableStateOf<SavedWord?>(null) }
    Column(Modifier.fillMaxSize()) {
        if (words.isEmpty()) {
            Text(
                "Tap ★ on a dictionary result to save the word, with the sentence you found it in. " +
                    "The share button at the top exports a tab-separated file (word, reading, meaning, " +
                    "sentence, source) that Anki can import (File → Import) or a spreadsheet can open.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(words, key = { _, w -> w.key }) { i, w ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = {}, onLongClick = { confirm = w })
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        buildAnnotatedString {
                            append(w.expression)
                            if (w.reading.isNotEmpty() && w.reading != w.expression) {
                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.secondary)) { append(" 【${w.reading}】") }
                            }
                        },
                        fontSize = 26.sp,
                    )
                    Text(w.meaning, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (w.sentence.isNotEmpty()) Text(
                        w.sentence,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
    confirm?.let { w ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Remove ${w.expression}?") },
            confirmButton = { TextButton(onClick = { WordList.delete(w); confirm = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
