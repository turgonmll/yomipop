package japreader.reader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import japreader.core.furigana.Ruby
import japreader.core.furigana.Word

/** Words kept on one line: a word plus any punctuation glued to it (no line may start with 。 or end with 「). */
private class Chunk(val start: Int, val pieces: List<Ruby>)

private const val NO_START = "、。，．,.!?！？)）」』】〕〉》｝]・ー…‥ゃゅょっぁぃぅぇぉャュョッァィゥェォ"
private const val NO_END = "(（「『【〔〈《｛["

private fun units(words: List<Word>): List<Chunk> {
    val out = ArrayList<Pair<Int, MutableList<Ruby>>>()
    var glueNext = false
    for (w in words) {
        val gluePrev = out.isNotEmpty() && (glueNext || w.text.all { it in NO_START })
        if (gluePrev) out.last().second += w.pieces else out += w.start to w.pieces.toMutableList()
        glueNext = w.text.isNotEmpty() && w.text.all { it in NO_END }
    }
    return out.map { Chunk(it.first, it.second) }
}

/**
 * One paragraph with readings over the kanji. Lines break only between words.
 * Tapping a character calls [onTap] with its index in the paragraph and its
 * on-screen y position (for scrolling it clear of the lookup panel).
 */
@Composable
fun FuriganaParagraph(
    words: List<Word>,
    fontSize: TextUnit,
    showFurigana: Boolean,
    highlight: IntRange?,
    onTap: (index: Int, y: Float) -> Unit,
    modifier: Modifier = Modifier,
    mincho: Boolean = false,
    /** Extra space between lines, as a fraction of the text size. */
    lineGap: Float = 0.15f,
) {
    val units = remember(words) { units(words) }
    val base = MaterialTheme.typography.bodyLarge.copy(
        fontSize = fontSize, lineHeight = 1.3.em,
        // With the Japanese locale from the theme, Serif picks the phone's Japanese Mincho (Noto Serif CJK).
        fontFamily = if (mincho) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily,
    )
    val ruby = base.copy(
        fontSize = fontSize * 0.5, lineHeight = 1.15.em,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val mark = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
    val gap = with(LocalDensity.current) { (fontSize * lineGap).toDp() }
    FlowRow(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (u in units) key(u.start) {
            Row {
                var offset = u.start
                for (p in u.pieces) {
                    val pStart = offset
                    offset += p.text.length
                    Piece(p, pStart, base, ruby, showFurigana, highlight, mark, onTap)
                }
            }
        }
    }
}

@Composable
private fun Piece(
    piece: Ruby,
    start: Int,
    base: TextStyle,
    ruby: TextStyle,
    showFurigana: Boolean,
    highlight: IntRange?,
    mark: Color,
    onTap: (Int, Float) -> Unit,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // The tap handler below lives as long as the word; this keeps it calling the latest onTap.
    val currentOnTap by androidx.compose.runtime.rememberUpdatedState(onTap)
    Layout(
        content = {
            if (showFurigana) {
                // Always present (blank when no reading) so every line has the same height.
                Text(piece.reading ?: " ", style = ruby, maxLines = 1, softWrap = false)
            }
            Text(
                highlighted(piece.text, start, highlight, mark),
                style = base,
                maxLines = 1,
                softWrap = false,
                onTextLayout = { layout = it },
                modifier = Modifier
                    .onGloballyPositioned { coords = it }
                    .pointerInput(start, piece.text) {
                        detectTapGestures { pos ->
                            val i = layout?.getOffsetForPosition(pos)?.coerceIn(0, piece.text.length - 1) ?: 0
                            val y = coords?.positionInRoot()?.y ?: 0f
                            currentOnTap(start + i, y + pos.y)
                        }
                    },
            )
        },
    ) { measurables, _ ->
        val loose = Constraints()
        val placeables = measurables.map { it.measure(loose) }
        val b = placeables.last()
        val r = placeables.takeIf { it.size == 2 }?.first()
        // A reading wider than its kanji is squeezed (down to 70%) to fit over them, as in
        // printed books, so neighbouring readings never collide; only beyond that does it
        // widen the word.
        val scale = if (r == null || r.width <= b.width) 1f else maxOf(MIN_RUBY_SCALE, b.width.toFloat() / r.width)
        val rubyWidth = ((r?.width ?: 0) * scale).toInt()
        val width = maxOf(b.width, rubyWidth)
        val height = (r?.height ?: 0) + b.height
        layout(width, height) {
            r?.placeWithLayer((width - r.width) / 2, 0) { scaleX = scale }
            b.place((width - b.width) / 2, r?.height ?: 0)
        }
    }
}

private const val MIN_RUBY_SCALE = 0.7f

private fun highlighted(text: String, start: Int, range: IntRange?, color: Color): AnnotatedString {
    if (range == null || range.last < start || range.first >= start + text.length) return AnnotatedString(text)
    val from = (range.first - start).coerceAtLeast(0)
    val to = (range.last - start + 1).coerceAtMost(text.length)
    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(background = color), from, to)
    }
}

