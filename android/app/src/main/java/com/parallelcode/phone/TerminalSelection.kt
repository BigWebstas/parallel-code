package com.parallelcode.phone

import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt

/**
 * One character position on the terminal: [line] is monotonic across history eviction (matching
 * [TerminalSnapshot.baseLine] + row index), and [col] is a 0-based UTF-16 offset within the row.
 */
data class TerminalCell(val line: Long, val col: Int) : Comparable<TerminalCell> {
    override fun compareTo(other: TerminalCell): Int =
        if (line != other.line) line.compareTo(other.line) else col.compareTo(other.col)
}

/** Inclusive range between [anchor] and [focus]; [start] is always `<=` [end]. */
data class TerminalSelection(val anchor: TerminalCell, val focus: TerminalCell) {
    val start: TerminalCell get() = if (anchor <= focus) anchor else focus
    val end: TerminalCell get() = if (anchor <= focus) focus else anchor
}

enum class SelectionHandle { START, END }

/** Highlight span to paint on one terminal row (`startCol` inclusive, `endColExclusive` exclusive). */
data class RowHighlight(val startCol: Int, val endColExclusive: Int)

/**
 * Number of selectable characters on row [index]. A row continued by an autowrapped row below keeps
 * its trailing spaces up to its width (they sit between wrapped words); otherwise trailing spaces
 * are trimmed so handles snap to the end of visible text.
 */
internal fun selectableRowLength(rows: List<TerminalRow>, index: Int): Int {
    val row = rows[index]
    val text = row.plainText()
    return if (rows.getOrNull(index + 1)?.wrapped == true) {
        text.length + row.trailingBlanks
    } else {
        text.trimEnd().length
    }
}

/**
 * Keeps [selection] within [snapshot]'s current lines and row lengths. Returns null when the
 * snapshot is empty or the entire selection has scrolled past the history cap.
 */
internal fun clampSelection(selection: TerminalSelection, snapshot: TerminalSnapshot): TerminalSelection? {
    if (snapshot.rows.isEmpty()) return null
    val minLine = snapshot.baseLine
    val maxLine = snapshot.baseLine + snapshot.rows.lastIndex
    if (selection.end.line < minLine || selection.start.line > maxLine) return null

    fun clampCell(cell: TerminalCell): TerminalCell {
        val line = cell.line.coerceIn(minLine, maxLine)
        val idx = (line - minLine).toInt()
        val len = selectableRowLength(snapshot.rows, idx)
        val col = if (len == 0) 0 else cell.col.coerceIn(0, len - 1)
        return TerminalCell(line, col)
    }

    return TerminalSelection(clampCell(selection.anchor), clampCell(selection.focus))
}

/**
 * Selects the word or token (URL, file path, flag, identifier) at [cell], joining autowrapped
 * rows so long-pressing any part of a wrapped URL or path highlights the whole thing.
 */
internal fun wordSelectionAt(snapshot: TerminalSnapshot, cell: TerminalCell): TerminalSelection? {
    if (snapshot.rows.isEmpty()) return null
    val rows = snapshot.rows
    val rowIdx = (cell.line - snapshot.baseLine).toInt().coerceIn(0, rows.lastIndex)

    // Find the full logical line spanned by autowrap around rowIdx.
    var firstIdx = rowIdx
    while (firstIdx > 0 && rows[firstIdx].wrapped) firstIdx--
    var lastIdx = rowIdx
    while (lastIdx < rows.lastIndex && rows[lastIdx + 1].wrapped) lastIdx++

    val joined = StringBuilder()
    val rowStarts = IntArray(lastIdx - firstIdx + 1)
    val rowLengths = IntArray(lastIdx - firstIdx + 1)
    for (r in firstIdx..lastIdx) {
        val row = rows[r]
        val raw = row.plainText()
        val text = if (r < lastIdx) raw + " ".repeat(row.trailingBlanks) else raw.trimEnd()
        rowStarts[r - firstIdx] = joined.length
        rowLengths[r - firstIdx] = text.length
        joined.append(text)
    }

    val logicalText = joined.toString()
    if (logicalText.isEmpty()) {
        val c = TerminalCell(snapshot.baseLine + rowIdx, 0)
        return TerminalSelection(c, c)
    }

    val localSlot = rowIdx - firstIdx
    val localLen = rowLengths[localSlot]
    val clampedCol = if (localLen == 0) 0 else cell.col.coerceIn(0, localLen - 1)
    val logicalOffset = (rowStarts[localSlot] + clampedCol).coerceIn(0, logicalText.lastIndex)
    val range = wordRangeAt(logicalText, logicalOffset)

    fun cellForLogicalOffset(offset: Int): TerminalCell {
        for (i in rowStarts.indices) {
            val start = rowStarts[i]
            val len = rowLengths[i]
            if (len > 0 && offset < start + len) {
                return TerminalCell(snapshot.baseLine + firstIdx + i, offset - start)
            }
        }
        val lastNonEmpty = rowLengths.indexOfLast { it > 0 }.coerceAtLeast(0)
        val col = (rowLengths[lastNonEmpty] - 1).coerceAtLeast(0)
        return TerminalCell(snapshot.baseLine + firstIdx + lastNonEmpty, col)
    }

    val startCell = cellForLogicalOffset(range.first)
    val endCell = cellForLogicalOffset(range.last)
    return TerminalSelection(startCell, endCell)
}

/**
 * Word/token bounds around [offset] in [text]. Keeps URLs, paths, flags, and identifiers whole
 * while stopping at whitespace, TUI box-drawing characters, and enclosing delimiters.
 */
internal fun wordRangeAt(text: String, offset: Int): IntRange {
    if (text.isEmpty()) return 0..0
    var pos = offset.coerceIn(0, text.lastIndex)
    if (text[pos].isLowSurrogate() && pos > 0 && text[pos - 1].isHighSurrogate()) pos--

    // Long-pressing blank space past the end of text snaps to the last token on the line.
    if (text[pos].isWhitespace()) {
        val lastNonSpace = text.indexOfLast { !it.isWhitespace() }
        if (lastNonSpace < 0) return 0..0
        if (pos > lastNonSpace) {
            pos = lastNonSpace
        } else {
            return pos..pos
        }
    }

    if (!isTokenChar(text[pos])) {
        val end = if (text[pos].isHighSurrogate() && pos < text.lastIndex && text[pos + 1].isLowSurrogate()) {
            pos + 1
        } else {
            pos
        }
        return pos..end
    }

    var start = pos
    while (start > 0 && isTokenChar(text[start - 1])) start--
    var end = pos
    while (end < text.lastIndex && isTokenChar(text[end + 1])) end++

    // Strip trailing sentence punctuation unless the user pressed directly on it.
    while (end > start && end > pos && text[end] in TRAILING_PUNCTUATION) end--

    if (start > 0 && text[start].isLowSurrogate() && text[start - 1].isHighSurrogate()) start--
    if (end < text.lastIndex && text[end].isHighSurrogate() && text[end + 1].isLowSurrogate()) end++
    return start..end
}

private const val HARD_DELIMITERS = "()[]{}<>\"'`,;"
private const val TRAILING_PUNCTUATION = ".:!?"

private fun isTokenChar(c: Char): Boolean {
    if (c.isWhitespace()) return false
    // Box-drawing and block elements used by agent TUI borders.
    if (c in '\u2500'..'\u259F') return false
    if (c in HARD_DELIMITERS) return false
    return true
}

/**
 * Extends [initialWord] during a single long-press-and-drag gesture: dragging past either end
 * keeps the opposite end of the initial word anchored.
 */
internal fun extendFromWord(initialWord: TerminalSelection, draggedCell: TerminalCell): TerminalSelection = when {
    draggedCell < initialWord.start -> TerminalSelection(anchor = initialWord.end, focus = draggedCell)
    draggedCell > initialWord.end -> TerminalSelection(anchor = initialWord.start, focus = draggedCell)
    else -> initialWord
}

/**
 * Extracts the selected text from [snapshot], rejoining autowrapped rows and trimming trailing
 * blanks on rows that were not wrapped, matching [TerminalScreen.copyText].
 */
internal fun extractSelectedText(snapshot: TerminalSnapshot, selection: TerminalSelection): String {
    val clamped = clampSelection(selection, snapshot) ?: return ""
    val startIdx = (clamped.start.line - snapshot.baseLine).toInt()
    val endIdx = (clamped.end.line - snapshot.baseLine).toInt()
    val out = StringBuilder()

    for (i in startIdx..endIdx) {
        val row = snapshot.rows[i]
        val raw = row.plainText()
        val nextWrapped = snapshot.rows.getOrNull(i + 1)?.wrapped == true
        val rowText = if (nextWrapped) raw + " ".repeat(row.trailingBlanks) else raw.trimEnd()

        if (i > startIdx && !row.wrapped) out.append('\n')

        var from = if (i == startIdx) clamped.start.col else 0
        var toExclusive = if (i == endIdx) clamped.end.col + 1 else rowText.length

        from = from.coerceIn(0, rowText.length)
        toExclusive = toExclusive.coerceIn(from, rowText.length)

        // Never split a UTF-16 surrogate pair at either boundary.
        if (from in 1 until rowText.length && rowText[from].isLowSurrogate() && rowText[from - 1].isHighSurrogate()) {
            from--
        }
        if (toExclusive in 1 until rowText.length && rowText[toExclusive].isLowSurrogate() && rowText[toExclusive - 1].isHighSurrogate()) {
            toExclusive++
        }

        out.append(rowText, from, toExclusive)
    }

    return out.toString()
}

/**
 * Highlight column range (`[startCol, endColExclusive)`) for row [index], or null if not selected.
 * An empty row inside a multi-line selection gets `0..1` so it renders a 1-cell highlight stub.
 */
internal fun rowHighlight(
    snapshot: TerminalSnapshot,
    selection: TerminalSelection?,
    index: Int,
): RowHighlight? {
    if (selection == null || index !in snapshot.rows.indices) return null
    val absLine = snapshot.baseLine + index
    val start = selection.start
    val end = selection.end
    if (absLine < start.line || absLine > end.line) return null

    val len = selectableRowLength(snapshot.rows, index)
    if (len == 0) return RowHighlight(0, 1)

    val from = if (absLine == start.line) start.col.coerceIn(0, len - 1) else 0
    val to = if (absLine == end.line) end.col.coerceIn(0, len - 1) else len - 1
    if (to < from) return null
    return RowHighlight(from, to + 1)
}

/** Selects the non-blank lines within `[firstVisibleIndex, lastVisibleIndex]`, or the range itself if blank. */
internal fun selectVisible(
    snapshot: TerminalSnapshot,
    firstVisibleIndex: Int,
    lastVisibleIndex: Int,
): TerminalSelection? {
    if (snapshot.rows.isEmpty()) return null
    val lo = firstVisibleIndex.coerceIn(0, snapshot.rows.lastIndex)
    val hi = lastVisibleIndex.coerceIn(lo, snapshot.rows.lastIndex)
    return selectRange(snapshot, lo, hi)
}

/** Selects all non-blank content currently held in [snapshot]. */
internal fun selectAll(snapshot: TerminalSnapshot): TerminalSelection? {
    if (snapshot.rows.isEmpty()) return null
    return selectRange(snapshot, 0, snapshot.rows.lastIndex)
}

private fun selectRange(snapshot: TerminalSnapshot, lo: Int, hi: Int): TerminalSelection {
    var first = lo
    while (first < hi && selectableRowLength(snapshot.rows, first) == 0) first++
    var last = hi
    while (last > first && selectableRowLength(snapshot.rows, last) == 0) last--
    val lastLen = selectableRowLength(snapshot.rows, last)
    val startCell = TerminalCell(snapshot.baseLine + first, 0)
    val endCell = TerminalCell(snapshot.baseLine + last, (lastLen - 1).coerceAtLeast(0))
    return TerminalSelection(startCell, endCell)
}

internal fun screenToContent(screen: Offset, pan: Offset, zoom: Float): Offset =
    Offset((screen.x - pan.x) / zoom, (screen.y - pan.y) / zoom)

internal fun contentToScreen(content: Offset, pan: Offset, zoom: Float): Offset =
    Offset(pan.x + content.x * zoom, pan.y + content.y * zoom)

/**
 * Signed vertical scroll speed (px per frame) when dragging near the top or bottom edge of the
 * terminal viewport. Returns 0f away from both edges.
 */
internal fun autoScrollSpeedPx(
    pointerY: Float,
    viewportHeight: Float,
    edgePx: Float,
    maxSpeedPx: Float,
): Float {
    if (viewportHeight <= 0f || edgePx <= 0f || maxSpeedPx <= 0f) return 0f
    return when {
        pointerY < edgePx -> {
            val t = ((edgePx - pointerY) / edgePx).coerceIn(0f, 1f)
            -maxSpeedPx * (0.25f + 0.75f * t * t)
        }
        pointerY > viewportHeight - edgePx -> {
            val t = ((pointerY - (viewportHeight - edgePx)) / edgePx).coerceIn(0f, 1f)
            maxSpeedPx * (0.25f + 0.75f * t * t)
        }
        else -> 0f
    }
}

/**
 * Computes top-left screen coordinates for the floating selection toolbar: prefers above the
 * selection's top edge, falls back below its bottom handle, and pins near top-center if neither fits.
 */
internal fun toolbarOffsetPx(
    boxWidth: Int,
    boxHeight: Int,
    barWidth: Int,
    barHeight: Int,
    marginPx: Int,
    startTopY: Float?,
    endBottomY: Float?,
    anchorCenterX: Float?,
    handleHeightPx: Float,
): Pair<Int, Int> {
    val maxX = (boxWidth - barWidth - marginPx).coerceAtLeast(marginPx)
    val x = if (anchorCenterX != null) {
        (anchorCenterX - barWidth / 2f).roundToInt().coerceIn(marginPx, maxX)
    } else {
        ((boxWidth - barWidth) / 2).coerceIn(marginPx, maxX)
    }

    val maxY = (boxHeight - barHeight - marginPx).coerceAtLeast(marginPx)
    val aboveY = startTopY?.let { (it - barHeight - marginPx).roundToInt() }
    val belowY = endBottomY?.let { (it + handleHeightPx + marginPx).roundToInt() }
    val y = when {
        aboveY != null && aboveY >= marginPx && aboveY <= maxY -> aboveY
        belowY != null && belowY >= marginPx && belowY <= maxY -> belowY
        else -> marginPx.coerceAtMost(maxY)
    }
    return x to y
}
