package com.belowdict.app.reader

import com.belowdict.app.data.Kana
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Axis-aligned box in screen pixels (plain floats so the layout code can be unit tested). */
data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    fun union(o: Box) = Box(min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))
    fun xOverlap(o: Box) = max(0f, min(r, o.r) - max(l, o.l))
    fun yOverlap(o: Box) = max(0f, min(b, o.b) - max(t, o.t))

    /** Manhattan distance from a point (negative = inside). */
    fun distTo(x: Float, y: Float): Float {
        val dx = if (x < l) l - x else if (x > r) x - r else 0f
        val dy = if (y < t) t - y else if (y > b) y - b else 0f
        return if (dx == 0f && dy == 0f) -1f else dx + dy
    }
}

/** One line as the OCR engine returned it. */
class RawLine(val text: String, val box: Box)

/**
 * A line of text in reading order: left→right for horizontal text, top→bottom for a vertical column.
 * [cells] holds one box per character.
 */
class Line(val chars: List<String>, val box: Box, val vertical: Boolean, cells: List<Box>? = null) {
    val cells: List<Box> = cells ?: OcrLayout.splitCells(chars, box, vertical)
    val text: String get() = chars.joinToString("")
    /** Character size: height of a horizontal line, width of a vertical column. */
    val size: Float get() = if (vertical) box.w else box.h
}

/**
 * Lines that belong together (one text box / paragraph), in reading order:
 * horizontal = top→bottom, vertical = columns right→left.
 * A line that runs to the end of the paragraph (right edge / bottom edge) continues on the next
 * line, so a word can wrap across lines. Those lines are joined with nothing in between;
 * other line breaks are kept as '\n'.
 */
class Para(val vertical: Boolean, val lines: List<Line>) {
    val box: Box = lines.map { it.box }.reduce { a, b -> a.union(b) }
    val joins: List<Boolean>
    val text: String
    /** Offset of each line in [text]. */
    val offsets: IntArray

    init {
        joins = lines.indices.map { i ->
            if (i == lines.lastIndex) false else {
                val a = lines[i]; val next = lines[i + 1]
                // the line is full (reaches the far edge) and the next one starts at the near edge
                if (vertical) a.box.b >= box.b - 1.2f * a.size && next.box.t <= box.t + 1.5f * next.size
                else a.box.r >= box.r - 1.2f * a.size && next.box.l <= box.l + 1.5f * next.size
            }
        }
        val sb = StringBuilder()
        offsets = IntArray(lines.size)
        lines.forEachIndexed { i, ln ->
            offsets[i] = sb.length
            sb.append(ln.text)
            if (i < lines.lastIndex && !joins[i]) sb.append('\n')
        }
        text = sb.toString()
    }

    /** The joined run of text (sentence across wrapped lines) containing [idx]. */
    fun runAt(idx: Int): String {
        val i = idx.coerceIn(0, text.length)
        val s = text.lastIndexOf('\n', i - 1) + 1
        val e = text.indexOf('\n', i).let { if (it < 0) text.length else it }
        return text.substring(s, e)
    }
}

data class Hit(val para: Para, val line: Int, val cell: Int, val charIdx: Int, val dist: Float)

object OcrLayout {
    enum class Dir { H, V, U }

    private class Frag(var chars: MutableList<String>, var box: Box, var dir: Dir) {
        val hSize get() = box.h
        val vSize get() = box.w
    }

    fun codepoints(s: String): List<String> = s.codePoints().toArray().map { String(Character.toChars(it)) }

    /** Relative glyph widths in horizontal text; most game fonts draw kana a bit narrower than kanji. */
    fun weight(c: String): Float {
        val ch = c[0]
        return when {
            ch.code < 0x2000 -> if (ch.isWhitespace()) 0.3f else 0.6f
            ch in "っゃゅょッャュョぁぃぅぇぉァィゥェォ" -> 0.6f
            ch in "。、・「」『』（）！？…ー" -> 0.7f
            Kana.isHiragana(ch) -> 0.85f
            Kana.isKatakana(ch) -> 0.8f
            else -> 1f
        }
    }

    /**
     * One box per character. ML Kit's own per-symbol boxes for Japanese drift by up to half a
     * character, so the line box is split instead: by glyph weight for horizontal text, evenly for
     * vertical text (every character in vertical writing takes a full square).
     */
    fun splitCells(chars: List<String>, r: Box, vertical: Boolean): List<Box> {
        if (chars.isEmpty()) return emptyList()
        if (vertical) {
            val p = r.h / chars.size
            return chars.indices.map { Box(r.l, r.t + p * it, r.r, r.t + p * (it + 1)) }
        }
        val total = chars.sumOf { weight(it).toDouble() }.toFloat()
        var acc = 0f
        return chars.map { c ->
            val w = weight(c)
            val a = acc / total; val b = (acc + w) / total
            acc += w
            Box(r.l + r.w * a, r.t, r.l + r.w * b, r.b)
        }
    }

    /**
     * Turns OCR lines into paragraphs.
     * [direction]: "auto" (guess per line from its shape), "horizontal" or "vertical" (force).
     */
    fun build(raw: List<RawLine>, direction: String = "auto"): List<Para> {
        val frags = ArrayList<Frag>()
        for (rl in raw) {
            val all = codepoints(rl.text.trim())
            val cs = all.filter { it.isNotBlank() }.toMutableList()
            val b = rl.box
            if (cs.isEmpty() || b.w <= 0f || b.h <= 0f) continue
            val shape = when {
                cs.size > 1 && b.h > b.w * 1.5f -> Dir.V
                cs.size > 1 && b.w > b.h * 1.5f -> Dir.H
                else -> Dir.U
            }
            // spaces only matter in horizontal (English, numbers) text
            val withSpaces = all.toMutableList()
            when (direction) {
                "horizontal" -> frags.add(Frag(withSpaces, b, Dir.H))
                "vertical" ->
                    if (shape == Dir.H) {
                        // vertical text that OCR read across the columns: split it back into single
                        // characters so they can be regrouped into columns
                        splitCells(cs, b, false).forEachIndexed { i, cb -> frags.add(Frag(mutableListOf(cs[i]), cb, Dir.U)) }
                    } else frags.add(Frag(cs, b, if (shape == Dir.U) Dir.U else Dir.V))
                else -> frags.add(Frag(if (shape == Dir.H) withSpaces else cs, b, shape))
            }
        }
        when (direction) {
            "horizontal" -> mergeHorizontal(frags)
            "vertical" -> { mergeVertical(frags); frags.forEach { if (it.dir == Dir.U) it.dir = Dir.V } }
            else -> {
                mergeVertical(frags)
                mergeHorizontal(frags)
                frags.forEach { if (it.dir == Dir.U) it.dir = Dir.H }
            }
        }
        return group(frags.map { Line(it.chars, it.box, it.dir == Dir.V) })
    }

    /** Joins column pieces that OCR split (and single characters) into whole columns, top→bottom. */
    private fun mergeVertical(frags: MutableList<Frag>) {
        var changed = true
        while (changed) {
            changed = false
            val cand = frags.filter { it.dir != Dir.H }.sortedBy { it.box.t }
            loop@ for (a in cand) for (b in cand) {
                if (a === b || b.box.t < a.box.t) continue
                val s = min(a.vSize, b.vSize)
                val gap = b.box.t - a.box.b
                if (gap < -0.5f * s || gap > 0.7f * s) continue
                if (a.box.xOverlap(b.box) < 0.6f * s) continue
                if (max(a.vSize, b.vSize) / s > 1.6f) continue
                a.chars.addAll(b.chars); a.box = a.box.union(b.box); a.dir = Dir.V
                frags.remove(b)
                changed = true
                break@loop
            }
        }
    }

    /** Joins pieces of one horizontal line, left→right. */
    private fun mergeHorizontal(frags: MutableList<Frag>) {
        var changed = true
        while (changed) {
            changed = false
            val cand = frags.filter { it.dir != Dir.V }.sortedBy { it.box.l }
            loop@ for (a in cand) for (b in cand) {
                if (a === b || b.box.l < a.box.l) continue
                val s = min(a.hSize, b.hSize)
                val gap = b.box.l - a.box.r
                if (gap < -0.5f * s || gap > 0.8f * s) continue
                if (a.box.yOverlap(b.box) < 0.6f * s) continue
                if (max(a.hSize, b.hSize) / s > 1.6f) continue
                a.chars.addAll(b.chars); a.box = a.box.union(b.box); a.dir = Dir.H
                frags.remove(b)
                changed = true
                break@loop
            }
        }
    }

    /** Whether [b] is the next line after [a] in the same paragraph. */
    private fun follows(a: Line, b: Line): Boolean {
        val s = a.size
        if (b.size / s !in 0.74f..1.35f) return false
        return if (a.vertical) {
            val gap = a.box.l - b.box.r // next column is to the LEFT
            gap in -0.3f * s..1.1f * s && a.box.yOverlap(b.box) > 0f
        } else {
            val gap = b.box.t - a.box.b // next line is below
            gap in -0.3f * s..1.1f * s && a.box.xOverlap(b.box) > 0f
        }
    }

    private fun group(lines: List<Line>): List<Para> {
        val out = ArrayList<Para>()
        for (vertical in listOf(false, true)) {
            val ls = lines.filter { it.vertical == vertical }.let { l -> if (vertical) l.sortedByDescending { it.box.r } else l.sortedBy { it.box.t } }
            val groups = ArrayList<MutableList<Line>>()
            for (ln in ls) {
                val g = groups.firstOrNull { follows(it.last(), ln) }
                if (g != null) g.add(ln) else groups.add(mutableListOf(ln))
            }
            groups.forEach { out.add(Para(vertical, it)) }
        }
        return order(out)
    }

    /** Screen reading order: mostly-vertical screens right→left, otherwise top→bottom. */
    fun order(paras: List<Para>): List<Para> {
        val vChars = paras.filter { it.vertical }.sumOf { it.text.length }
        val hChars = paras.filter { !it.vertical }.sumOf { it.text.length }
        return if (vChars > hChars) paras.sortedWith(compareBy({ -it.box.r }, { it.box.t }))
        else paras.sortedWith(compareBy({ it.box.t }, { it.box.l }))
    }

    /** The character nearest to (x, y). */
    fun hit(paras: List<Para>, x: Float, y: Float): Hit? {
        var best: Hit? = null
        for (p in paras) p.lines.forEachIndexed { li, ln ->
            ln.cells.forEachIndexed { ci, c ->
                val d = c.distTo(x, y)
                if (best == null || d < best!!.dist) {
                    var idx = p.offsets[li]
                    for (k in 0 until ci) idx += ln.chars[k].length
                    best = Hit(p, li, ci, idx, d)
                }
            }
        }
        return best
    }

    /** All text in reading order; [keep] filters each line of output (e.g. Japanese only). */
    fun text(paras: List<Para>, keep: (String) -> Boolean = { true }): String =
        paras.flatMap { it.text.split('\n') }.map { it.trim() }.filter { it.isNotEmpty() && keep(it) }.joinToString("\n")
}
