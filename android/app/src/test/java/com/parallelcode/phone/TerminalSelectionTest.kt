package com.parallelcode.phone

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSelectionTest {
    private fun screen(cols: Int = 20, rows: Int = 4, data: String = "") =
        TerminalScreen().apply { reset(cols, rows, data.toByteArray()) }

    @Test
    fun wordRangeSelectsUrlsPathsFlagsAndIgnoresBoxBorders() {
        val urlLine = "Open https://example.com/a/b?x=1."
        val urlStart = urlLine.indexOf("https")
        val urlRange = wordRangeAt(urlLine, urlLine.indexOf("example"))
        assertEquals("https://example.com/a/b?x=1", urlLine.substring(urlRange))
        assertEquals(urlStart, urlRange.first)

        val boxed = "│ android/Screens.kt:42 │"
        val pathRange = wordRangeAt(boxed, boxed.indexOf("Screens"))
        assertEquals("android/Screens.kt:42", boxed.substring(pathRange))

        val parens = "run(\"--no-verify\", ok)"
        assertEquals("--no-verify", parens.substring(wordRangeAt(parens, parens.indexOf("verify"))))
        assertEquals("ok", parens.substring(wordRangeAt(parens, parens.indexOf("ok"))))
    }

    @Test
    fun wordRangeSnapsTrailingBlankSpaceToLastToken() {
        val line = "hello world    "
        val range = wordRangeAt(line, line.lastIndex)
        assertEquals("world", line.substring(range))
    }

    @Test
    fun wordRangePreservesSurrogatePairs() {
        val line = "a \uD83D\uDE00 b"
        // Low surrogate index of the emoji must expand to include its high surrogate.
        val range = wordRangeAt(line, 3)
        assertEquals("\uD83D\uDE00", line.substring(range))
    }

    @Test
    fun wordSelectionSpansWrappedRows() {
        // 8-column terminal wraps "go https://x.io/ok" across 3 rows: "go https", "://x.io/", "ok".
        val snap = screen(cols = 8, rows = 3, data = "go https://x.io/ok").snapshot()
        // Long-press inside "x.io" on the second wrapped row.
        val sel = wordSelectionAt(snap, TerminalCell(snap.baseLine + 1, 2))!!
        assertEquals("https://x.io/ok", extractSelectedText(snap, sel))
        assertEquals(snap.baseLine, sel.start.line)
        assertEquals(snap.baseLine + 2, sel.end.line)
    }

    @Test
    fun extendFromWordAnchorsOppositeEndOfInitialWord() {
        val word = TerminalSelection(TerminalCell(2, 4), TerminalCell(2, 8))
        val forward = extendFromWord(word, TerminalCell(3, 1))
        assertEquals(TerminalCell(2, 4), forward.start)
        assertEquals(TerminalCell(3, 1), forward.end)

        val backward = extendFromWord(word, TerminalCell(1, 2))
        assertEquals(TerminalCell(1, 2), backward.start)
        assertEquals(TerminalCell(2, 8), backward.end)

        val inside = extendFromWord(word, TerminalCell(2, 6))
        assertEquals(word, inside)
    }

    @Test
    fun extractSelectedTextRejoinsWrappedRowsAndKeepsWrapBoundarySpaces() {
        val snap = screen(cols = 4, rows = 3, data = "abc def\r\nhi").snapshot()
        val sel = TerminalSelection(TerminalCell(snap.baseLine, 1), TerminalCell(snap.baseLine + 2, 1))
        assertEquals("bc def\nhi", extractSelectedText(snap, sel))
    }

    @Test
    fun extractSelectedTextWorksRegardlessOfAnchorFocusDirection() {
        val snap = screen(cols = 20, rows = 3, data = "first\r\nsecond").snapshot()
        val reversed = TerminalSelection(
            anchor = TerminalCell(snap.baseLine + 1, 2),
            focus = TerminalCell(snap.baseLine, 1),
        )
        assertEquals("irst\nsec", extractSelectedText(snap, reversed))
    }

    @Test
    fun extractSelectedTextPreservesBlankIntermediateLinesAndTrimsBackgroundBlanks() {
        val snap = screen(cols = 10, rows = 4, data = "\u001b[44mfoo   \u001b[0m\r\n\r\nbar").snapshot()
        val sel = TerminalSelection(TerminalCell(snap.baseLine, 0), TerminalCell(snap.baseLine + 2, 2))
        assertEquals("foo\n\nbar", extractSelectedText(snap, sel))
    }

    @Test
    fun extractSelectedTextNeverSplitsSurrogatePairBoundaries() {
        val snap = screen(cols = 10, rows = 2, data = "x\uD83D\uDE00y").snapshot()
        // Index 2 is the low surrogate of 😀; selecting 2..2 expands to full emoji.
        val sel = TerminalSelection(TerminalCell(snap.baseLine, 2), TerminalCell(snap.baseLine, 2))
        assertEquals("\uD83D\uDE00", extractSelectedText(snap, sel))
    }

    @Test
    fun rowHighlightCoversFirstMiddleLastAndEmptyRows() {
        val snap = screen(cols = 10, rows = 4, data = "abcd\r\n\r\nefgh").snapshot()
        val sel = TerminalSelection(TerminalCell(snap.baseLine, 2), TerminalCell(snap.baseLine + 2, 1))
        assertEquals(RowHighlight(2, 4), rowHighlight(snap, sel, 0))
        assertEquals(RowHighlight(0, 1), rowHighlight(snap, sel, 1))
        assertEquals(RowHighlight(0, 2), rowHighlight(snap, sel, 2))
        assertNull(rowHighlight(snap, sel, 3))
    }

    @Test
    fun selectionSurvivesHistoryEvictionViaMonotonicBaseLine() {
        val s = screen(cols = 10, rows = 2)
        for (i in 1..20_010) {
            s.feed("L$i\r\n".toByteArray())
        }
        val before = s.snapshot()
        assertTrue(before.baseLine > 0L)
        val targetIndex = before.rows.indexOfFirst { it.plainText().trim() == "L20005" }
        assertTrue(targetIndex >= 0)
        val targetLine = before.baseLine + targetIndex
        val sel = TerminalSelection(TerminalCell(targetLine, 0), TerminalCell(targetLine, 5))
        assertEquals("L20005", extractSelectedText(before, sel))

        // Scroll 25 more lines so older history evicts and baseLine increases.
        for (i in 20_011..20_035) {
            s.feed("L$i\r\n".toByteArray())
        }
        val after = s.snapshot()
        assertTrue(after.baseLine > before.baseLine)
        // The same TerminalSelection still extracts the exact same line.
        assertEquals("L20005", extractSelectedText(after, sel))

        // A selection entirely below baseLine clamps away to null.
        val evicted = TerminalSelection(TerminalCell(0, 0), TerminalCell(1, 2))
        assertNull(clampSelection(evicted, after))
    }

    @Test
    fun snapshotEpochChangesOnResetClearScrollbackAndAlternateScreen() {
        val s = screen(cols = 10, rows = 2, data = "hello")
        val e0 = s.snapshot().epoch
        s.feed(" world".toByteArray())
        assertEquals(e0, s.snapshot().epoch)

        s.feed("\u001b[?1049h".toByteArray())
        val e1 = s.snapshot().epoch
        assertNotEquals(e0, e1)

        s.feed("\u001b[?1049l".toByteArray())
        val e2 = s.snapshot().epoch
        assertNotEquals(e1, e2)

        s.feed("\u001b[3J".toByteArray())
        val e3 = s.snapshot().epoch
        assertNotEquals(e2, e3)

        s.reset(10, 2, "fresh".toByteArray())
        assertNotEquals(e3, s.snapshot().epoch)
    }

    @Test
    fun selectVisibleAndSelectAllSkipLeadingAndTrailingBlanks() {
        val snap = screen(cols = 10, rows = 5, data = "\r\nalpha\r\nbeta\r\n\r\n").snapshot()
        val all = selectAll(snap)!!
        assertEquals("alpha\nbeta", extractSelectedText(snap, all))

        val visible = selectVisible(snap, 0, 1)!!
        assertEquals("alpha", extractSelectedText(snap, visible))
    }

    @Test
    fun screenAndContentCoordinatesRoundTripUnderZoomAndPan() {
        val pan = Offset(-120f, -45f)
        val zoom = 2.5f
        val content = Offset(84f, 310f)
        val screen = contentToScreen(content, pan, zoom)
        val back = screenToContent(screen, pan, zoom)
        assertEquals(content.x, back.x, 0.001f)
        assertEquals(content.y, back.y, 0.001f)
    }

    @Test
    fun autoScrollSpeedPushesNearEdgesAndStopsInMiddle() {
        assertEquals(0f, autoScrollSpeedPx(pointerY = 500f, viewportHeight = 1000f, edgePx = 100f, maxSpeedPx = 20f), 0f)
        assertTrue(autoScrollSpeedPx(pointerY = 20f, viewportHeight = 1000f, edgePx = 100f, maxSpeedPx = 20f) < 0f)
        assertTrue(autoScrollSpeedPx(pointerY = 980f, viewportHeight = 1000f, edgePx = 100f, maxSpeedPx = 20f) > 0f)
    }

    @Test
    fun toolbarOffsetPrefersAboveFallsBackBelowAndClampsInsideBox() {
        val (xAbove, yAbove) = toolbarOffsetPx(
            boxWidth = 400,
            boxHeight = 800,
            barWidth = 180,
            barHeight = 40,
            marginPx = 10,
            startTopY = 200f,
            endBottomY = 240f,
            anchorCenterX = 200f,
            handleHeightPx = 30f,
        )
        assertEquals(110, xAbove)
        assertEquals(150, yAbove)

        // Too close to the top edge: falls back below the bottom handle.
        val (_, yBelow) = toolbarOffsetPx(
            boxWidth = 400,
            boxHeight = 800,
            barWidth = 180,
            barHeight = 40,
            marginPx = 10,
            startTopY = 20f,
            endBottomY = 60f,
            anchorCenterX = 10f,
            handleHeightPx = 30f,
        )
        assertEquals(100, yBelow)
    }
}
