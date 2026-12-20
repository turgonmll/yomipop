package japreader.lookup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import japreader.WordList

/**
 * Flashcards for the words saved with ★: the word and its sentence; tap to see the
 * reading and meaning, then say whether you knew it (see [WordList.reviewed]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(onBack: () -> Unit) {
    val words by WordList.words.collectAsState()
    // Fixed when the review starts, so a word you got right does not move the order.
    val start = remember { System.currentTimeMillis() }
    val due = WordList.due(words, start)
    var shown by rememberSaveable { mutableStateOf(false) }
    var done by rememberSaveable { mutableIntStateOf(0) }
    val word = due.firstOrNull()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (word == null) "Review" else "Review · ${due.size} left") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (word == null) {
                Spacer(Modifier.height(48.dp))
                Text(if (done > 0) "Done: $done reviewed." else "Nothing to review now.", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                val next = words.minOfOrNull { it.due }?.takeIf { it > start }
                Text(
                    when {
                        words.isEmpty() -> "Save words with ★ while reading; they show up here."
                        next != null -> "Next review: " + java.time.Instant.ofEpochMilli(next)
                            .atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm"))
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Spacer(Modifier.height(24.dp))
                OutlinedButton(onClick = onBack) { Text("Back to Words") }
                return@Column
            }
            Column(
                Modifier.fillMaxWidth().clickable { shown = true }.padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(word.expression, fontSize = 44.sp, textAlign = TextAlign.Center)
                val context = androidx.compose.ui.platform.LocalContext.current
                japreader.SpeechProblem()
                if (shown) androidx.compose.material3.TextButton(onClick = {
                    japreader.Speech.say(context, word.reading.ifEmpty { word.expression })
                }) { Text("▶ Say it") }
                if (word.sentence.isNotEmpty()) Text(
                    buildAnnotatedString {
                        val i = word.sentence.indexOf(word.expression)
                        append(word.sentence)
                        if (i >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), i, i + word.expression.length)
                    },
                    fontSize = 18.sp,
                    lineHeight = 28.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Spacer(Modifier.height(24.dp))
                if (shown) {
                    if (word.reading.isNotEmpty() && word.reading != word.expression) {
                        Text(word.reading, fontSize = 26.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text(word.meaning, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp))
                } else {
                    Text("Tap to see the reading and meaning", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (shown) Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(onClick = { WordList.reviewed(word, knew = false); shown = false; done++ }, modifier = Modifier.weight(1f)) {
                    Text("Didn't know")
                }
                Button(onClick = { WordList.reviewed(word, knew = true); shown = false; done++ }, modifier = Modifier.weight(1f)) {
                    Text("Knew it")
                }
            }
        }
    }
}
