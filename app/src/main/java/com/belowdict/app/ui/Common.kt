package com.belowdict.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.belowdict.app.App
import com.belowdict.app.data.FuriSeg
import com.belowdict.app.data.Kana

/** A box button in the style of the mock-ups (flat, bordered). */
@Composable
fun BoxButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    fontSize: TextUnit = 16.sp,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val bg = if (selected) currentExtra.selected else c.surface
    val border = if (selected) c.secondary else currentExtra.border
    Box(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(4.dp))
            .combinedClickableCompat(enabled, onClick, onLongClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = fontSize, color = if (!enabled) currentExtra.dim else if (selected) Color.White else c.onSurface, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(enabled: Boolean = true, onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier =
    this.combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)

@Composable
fun Tag(text: String, color: Color) {
    Box(
        Modifier.padding(end = 4.dp, bottom = 3.dp).clip(RoundedCornerShape(3.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp)
    ) { Text(text, fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.SemiBold) }
}

/** Word with furigana above each kanji run (like Jisho's headword). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FuriganaText(segments: List<FuriSeg>, fontSize: TextUnit = 24.sp, showFurigana: Boolean = true, color: Color = MaterialTheme.colorScheme.onSurface) {
    FlowRow(verticalArrangement = Arrangement.Bottom) {
        for (seg in segments) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (showFurigana) Text(
                    if (seg.ruby.isEmpty() || seg.ruby == seg.text) " " else seg.ruby,
                    fontSize = fontSize * 0.45f, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, lineHeight = fontSize * 0.5f
                )
                Text(seg.text, fontSize = fontSize, color = color, lineHeight = fontSize * 1.1f)
            }
        }
    }
}

/** Japanese sentence with [highlight] marked in the accent colour. */
@Composable
fun HighlightedText(text: String, highlight: String?, fontSize: TextUnit = 16.sp, color: Color = MaterialTheme.colorScheme.onSurface) {
    val accent = MaterialTheme.colorScheme.secondary
    val s = buildAnnotatedString {
        if (highlight.isNullOrEmpty() || !text.contains(highlight)) { append(text); return@buildAnnotatedString }
        var i = 0
        while (true) {
            val j = text.indexOf(highlight, i)
            if (j < 0) { append(text.substring(i)); break }
            append(text.substring(i, j))
            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(highlight) }
            i = j + highlight.length
        }
    }
    Text(s, fontSize = fontSize, color = color)
}

@Composable
fun SectionHeader(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        if (trailing != null) Text("  $trailing", fontSize = 12.sp, color = currentExtra.dim)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(currentExtra.border))
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier, color = currentExtra.panel, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, currentExtra.border)) { content() }
}

// -------------------------------------------------------------------------------------------------
// Handwriting pad (stroke order free) shared by the dictionary and the kanji tab
// -------------------------------------------------------------------------------------------------
class PadState {
    val strokes = mutableStateListOf<List<Offset>>()
    val times = mutableStateListOf<List<Long>>()
    val current = mutableStateListOf<Offset>()
    val currentT = mutableStateListOf<Long>()
    var width = 1f
    var height = 1f
    var version = androidx.compose.runtime.mutableStateOf(0)
    val candidates = mutableStateListOf<String>()

    fun undo() { if (strokes.isNotEmpty()) { strokes.removeAt(strokes.lastIndex); times.removeAt(times.lastIndex); version.value++ } }
    fun clear() { strokes.clear(); times.clear(); candidates.clear(); version.value++ }
}

@Composable
fun DrawPad(state: PadState, modifier: Modifier = Modifier, hint: String) {
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = currentExtra.dim
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.background).border(1.dp, currentExtra.border, RoundedCornerShape(4.dp))) {
        if (state.strokes.isEmpty() && state.current.isEmpty()) Text(hint, Modifier.align(Alignment.Center).padding(8.dp), color = dim, fontSize = 12.sp, textAlign = TextAlign.Center)
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { o -> state.current.clear(); state.currentT.clear(); state.current.add(o); state.currentT.add(System.currentTimeMillis()) },
                    onDrag = { change, _ -> state.current.add(change.position); state.currentT.add(System.currentTimeMillis()) },
                    onDragEnd = {
                        if (state.current.size >= 1) { state.strokes.add(state.current.toList()); state.times.add(state.currentT.toList()) }
                        state.current.clear(); state.currentT.clear(); state.version.value++
                    },
                    onDragCancel = { state.current.clear(); state.currentT.clear() }
                )
            }
        ) {
            state.width = size.width; state.height = size.height
            // guide cross
            drawLine(dim.copy(alpha = 0.25f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1f)
            drawLine(dim.copy(alpha = 0.25f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1f)
            val st = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            for (s in state.strokes + listOf(state.current.toList())) {
                if (s.isEmpty()) continue
                if (s.size == 1) { drawCircle(ink, 3.dp.toPx(), s[0]); continue }
                val p = Path().apply { moveTo(s[0].x, s[0].y); for (i in 1 until s.size) lineTo(s[i].x, s[i].y) }
                drawPath(p, ink, style = st)
            }
        }
    }
}

/** Stroke order frames (from KanjiVG templates). */
@Composable
fun StrokeOrder(c: String, modifier: Modifier = Modifier) {
    val tpl = remember(c) { App.hw?.templateFor(c) } ?: return
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.secondary
    val dim = currentExtra.dim
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(modifier) {
        for (n in 1..tpl.size) {
            Canvas(Modifier.padding(2.dp).size(46.dp).border(1.dp, currentExtra.border).background(MaterialTheme.colorScheme.background)) {
                val w = size.width
                drawLine(dim.copy(alpha = 0.2f), Offset(w / 2, 0f), Offset(w / 2, w), 1f)
                drawLine(dim.copy(alpha = 0.2f), Offset(0f, w / 2), Offset(w, w / 2), 1f)
                for (i in 0 until n) {
                    val pts = tpl[i]
                    val path = Path().apply {
                        moveTo(pts[0] * w, pts[1] * w)
                        var k = 2
                        while (k < pts.size) { lineTo(pts[k] * w, pts[k + 1] * w); k += 2 }
                    }
                    drawPath(path, if (i == n - 1) accent else ink, style = Stroke(width = if (i == n - 1) 3.dp.toPx() else 2.dp.toPx(), cap = StrokeCap.Round))
                    if (i == n - 1) drawCircle(accent, 2.5.dp.toPx(), Offset(pts[0] * w, pts[1] * w))
                }
            }
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Text(text, color = currentExtra.dim, textAlign = TextAlign.Center) }
}

fun romajiOf(kana: String): String = Kana.toRomaji(kana)

@Composable
fun Spacer4() = Spacer(Modifier.size(4.dp))

@Composable
fun ChoiceRow(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((value, label) in options) BoxButton(label, selected = value == selected, fontSize = 13.sp) { onSelect(value) }
    }
}

val ListBottomPadding = PaddingValues(bottom = 64.dp)


/** Minimal Markdown (headings, **bold**, `code`, bullets) for AI answers. */
private val MD_HEADING = Regex("""^\s{0,3}#{1,6}\s+""")
private val MD_BULLET = Regex("""^(\s*)[*-]\s+""")
private val MD_INLINE = Regex("""\*\*(.+?)\*\*|`([^`]+)`|\*([^*\s](?:[^*]*?[^*\s])?)\*""")
/** LaTeX bits small models like to emit ($\rightarrow$ etc.). */
private val LATEX = listOf(
    Regex("""\$?\\(?:rightarrow|to|Rightarrow|longrightarrow)\$?""") to "→",
    Regex("""\$?\\(?:leftarrow|Leftarrow)\$?""") to "←",
    Regex("""\$?\\times\$?""") to "×",
    Regex("""\$?\\approx\$?""") to "≈",
)

fun markdown(raw: String, accent: Color): androidx.compose.ui.text.AnnotatedString = buildAnnotatedString {
    var text = raw
    for ((re, rep) in LATEX) text = re.replace(text, rep)
    val lines = text.split('\n')
    lines.forEachIndexed { li, raw ->
        var line = raw
        var heading = false
        MD_HEADING.find(line)?.let { line = line.substring(it.range.last + 1); heading = true }
        MD_BULLET.find(line)?.let { line = it.groupValues[1] + "• " + line.substring(it.range.last + 1) }
        if (heading) pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent))
        var i = 0
        for (m in MD_INLINE.findAll(line)) {
            append(line.substring(i, m.range.first))
            when {
                m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
                m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(color = accent)) { append(m.groupValues[2]) }
                else -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) { append(m.groupValues[3]) }
            }
            i = m.range.last + 1
        }
        append(line.substring(i))
        if (heading) pop()
        if (li < lines.lastIndex) append('\n')
    }
}
