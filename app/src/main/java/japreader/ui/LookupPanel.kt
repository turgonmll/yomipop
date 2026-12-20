package japreader.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import japreader.Engine
import japreader.LookupContext
import japreader.WordList
import japreader.core.lookup.LookupResult

/**
 * Source text on top (tap a character to look up from there), results below.
 * Used by the popup and by the search screen.
 */
@Composable
fun LookupPanel(text: String, modifier: Modifier = Modifier, emptyHint: String = "No dictionary match", source: String? = null) {
    val dictionaries by Engine.dictionaries.collectAsState()
    var index by remember(text) { mutableIntStateOf(firstJapaneseIndex(text)) }
    var result by remember(text) { mutableStateOf<LookupResult?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // A tap's own result (it may be narrower than a lookup from [index] would give).
    var narrowed by remember(text) { mutableStateOf<LookupResult?>(null) }

    LaunchedEffect(text, index, dictionaries) {
        narrowed?.let { result = it; narrowed = null; return@LaunchedEffect }
        result = null
        result = if (text.isBlank()) LookupResult(emptyList()) else Engine.lookup(text.substring(index))
    }

    Column(modifier) {
        if (text.isNotBlank()) {
            Box(Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState())) {
                TappableText(
                    text = text,
                    highlightStart = index,
                    highlightLength = result?.matchedLength ?: 0,
                    // The whole tapped word; tapping again inside it narrows it (Lookup.lookupTap).
                    onTap = { at ->
                        val shown = result?.let { index until index + it.matchedLength.coerceAtLeast(1) }
                        scope.launch {
                            val (start, r) = Engine.lookupAt(text, at, current = shown)
                            // Same start (narrowed from the right): no new lookup runs, so show it here.
                            if (start == index) result = r else { narrowed = r; index = start }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            ResultsDivider()
        }
        if (text.isNotBlank()) LookupResults(result, emptyHint = emptyHint, context = LookupContext(text, index, source))
    }
}

/** Dictionary results for one lookup: spinner while [result] is null, hints when empty. */
@Composable
fun LookupResults(
    result: LookupResult?,
    modifier: Modifier = Modifier,
    emptyHint: String = "No dictionary match",
    context: LookupContext? = null,
) {
    japreader.SpeechProblem()
    val dictionaries by Engine.dictionaries.collectAsState()
    val saved by WordList.words.collectAsState()
    val titles = dictionaries.associate { it.id to it.title }
    Column(modifier) {
        when {
            dictionaries.isEmpty() -> Hint("No dictionaries yet. In YomiPop, open ☰ → Dictionaries & settings to add one.")
            result == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            result.results.isEmpty() && result.kanji != null -> KanjiOnly(result.kanji!!, emptyHint)
            result.results.isEmpty() -> Hint(emptyHint)
            else -> LazyColumn {
                itemsIndexed(result.results, key = { _, t -> t.expression + "\u0000" + t.reading }) { i, term ->
                    if (i > 0) ResultsDivider()
                    TermCard(
                        term, titles,
                        saved = WordList.isSaved(saved, term),
                        onToggleSave = { WordList.toggle(term, context) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 16.dp),
    )
}
