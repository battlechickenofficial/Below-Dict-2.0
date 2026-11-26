package com.belowdict.app.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import kotlinx.coroutines.tasks.await
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * ML Kit's Japanese model reads horizontal text far more reliably than vertical text (it often
 * drops, swaps or merges characters in columns, or reads across the columns). This re-reads
 * vertical paragraphs: each column is cut into one square per character, the squares are laid out
 * left→right as a horizontal row (one row per column, in reading order right→left), and the strip
 * is recognised again. Each recognised character maps straight back to its square on screen.
 */
object VerticalReread {
    private const val S = 64          // px per character square in the strip
    private const val PITCH = 112     // px between rows
    private const val PAD = 32
    private const val MAX_ROWS = 34   // keeps the strip under ~4000 px tall; more columns = more strips

    /** Character squares of a column. The count comes from the column's shape unless OCR's count is close. */
    fun columnCells(ln: Line): List<Box> {
        val b = ln.box
        val est = b.h / b.w.coerceAtLeast(1f)
        val m = ln.chars.size
        val n = (if (m >= 1 && m >= est * 0.7f && m <= est * 1.3f) m else est.roundToInt()).coerceIn(1, 80)
        val p = b.h / n
        return List(n) { Box(b.l, b.t + p * it, b.r, b.t + p * (it + 1)) }
    }

    suspend fun reread(bmp: Bitmap, paras: List<Para>, recognizer: TextRecognizer): List<Para> {
        val cols = paras.filter { it.vertical }.flatMap { it.lines }
        if (cols.isEmpty()) return paras
        val replaced = HashMap<Line, Line>()
        for (chunk in cols.chunked(MAX_ROWS)) {
            val grids = chunk.map { columnCells(it) }
            val res = runCatching { recognise(bmp, grids, recognizer) }.getOrNull() ?: continue
            chunk.forEachIndexed { k, ln ->
                val cells = grids[k]
                val got = res[k]
                val chars = ArrayList<String>(); val boxes = ArrayList<Box>()
                for (i in cells.indices) {
                    val t = got[i]?.toString()?.trim().orEmpty()
                    if (t.isEmpty()) continue
                    val cps = OcrLayout.codepoints(t)
                    // rarely two characters land in one square: share it
                    val c = cells[i]; val p = c.h / cps.size
                    cps.forEachIndexed { j, s -> chars.add(s); boxes.add(Box(c.l, c.t + p * j, c.r, c.t + p * (j + 1))) }
                }
                // keep the first reading if the re-read found clearly less
                if (chars.isNotEmpty() && chars.size >= ln.chars.size / 2) replaced[ln] = Line(chars, ln.box, true, boxes)
            }
        }
        if (replaced.isEmpty()) return paras
        return paras.map { p -> if (!p.vertical) p else Para(true, p.lines.map { replaced[it] ?: it }) }
    }

    /** Returns, per column, the text recognised in each character square. */
    private suspend fun recognise(bmp: Bitmap, grids: List<List<Box>>, recognizer: TextRecognizer): List<Array<StringBuilder?>> {
        val maxN = grids.maxOf { it.size }
        val w = PAD * 2 + maxN * S
        val h = PAD * 2 + (grids.size - 1) * PITCH + S
        val strip = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(strip)
            canvas.drawColor(background(bmp, grids))
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            grids.forEachIndexed { k, cells ->
                cells.forEachIndexed { i, c ->
                    val ex = c.w * 0.06f
                    val src = Rect((c.l - ex).toInt().coerceAtLeast(0), c.t.toInt().coerceAtLeast(0),
                        (c.r + ex).toInt().coerceAtMost(bmp.width), c.b.toInt().coerceAtMost(bmp.height))
                    if (src.width() <= 0 || src.height() <= 0) return@forEachIndexed
                    val x = (PAD + i * S).toFloat(); val y = (PAD + k * PITCH).toFloat()
                    canvas.drawBitmap(bmp, src, RectF(x, y, x + S, y + S), paint)
                }
            }
            val t = recognizer.process(InputImage.fromBitmap(strip, 0)).await()
            val out = grids.map { arrayOfNulls<StringBuilder>(it.size) }
            fun place(s: String, cx: Float, cy: Float) {
                val row = ((cy - PAD - S / 2f) / PITCH).roundToInt()
                val cell = floor((cx - PAD) / S).toInt()
                val arr = out.getOrNull(row) ?: return
                if (cell !in arr.indices) return
                (arr[cell] ?: StringBuilder().also { arr[cell] = it }).append(s)
            }
            for (b in t.textBlocks) for (line in b.lines) for (el in line.elements) {
                val syms = runCatching { el.symbols }.getOrDefault(emptyList())
                if (syms.isNotEmpty()) {
                    for (sym in syms) { val r = sym.boundingBox ?: continue; place(sym.text, r.exactCenterX(), r.exactCenterY()) }
                } else {
                    val r = el.boundingBox ?: continue
                    val cps = OcrLayout.codepoints(el.text)
                    cps.forEachIndexed { j, s -> place(s, r.left + r.width() * (j + 0.5f) / cps.size, r.exactCenterY()) }
                }
            }
            return out
        } finally {
            strip.recycle()
        }
    }

    /** Median colour just outside the columns, so the strip looks like the original background. */
    private fun background(bmp: Bitmap, grids: List<List<Box>>): Int {
        val samples = ArrayList<Int>()
        for (cells in grids) for (c in cells) for (x in listOf(c.l - 3, c.r + 3)) {
            val xi = x.toInt(); val yi = c.cy.toInt()
            if (xi in 0 until bmp.width && yi in 0 until bmp.height) samples.add(bmp.getPixel(xi, yi))
        }
        if (samples.isEmpty()) return Color.WHITE
        fun lum(c: Int) = Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114
        return samples.sortedBy { lum(it) }[samples.size / 2]
    }
}
