package com.parallelcode.phone

import android.content.ActivityNotFoundException
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

/** A detected HTTP(S) URL inside a string: inclusive [range] and trimmed [url]. */
internal data class WebUrlMatch(val range: IntRange, val url: String)

private val RAW_WEB_URL = Regex(
    """https?://[^\s<>'"`\u0000-\u001f\u007f\u2500-\u259f]+""",
    RegexOption.IGNORE_CASE,
)

private const val URL_TRAILING_PUNCT = ".,;:!?"

/**
 * Finds `http://` and `https://` URLs in [text], trimming trailing sentence punctuation and
 * unbalanced closing brackets (`)`, `]`, `}`) while preserving balanced ones (e.g. Wikipedia URLs).
 */
internal fun findWebUrls(text: String): List<WebUrlMatch> {
    if ("http" !in text.lowercase()) return emptyList()
    val matches = ArrayList<WebUrlMatch>()
    for (match in RAW_WEB_URL.findAll(text)) {
        val start = match.range.first
        var end = match.range.last
        while (end >= start) {
            val ch = text[end]
            val drop = when (ch) {
                in URL_TRAILING_PUNCT -> true
                ')' -> unbalancedClose(text, start, end, '(', ')')
                ']' -> unbalancedClose(text, start, end, '[', ']')
                '}' -> unbalancedClose(text, start, end, '{', '}')
                else -> false
            }
            if (!drop) break
            end--
        }
        val url = text.substring(start, end + 1)
        val afterScheme = url.indexOf("://") + 3
        if (afterScheme in 7 until url.length) {
            matches.add(WebUrlMatch(start..end, url))
        }
    }
    return matches
}

private fun unbalancedClose(text: String, start: Int, end: Int, open: Char, close: Char): Boolean {
    var opens = 0
    var closes = 0
    for (i in start..end) {
        when (text[i]) {
            open -> opens++
            close -> closes++
        }
    }
    return closes > opens
}

/** True when [text] (trimmed) is a single valid `http://` or `https://` URL. */
internal fun singleWebUrlOrNull(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val only = findWebUrls(trimmed).singleOrNull() ?: return null
    return if (only.range.first == 0 && only.range.last == trimmed.lastIndex) only.url else null
}

/**
 * Returns the full `http(s)://` URL under [cell] in [snapshot], joining autowrapped rows so
 * tapping any segment of a wrapped terminal URL opens the complete link.
 */
internal fun webUrlAt(snapshot: TerminalSnapshot, cell: TerminalCell): String? {
    if (snapshot.rows.isEmpty()) return null
    val rows = snapshot.rows
    val rowIdx = (cell.line - snapshot.baseLine).toInt()
    if (rowIdx !in rows.indices) return null

    val logical = logicalLineAround(rows, rowIdx)
    val slot = rowIdx - logical.firstIdx
    val localLen = logical.rowLengths[slot]
    if (localLen == 0 || cell.col !in 0 until localLen) return null
    val offset = logical.rowStarts[slot] + cell.col
    return findWebUrls(logical.text).firstOrNull { offset in it.range }?.url
}

/**
 * Column ranges (`[startCol, endColExclusive)`) on row [index] that belong to an `http(s)://` URL,
 * including URLs wrapped from above or continuing below.
 */
internal fun webUrlRangesOnRow(snapshot: TerminalSnapshot, index: Int): List<IntRange> {
    val rows = snapshot.rows
    if (index !in rows.indices) return emptyList()
    val logical = logicalLineAround(rows, index)
    val urls = findWebUrls(logical.text)
    if (urls.isEmpty()) return emptyList()

    val slot = index - logical.firstIdx
    val rowStart = logical.rowStarts[slot]
    val rowEndExclusive = rowStart + logical.rowLengths[slot]
    if (rowEndExclusive <= rowStart) return emptyList()

    val result = ArrayList<IntRange>(urls.size)
    for (url in urls) {
        val overlapStart = maxOf(url.range.first, rowStart)
        val overlapEnd = minOf(url.range.last + 1, rowEndExclusive)
        if (overlapEnd > overlapStart) {
            result.add((overlapStart - rowStart) until (overlapEnd - rowStart))
        }
    }
    return result
}

private class LogicalLine(
    val firstIdx: Int,
    val text: String,
    val rowStarts: IntArray,
    val rowLengths: IntArray,
)

private fun logicalLineAround(rows: List<TerminalRow>, rowIdx: Int): LogicalLine {
    var firstIdx = rowIdx
    while (firstIdx > 0 && rows[firstIdx].wrapped) firstIdx--
    var lastIdx = rowIdx
    while (lastIdx < rows.lastIndex && rows[lastIdx + 1].wrapped) lastIdx++

    val joined = StringBuilder()
    val count = lastIdx - firstIdx + 1
    val rowStarts = IntArray(count)
    val rowLengths = IntArray(count)
    for (r in firstIdx..lastIdx) {
        val row = rows[r]
        val raw = row.plainText()
        val segment = if (r < lastIdx) raw + " ".repeat(row.trailingBlanks) else raw.trimEnd()
        rowStarts[r - firstIdx] = joined.length
        rowLengths[r - firstIdx] = segment.length
        joined.append(segment)
    }
    return LogicalLine(firstIdx, joined.toString(), rowStarts, rowLengths)
}

/** Opens an `http://` or `https://` URL in Android's default browser, ignoring malformed/unhandled URIs. */
internal fun openWebUrl(uriHandler: UriHandler, url: String) {
    val lower = url.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return
    try {
        uriHandler.openUri(url)
    } catch (_: ActivityNotFoundException) {
        // No browser installed to handle this URL.
    } catch (_: IllegalArgumentException) {
        // Malformed URL must not crash the screen.
    }
}

/** Builds an [AnnotatedString] where `http(s)://` URLs are underlined and open in the default browser on tap. */
internal fun linkifyWebUrls(
    text: String,
    linkColor: Color,
    onOpen: (String) -> Unit,
): AnnotatedString {
    val urls = findWebUrls(text)
    if (urls.isEmpty()) return AnnotatedString(text)
    val linkStyle = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
    return buildAnnotatedString {
        var cursor = 0
        for (match in urls) {
            if (match.range.first > cursor) append(text.substring(cursor, match.range.first))
            withLink(LinkAnnotation.Clickable(match.url, linkStyle) { onOpen(match.url) }) {
                append(match.url)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) append(text.substring(cursor))
    }
}
