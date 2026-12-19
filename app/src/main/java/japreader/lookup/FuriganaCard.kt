package japreader.lookup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import japreader.Engine
import japreader.LookupContext
import japreader.core.furigana.Word
import japreader.core.lookup.LookupResult
import japreader.core.text.JapaneseText
import japreader.reader.Doc
import japreader.reader.FuriganaParagraph
import japreader.reader.ReaderPrefs
import japreader.ui.LookupResults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Passages (more than a word or phrase) open as a furigana card; words open the dictionary popup. */
fun isPassage(text: String) =
    text.length > 15 || text.trim().dropLast(1).any { it in "。！？\n" }

/**
 * A copied or selected passage, readable in place: a card with furigana over the
 * app you are in. Tap a word for its meaning in a panel below; tap outside to close.
 */
@Composable
fun FuriganaCard(text: String, onClose: () -> Unit, onOpenReader: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val paragraphs = remember(text) { Doc.splitParagraphs(text) }
    val words by produceState<List<List<Word>>?>(null, paragraphs) {
        value = withContext(Dispatchers.Default) { paragraphs.map { Engine.furigana.words(it) } }
    }
    var furigana by rememberSaveable { mutableStateOf(true) }
    var block by remember(text) { mutableStateOf(-1) }
    var start by remember(text) { mutableStateOf(0) }
    var result by remember(text) { mutableStateOf<LookupResult?>(null) }
    val noTap = remember { MutableInteractionSource() }
    val mincho = remember { ReaderPrefs.mincho(context) }

    BoxWithConstraints(
        Modifier.fillMaxSize().clickable(noTap, indication = null) { onClose() },
    ) {
        val panelOpen = block >= 0
        val screenHeight = maxHeight
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                tonalElevation = 2.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .heightIn(max = if (panelOpen) screenHeight * 0.42f else screenHeight * 0.85f)
                    .clickable(noTap, indication = null) {},
            ) {
                Column {
                    Row(Modifier.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { furigana = !furigana }) { Text(if (furigana) "ふりがな ✓" else "ふりがな") }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onOpenReader) { Text("Open in YomiPop") }
                    }
                    val w = words
                    if (w == null) {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    } else {
                        LazyColumn(state = rememberLazyListState(), modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                            itemsIndexed(w) { i, blockWords ->
                                FuriganaParagraph(
                                    words = blockWords,
                                    fontSize = 22.sp,
                                    showFurigana = furigana,
                                    highlight = if (i == block) start until start + (result?.matchedLength ?: 1).coerceAtLeast(1) else null,
                                    mincho = mincho,
                                    onTap = { index, _ ->
                                        val para = paragraphs[i]
                                        if (!JapaneseText.hasJapanese(para[index].toString())) {
                                            block = -1
                                            return@FuriganaParagraph
                                        }
                                        // Tapping again inside the shown word narrows it (Lookup.lookupTap).
                                        val shown = result?.takeIf { block == i }?.let { start until start + it.matchedLength.coerceAtLeast(1) }
                                        block = i; start = index; result = null
                                        scope.launch {
                                            val (from, r) = Engine.lookupAt(para, index, blockWords.map { it.start }, shown)
                                            if (block == i && start == index) { start = from; result = r }
                                        }
                                    },
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (panelOpen) {
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    tonalElevation = 3.dp,
                    shadowElevation = 12.dp,
                    modifier = Modifier.fillMaxWidth().height(screenHeight * 0.48f).clickable(noTap, indication = null) {},
                ) {
                    Column(Modifier.padding(start = 18.dp, end = 6.dp)) {
                        Row {
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { block = -1 }) { Icon(Icons.Filled.Close, "Close") }
                        }
                        LookupResults(
                            result,
                            Modifier.padding(end = 12.dp),
                            context = LookupContext(paragraphs[block], start),
                        )
                    }
                }
            }
        }
    }
}
