package com.belowdict.app.hw

import android.content.Context
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Offline kanji handwriting recognizer built from KanjiVG stroke data.
 *
 * Stroke ORDER IS IGNORED: every drawn stroke is matched to its best template stroke with an
 * optimal assignment (Hungarian algorithm), and stroke DIRECTION is ignored too. Templates and
 * input are both normalised to their bounding box, so size and position don't matter.
 */
class HandwritingRecognizer private constructor(
    private val chars: IntArray,
    private val strokes: Array<Array<FloatArray>>, // [kanji][stroke] -> x0,y0,x1,y1,... normalised
) {
    val size get() = chars.size

    /** Raw template strokes for a character (0..1 coordinates in the KanjiVG box), for stroke-order display. */
    fun templateFor(c: String): List<FloatArray>? {
        val cp = c.codePointAt(0)
        val i = chars.indexOf(cp)
        if (i < 0) return null
        return raw[i]?.toList()
    }

    private var raw: Array<Array<FloatArray>?> = arrayOfNulls(0)

    data class Candidate(val char: String, val score: Float)

    fun recognize(input: List<List<Pair<Float, Float>>>, maxResults: Int = 30): List<Candidate> {
        val drawn = input.filter { it.isNotEmpty() }
        if (drawn.isEmpty()) return emptyList()
        val norm = normalize(drawn.map { s -> resample(s, N) })
        val n = norm.size
        val out = ArrayList<Candidate>()
        val slack = if (n <= 3) 1 else if (n <= 8) 2 else 3
        for (k in chars.indices) {
            val t = strokes[k]
            if (abs(t.size - n) > slack) continue
            val cost = matchCost(norm, t)
            out.add(Candidate(String(Character.toChars(chars[k])), cost))
        }
        out.sortBy { it.score }
        return out.take(maxResults)
    }

    private fun strokeDist(a: FloatArray, b: FloatArray): Float {
        var fwd = 0f
        var rev = 0f
        val m = a.size / 2
        for (i in 0 until m) {
            val ax = a[2 * i]; val ay = a[2 * i + 1]
            val bx = b[2 * i]; val by = b[2 * i + 1]
            val rx = b[2 * (m - 1 - i)]; val ry = b[2 * (m - 1 - i) + 1]
            fwd += sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
            rev += sqrt((ax - rx) * (ax - rx) + (ay - ry) * (ay - ry))
        }
        return min(fwd, rev * 1.05f) / m
    }

    private fun matchCost(a: Array<FloatArray>, b: Array<FloatArray>): Float {
        val n = max(a.size, b.size)
        val missing = 0.45f
        val c = Array(n) { FloatArray(n) }
        for (i in 0 until n) for (j in 0 until n) {
            c[i][j] = if (i < a.size && j < b.size) strokeDist(a[i], b[j]) else missing
        }
        val assign = hungarian(c)
        var total = 0f
        for (i in 0 until n) total += c[i][assign[i]]
        return total / n + abs(a.size - b.size) * 0.04f
    }

    companion object {
        const val N = 16

        fun load(context: Context): HandwritingRecognizer {
            val bytes = context.assets.open("strokes.bin").use { it.readBytes() }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4).also { bb.get(it) }
            require(String(magic) == "KST1") { "bad strokes.bin" }
            val count = bb.int
            val pts = bb.int
            val chars = IntArray(count)
            val norm = arrayOfNulls<Array<FloatArray>>(count)
            val raw = arrayOfNulls<Array<FloatArray>>(count)
            for (k in 0 until count) {
                chars[k] = bb.int
                val ns = bb.get().toInt() and 0xff
                val ss = Array(ns) {
                    val f = FloatArray(pts * 2)
                    for (i in 0 until pts * 2) f[i] = (bb.get().toInt() and 0xff) / 255f
                    f
                }
                raw[k] = ss
                norm[k] = normalizeArrays(ss.map { it.copyOf() }.toTypedArray(), pts)
            }
            @Suppress("UNCHECKED_CAST")
            return HandwritingRecognizer(chars, norm as Array<Array<FloatArray>>).also { it.raw = raw }
        }

        private fun resample(s: List<Pair<Float, Float>>, n: Int): FloatArray {
            val out = FloatArray(n * 2)
            if (s.size == 1) { for (i in 0 until n) { out[2 * i] = s[0].first; out[2 * i + 1] = s[0].second }; return out }
            val seg = FloatArray(s.size - 1)
            var total = 0f
            for (i in 0 until s.size - 1) {
                val dx = s[i + 1].first - s[i].first; val dy = s[i + 1].second - s[i].second
                seg[i] = sqrt(dx * dx + dy * dy); total += seg[i]
            }
            if (total < 1e-6f) { for (i in 0 until n) { out[2 * i] = s[0].first; out[2 * i + 1] = s[0].second }; return out }
            var k = 0
            var acc = 0f
            for (j in 0 until n) {
                val target = total * j / (n - 1)
                while (k < seg.size - 1 && acc + seg[k] < target) { acc += seg[k]; k++ }
                val t = if (seg[k] == 0f) 0f else ((target - acc) / seg[k]).coerceIn(0f, 1f)
                out[2 * j] = s[k].first + (s[k + 1].first - s[k].first) * t
                out[2 * j + 1] = s[k].second + (s[k + 1].second - s[k].second) * t
            }
            return out
        }

        private fun normalize(strokes: List<FloatArray>): Array<FloatArray> = normalizeArrays(strokes.toTypedArray(), N)

        /** Scale to fit a unit box (keeping aspect ratio) and centre. */
        private fun normalizeArrays(strokes: Array<FloatArray>, pts: Int): Array<FloatArray> {
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (s in strokes) for (i in 0 until pts) {
                minX = min(minX, s[2 * i]); maxX = max(maxX, s[2 * i]); minY = min(minY, s[2 * i + 1]); maxY = max(maxY, s[2 * i + 1])
            }
            val w = maxX - minX; val h = maxY - minY
            val scale = max(max(w, h), 1e-3f)
            val ox = (1f - w / scale) / 2f; val oy = (1f - h / scale) / 2f
            // very thin glyphs (一, 丨): don't blow up the short axis
            for (s in strokes) for (i in 0 until pts) {
                s[2 * i] = (s[2 * i] - minX) / scale + ox
                s[2 * i + 1] = (s[2 * i + 1] - minY) / scale + oy
            }
            return strokes
        }

        /** Hungarian algorithm (square matrix), returns column assigned to each row. */
        fun hungarian(a: Array<FloatArray>): IntArray {
            val n = a.size
            val u = DoubleArray(n + 1); val v = DoubleArray(n + 1)
            val p = IntArray(n + 1); val way = IntArray(n + 1)
            for (i in 1..n) {
                p[0] = i
                var j0 = 0
                val minv = DoubleArray(n + 1) { Double.MAX_VALUE }
                val used = BooleanArray(n + 1)
                do {
                    used[j0] = true
                    val i0 = p[j0]
                    var delta = Double.MAX_VALUE
                    var j1 = 0
                    for (j in 1..n) if (!used[j]) {
                        val cur = a[i0 - 1][j - 1] - u[i0] - v[j]
                        if (cur < minv[j]) { minv[j] = cur; way[j] = j0 }
                        if (minv[j] < delta) { delta = minv[j]; j1 = j }
                    }
                    for (j in 0..n) {
                        if (used[j]) { u[p[j]] += delta; v[j] -= delta } else minv[j] -= delta
                    }
                    j0 = j1
                } while (p[j0] != 0)
                do { val j1 = way[j0]; p[j0] = p[j1]; j0 = j1 } while (j0 != 0)
            }
            val ans = IntArray(n)
            for (j in 1..n) if (p[j] > 0) ans[p[j] - 1] = j - 1
            return ans
        }
    }
}
