package japreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import japreader.Engine
import japreader.core.dict.Glossary
import japreader.core.dict.KanjiRow
import japreader.core.lookup.TermResult
import japreader.core.text.JapaneseText

/**
 * The source text, with the looked-up word highlighted. Tapping a character
 * looks up from there (calls [onTap] with its index).
 */
@Composable
fun TappableText(
    text: String,
    highlightStart: Int,
    highlightLength: Int,
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val highlight = MaterialTheme.colorScheme.primary
    val annotated = buildAnnotatedString {
        val start = highlightStart.coerceIn(0, text.length)
        val end = (highlightStart + highlightLength).coerceIn(start, text.length)
        append(text.substring(0, start))
        withStyle(SpanStyle(color = highlight, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)) {
            append(text.substring(start, end))
        }
        append(text.substring(end))
    }
    Text(
        annotated,
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 30.sp),
        onTextLayout = { layout = it },
        modifier = modifier.pointerInput(text) {
            detectTapGestures { pos -> layout?.let { onTap(it.getOffsetForPosition(pos).coerceIn(0, text.length - 1)) } }
        },
    )
}

/** Tags not worth a chip: entry numbers and Jitendex's markers for common words/forms. */
private val HIDDEN_TAGS = setOf("★", "priority form", "forms")

/**
 * One headword: reading above the word, other spellings, conjugation chain,
 * then numbered senses with tags, an example sentence and notes.
 * Looking up kana (たべた, ありがとう) shows the kana form as the headword.
 */
@Composable
fun TermCard(
    result: TermResult,
    dictionaryTitles: Map<Long, String>,
    modifier: Modifier = Modifier,
    saved: Boolean = false,
    onToggleSave: (() -> Unit)? = null,
) {
    val kanaLookup = !JapaneseText.containsKanji(result.matchedText) && JapaneseText.containsKanji(result.expression) &&
        result.reading.isNotEmpty()
    val headword = if (kanaLookup) result.reading else result.expression
    val reading = if (kanaLookup) "" else result.reading.takeIf { it.isNotEmpty() && it != result.expression }.orEmpty()
    val others = buildList {
        if (kanaLookup) add(result.expression)
        for ((expr, read) in result.otherForms) {
            add(if (read.isEmpty() || read == result.reading || read == expr) expr else "$expr【$read】")
        }
    }.distinct().filter { it != headword }

    Column(modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                // 辛さ 【つらさ】: the reading beside the word, in red.
                Text(
                    buildAnnotatedString {
                        append(headword)
                        if (reading.isNotEmpty()) withStyle(SpanStyle(color = MaterialTheme.colorScheme.secondary)) { append(" 【$reading】") }
                    },
                    fontSize = 28.sp,
                    lineHeight = 36.sp,
                )
                val common = result.senses.any { "⭐" in it.row.termTags || "★" in it.row.definitionTags }
                if (common || result.frequencyRank != null) Row(Modifier.padding(top = 2.dp, bottom = 2.dp)) {
                    if (common) Badge("common")
                    result.frequencyRank?.let { Badge("#$it") }
                }
            }
            val context = androidx.compose.ui.platform.LocalContext.current
            IconButton(onClick = { japreader.Speech.say(context, result.reading.ifEmpty { result.expression }) }) {
                Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, contentDescription = "Say it",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
            }
            if (onToggleSave != null) {
                IconButton(onClick = onToggleSave) {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = if (saved) "Remove from saved words" else "Save word",
                        tint = if (saved) Color(0xFFE0A100) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    )
                }
            }
        }
        if (others.isNotEmpty()) {
            Text(
                "also " + others.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (result.inflections.isNotEmpty()) {
            Text(
                "« " + result.inflections.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        val showDictionary = result.senses.map { it.dictionaryId }.distinct().size > 1 || dictionaryTitles.size > 1
        var lastDict: Long? = null
        var number = 0
        for (record in result.senses) {
            if ("forms" in record.row.definitionTags) continue
            if (showDictionary && record.dictionaryId != lastDict) {
                Text(
                    dictionaryTitles[record.dictionaryId] ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                )
                lastDict = record.dictionaryId
                number = 0
            }
            val senses = remember(record.id) { Glossary.senses(record.row.glossaryJson) }
            val rowTags = record.row.definitionTags.filter { it.toIntOrNull() == null && it !in HIDDEN_TAGS }
            for (sense in senses) {
                number++
                SenseRow(number, (rowTags + sense.tags).filter { it !in HIDDEN_TAGS }.distinct(), sense)
            }
        }
        val kanji by produceState(emptyList<KanjiRow>(), result.expression) { value = Engine.kanji(result.expression) }
        if (kanji.isNotEmpty()) {
            Column(Modifier.padding(top = 8.dp)) {
                kanji.forEach { KanjiLine(it) }
            }
        }
    }
}

/** No word entry, but a kanji: its kanji-dictionary entry (or [emptyHint] without one). */
@Composable
fun KanjiOnly(kanji: String, emptyHint: String) {
    val rows by produceState<List<KanjiRow>?>(null, kanji) { value = Engine.kanji(kanji) }
    val found = rows ?: return
    if (found.isEmpty()) {
        Text(emptyHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    Column(Modifier.padding(vertical = 12.dp)) {
        Text("Kanji (no word entry)", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        found.forEach { KanjiLine(it) }
    }
}

/** One kanji, compactly: 食 eat, food · ショク ジキ · く.う た.べる · grade 2 · 9 strokes · #328. */
@Composable
private fun KanjiLine(k: KanjiRow) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(k.character, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.width(40.dp))
        Column {
            Text(k.meanings.take(5).joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            val readings = listOf(k.onyomi.joinToString(" "), k.kunyomi.joinToString(" ")).filter { it.isNotEmpty() }
            if (readings.isNotEmpty()) Text(
                readings.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
            val grade = k.stats["grade"]?.toIntOrNull()?.let {
                when (it) {
                    in 1..6 -> "grade $it"
                    8 -> "secondary school"
                    9, 10 -> "name kanji"
                    else -> null
                }
            }
            val info = listOfNotNull(grade, k.stats["strokes"]?.let { "$it strokes" }, k.stats["freq"]?.let { "#$it" })
            if (info.isNotEmpty()) Text(
                info.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SenseRow(number: Int, tags: List<String>, sense: Glossary.Sense) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Box(Modifier.padding(top = 3.dp, end = 10.dp).size(20.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.outline), contentAlignment = Alignment.Center) {
            Text("$number", fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.surface)
        }
        Column {
            if (tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { tags.forEach { Tag(it) } }
            }
            if (sense.glosses.isNotEmpty()) Text(sense.glosses.joinToString("; "), style = MaterialTheme.typography.bodyLarge)
            sense.examples.firstOrNull()?.let { ex ->
                Column(Modifier.padding(top = 4.dp, start = 2.dp)) {
                    Text(ex.japanese, style = MaterialTheme.typography.bodyMedium)
                    if (ex.english.isNotEmpty()) Text(
                        ex.english,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            for (note in sense.notes) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun Tag(name: String) {
    Text(
        name,
        style = MaterialTheme.typography.labelMedium,
        fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 4.dp, bottom = 2.dp),
    )
}

@Composable
private fun Badge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(end = 6.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
fun ResultsDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

/** Index of the first character worth looking up (skips spaces, quotes, Latin text). */
fun firstJapaneseIndex(text: String): Int =
    text.indexOfFirst { JapaneseText.isKana(it) || JapaneseText.isKanji(it) }.coerceAtLeast(0)
