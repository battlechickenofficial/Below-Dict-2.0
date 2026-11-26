package com.belowdict.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrLayoutTest {
    private val S = 40f // character size in px

    /** Horizontal line of [text] starting at character column [col] on text row [row]. */
    private fun hLine(text: String, row: Int, col: Int = 0, x0: Float = 100f, y0: Float = 100f) =
        RawLine(text, Box(x0 + col * S, y0 + row * S * 1.5f, x0 + (col + text.length) * S, y0 + row * S * 1.5f + S))

    /** Vertical column [col] (0 = rightmost) of [text] starting [start] characters down. */
    private fun vCol(text: String, col: Int, start: Int = 0, right: Float = 1000f, y0: Float = 100f) =
        RawLine(text, Box(right - (col + 1) * S * 1.5f, y0 + start * S, right - (col + 1) * S * 1.5f + S, y0 + (start + text.length) * S))

    @Test
    fun horizontalWrappedWordIsJoined() {
        // 「今日は勉強」 / 「しました」: 勉強 / しました wrap, the first line reaches the right edge
        val paras = OcrLayout.build(listOf(hLine("今日は勉", 0), hLine("強しました", 1)))
        assertEquals(1, paras.size)
        assertFalse(paras[0].vertical)
        assertEquals("今日は勉強しました", paras[0].text)
    }

    @Test
    fun shortHorizontalLineIsNotJoined() {
        // first line stops well before the edge: a manual line break, keep it
        val paras = OcrLayout.build(listOf(hLine("はい", 0), hLine("そうですね、わかりました", 1)))
        assertEquals(1, paras.size)
        assertEquals("はい\nそうですね、わかりました", paras[0].text)
    }

    @Test
    fun verticalColumnsReadRightToLeftAndJoin() {
        // columns given to the layout in the wrong (left-to-right) order
        val raw = listOf(vCol("ました", 1), vCol("今日は勉強し", 0))
        val paras = OcrLayout.build(raw)
        assertEquals(1, paras.size)
        assertTrue(paras[0].vertical)
        assertEquals("今日は勉強しました", paras[0].text)
    }

    @Test
    fun tapOnSecondColumnMapsIntoJoinedText() {
        val paras = OcrLayout.build(listOf(vCol("今日は勉", 0), vCol("強しました", 1)))
        val col1 = paras[0].lines[1]
        val c = col1.cells[0] // 強
        val h = OcrLayout.hit(paras, c.cx, c.cy)!!
        assertEquals("強", paras[0].text.substring(h.charIdx, h.charIdx + 1))
        assertEquals(4, h.charIdx)
    }

    @Test
    fun splitColumnPiecesAreMerged() {
        // OCR split one column into two pieces and a lone character
        val raw = listOf(vCol("今日", 0), vCol("は", 0, start = 2), vCol("勉強", 0, start = 3))
        val paras = OcrLayout.build(raw)
        assertEquals(1, paras.size)
        assertEquals("今日は勉強", paras[0].text)
        assertTrue(paras[0].vertical)
    }

    @Test
    fun verticalCellsAreEven() {
        val p = OcrLayout.build(listOf(vCol("あいうえ", 0)))[0]
        val cells = p.lines[0].cells
        assertEquals(4, cells.size)
        for (c in cells) assertEquals(S, c.h, 0.01f)
    }

    @Test
    fun forcedVerticalRegroupsTextReadAcrossColumns() {
        // vertical text "あい" (right column) / "うえ" (left column), but OCR read each row across the
        // columns: "うあ" on the top row and "えい" on the bottom row
        val right = 1000f
        val l1 = right - 2 * S * 1.5f // left column x
        val rows = listOf(
            RawLine("うあ", Box(l1, 100f, right - S * 1.5f + S, 100f + S)),
            RawLine("えい", Box(l1, 100f + S, right - S * 1.5f + S, 100f + 2 * S)),
        )
        val paras = OcrLayout.build(rows, "vertical")
        assertTrue(paras.all { it.vertical })
        assertEquals("あいうえ", OcrLayout.text(paras).replace("\n", ""))
    }

    @Test
    fun horizontalModeKeepsLatinSpaces() {
        val paras = OcrLayout.build(listOf(RawLine("HP 100", Box(0f, 0f, 240f, 40f))), "horizontal")
        assertEquals("HP 100", paras[0].text)
    }

    @Test
    fun runAtReturnsJoinedSentence() {
        val p = OcrLayout.build(listOf(hLine("はい", 0), hLine("そうですね、わか", 1), hLine("りました", 2)))[0]
        assertEquals("はい\nそうですね、わかりました", p.text)
        assertEquals("そうですね、わかりました", p.runAt(p.text.indexOf('り')))
        assertEquals("はい", p.runAt(0))
    }

    @Test
    fun separateTextBoxesStayApart() {
        val paras = OcrLayout.build(listOf(hLine("メニュー", 0), hLine("はじめから", 0, y0 = 600f)))
        assertEquals(2, paras.size)
    }
}
