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
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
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
import androidx.compose.ui.text.style.LineHeightStyle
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
    var prev: Word? = null
    for (w in words) {
        // Numbers and Latin words stay whole: the splitter can cut 20 into 2 | 0.
        val sameRun = prev != null && latinOrDigit(prev.text.last()) && w.text.isNotEmpty() && latinOrDigit(w.text.first())
        val gluePrev = out.isNotEmpty() && (glueNext || sameRun || w.text.all { it in NO_START })
        prev = w.takeIf { it.text.isNotEmpty() } ?: prev
        if (gluePrev) out.last().second += w.pieces else out += w.start to w.pieces.toMutableList()
        glueNext = w.text.isNotEmpty() && w.text.all { it in NO_END }
    }
    return out.map { Chunk(it.first, it.second) }
}

/** ASCII or full-width letters and digits, and the decimal point inside numbers. */
private fun latinOrDigit(c: Char) = c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z' || c in '０'..'９' ||
    c in 'Ａ'..'Ｚ' || c in 'ａ'..'ｚ' || c == '.' || c == '．' || c == ','

/**
 * One paragraph with readings over the kanji. Lines break only between words.
 * Tapping a character calls [onTap] with its index in the paragraph and its
 * on-screen y position (for scrolling it clear of the lookup panel).
 */
@Composable
fun FuriganaParagraph(
    words: List<Word>,
    /** Word start → its colour (difficulty); others use the normal text colour. */
    wordColors: Map<Int, Color> = emptyMap(),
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
    // Which word each piece belongs to, to colour it with its word.
    val pieceWord = remember(words) {
        HashMap<Int, Int>().apply { for (w in words) { var o = w.start; for (p in w.pieces) { put(o, w.start); o += p.text.length } } }
    }
    // Line height without the extra padding above and below the letters (Trim.Both), so
    // the reading sits right on its kanji, as in Kata and printed books; the space
    // between lines comes only from [lineGap].
    val tight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
    val base = MaterialTheme.typography.bodyLarge.copy(
        fontSize = fontSize, lineHeight = 1.3.em, lineHeightStyle = tight,
        // With the Japanese locale from the theme, Serif picks the phone's Japanese Mincho (Noto Serif CJK).
        fontFamily = if (mincho) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily,
    )
    // Half the text's real size. Not fontSize * 0.5: Android 14+ scales large text less
    // than small text when the phone's text size is raised, which made readings wider
    // than half and spread the words they sit on (seen at 1.5× text size).
    val rubySize = with(LocalDensity.current) { (fontSize.toPx() * RUBY_SIZE).toSp() }
    val ruby = base.copy(
        fontSize = rubySize, lineHeight = 1.15.em, lineHeightStyle = tight,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
    )
    val mark = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
    val gap = with(LocalDensity.current) { (fontSize * lineGap).toDp() }
    val sizePx = with(LocalDensity.current) { fontSize.toPx() }
    FlowRow(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (u in units) key(u.start) {
            Row {
                var offset = u.start
                for (p in u.pieces) {
                    val pStart = offset
                    offset += p.text.length
                    val color = pieceWord[pStart]?.let { wordColors[it] }
                    Piece(p, pStart, if (color != null) base.copy(color = color) else base, ruby, sizePx, showFurigana, highlight, mark, onTap)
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
    /** The text size in pixels: row heights and baselines are set from it, not from the font. */
    sizePx: Float,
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
                // Always present so every piece has the same height. With no reading, an
                // invisible kana stands in: a blank space comes from the Latin font, whose
                // height can differ from the Japanese one (seen with Xiaomi's fonts at 1.5×
                // text size), which made words without readings sit higher.
                Text(
                    piece.reading ?: "あ",
                    style = if (piece.reading == null) ruby.copy(color = Color.Transparent) else ruby,
                    maxLines = 1, softWrap = false,
                )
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
        val rubyWidth = if (piece.reading == null) 0 else ((r?.width ?: 0) * scale).toInt()
        val width = maxOf(b.width, rubyWidth)
        // Fixed rows from the text size, with every piece on the same baselines. The
        // heights fonts report vary a lot between phones (Xiaomi's are very tall), which
        // spread the lines and floated the readings away from their kanji.
        // Compact, like Kata (the user's choice 2026-12-19, tested on two phones).
        val rubyRow = if (r == null) 0 else (sizePx * RUBY_SIZE * 1.1f).toInt()
        val textRow = (sizePx * 1.2f).toInt()
        val rubyBaseline = (rubyRow * 0.85f).toInt()
        val textBaseline = rubyRow + (sizePx * 0.98f).toInt()
        fun Placeable.baseline() = this[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: (height * 0.8f).toInt()
        layout(width, rubyRow + textRow) {
            r?.placeWithLayer((width - r.width) / 2, rubyBaseline - r.baseline()) { scaleX = scale }
            b.place((width - b.width) / 2, textBaseline - b.baseline())
        }
    }
}

private const val MIN_RUBY_SCALE = 0.7f
/** Readings at half the text size. */
private const val RUBY_SIZE = 0.5f

private fun highlighted(text: String, start: Int, range: IntRange?, color: Color): AnnotatedString {
    if (range == null || range.last < start || range.first >= start + text.length) return AnnotatedString(text)
    val from = (range.first - start).coerceAtLeast(0)
    val to = (range.last - start + 1).coerceAtMost(text.length)
    // The word being looked up in bold (as TangoRisto did) with a light tint behind it.
    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, background = color.copy(alpha = color.alpha * 0.45f)), from, to)
    }
}

