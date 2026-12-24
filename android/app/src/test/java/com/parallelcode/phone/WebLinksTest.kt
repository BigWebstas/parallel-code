package com.parallelcode.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebLinksTest {
    private fun screen(cols: Int = 20, rows: Int = 4, data: String = "") =
        TerminalScreen().apply { reset(cols, rows, data.toByteArray()) }

    @Test
    fun findsHttpAndHttpsUrlsAndTrimsTrailingPunctuation() {
        val text = "See (https://example.com/a?b=1), http://localhost:3000/test. and [https://x.io/foo]:"
        assertEquals(
            listOf(
                "https://example.com/a?b=1",
                "http://localhost:3000/test",
                "https://x.io/foo",
            ),
            findWebUrls(text).map { it.url },
        )
    }

    @Test
    fun keepsBalancedParenthesesInsideUrls() {
        val text = "Read https://en.wikipedia.org/wiki/Kotlin_(programming_language)."
        assertEquals(
            listOf("https://en.wikipedia.org/wiki/Kotlin_(programming_language)"),
            findWebUrls(text).map { it.url },
        )
    }

    @Test
    fun ignoresBoxDrawingBordersAndUnsafeSchemes() {
        val text = "│https://example.com/ok│ file:///etc/passwd javascript:alert(1)"
        assertEquals(listOf("https://example.com/ok"), findWebUrls(text).map { it.url })
    }

    @Test
    fun singleWebUrlOrNullAcceptsOnlyASoleWebUrl() {
        assertEquals("https://example.com/x", singleWebUrlOrNull("  https://example.com/x  "))
        assertNull(singleWebUrlOrNull("open https://example.com/x"))
        assertNull(singleWebUrlOrNull("https://a.com https://b.com"))
        assertNull(singleWebUrlOrNull("file:///tmp/a"))
    }

    @Test
    fun webUrlAtAndRangesSpanWrappedTerminalRows() {
        // 10 columns: "go https:/" (row 0), "/x.io/pull" (row 1), "/42 done" (row 2).
        val snap = screen(cols = 10, rows = 4, data = "go https://x.io/pull/42 done").snapshot()
        // Tapping on any of the three wrapped rows resolves the complete URL.
        assertEquals("https://x.io/pull/42", webUrlAt(snap, TerminalCell(snap.baseLine, 5)))
        assertEquals("https://x.io/pull/42", webUrlAt(snap, TerminalCell(snap.baseLine + 1, 4)))
        assertEquals("https://x.io/pull/42", webUrlAt(snap, TerminalCell(snap.baseLine + 2, 1)))
        // Tapping outside the URL returns null.
        assertNull(webUrlAt(snap, TerminalCell(snap.baseLine, 0)))
        assertNull(webUrlAt(snap, TerminalCell(snap.baseLine + 2, 5)))

        assertEquals(listOf(3..9), webUrlRangesOnRow(snap, 0))
        assertEquals(listOf(0..9), webUrlRangesOnRow(snap, 1))
        assertEquals(listOf(0..2), webUrlRangesOnRow(snap, 2))
    }
}
