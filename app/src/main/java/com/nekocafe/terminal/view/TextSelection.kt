package com.nekocafe.terminal.view

import com.nekocafe.terminal.emulator.TerminalLine
import com.nekocafe.terminal.emulator.TerminalScreen
import kotlin.math.max
import kotlin.math.min

/**
 * A text selection on the terminal, in "external" row coordinates:
 * 0 until rows are screen rows, negative rows are scrollback history.
 * Start is always before (or equal to) end; both ends are inclusive.
 */
class TextSelection {
    var active = false
        private set
    var startRow = 0
        private set
    var startCol = 0
        private set
    var endRow = 0
        private set
    var endCol = 0
        private set

    fun set(row1: Int, col1: Int, row2: Int, col2: Int) {
        active = true
        if (row1 < row2 || (row1 == row2 && col1 <= col2)) {
            startRow = row1; startCol = col1; endRow = row2; endCol = col2
        } else {
            startRow = row2; startCol = col2; endRow = row1; endCol = col1
        }
    }

    fun clear() {
        active = false
    }

    /**
     * Moves the selection by [rows] (negative = up) so it stays on the same text after the
     * content scrolled. Text that left the history ([minRow] is the oldest row) is dropped:
     * the selection is cut at the top, or cleared if nothing of it is left.
     */
    fun shift(rows: Int, minRow: Int) {
        if (!active || rows == 0) return
        startRow += rows
        endRow += rows
        if (endRow < minRow) {
            active = false
        } else if (startRow < minRow) {
            startRow = minRow
            startCol = 0
        }
    }

    fun contains(row: Int, col: Int): Boolean {
        if (!active || row < startRow || row > endRow) return false
        if (row == startRow && col < startCol) return false
        if (row == endRow && col > endCol) return false
        return true
    }

    /** Selects the word under (row, col); a single cell if it is not part of a word. */
    fun selectWord(screen: TerminalScreen, row: Int, col: Int) {
        val chars = screen.externalLine(row).chars
        val c = col.coerceIn(0, chars.size - 1)
        if (!isWordChar(chars[c])) {
            set(row, c, row, c)
            return
        }
        var s = c
        while (s > 0 && isWordChar(chars[s - 1])) s--
        var e = c
        while (e < chars.size - 1 && isWordChar(chars[e + 1])) e++
        set(row, s, row, e)
    }

    /** The selected text. Wrapped lines are joined, trailing spaces of other lines are trimmed. */
    fun text(screen: TerminalScreen): String {
        if (!active) return ""
        val firstRow = max(startRow, -screen.history.size)
        val lastRow = min(endRow, screen.lines.size - 1)
        val sb = StringBuilder()
        for (r in firstRow..lastRow) {
            val line = screen.externalLine(r)
            val from = if (r == startRow) startCol else 0
            val to = min(if (r == endRow) endCol else line.size - 1, line.size - 1)
            val part = StringBuilder()
            for (c in from..to) line.appendCell(part, c) // whole clusters, tail cells skipped
            val isLast = r == lastRow
            if (line.wrapped && !isLast) {
                sb.append(part)
            } else {
                sb.append(part.trimEnd())
                if (!isLast) sb.append('\n')
            }
        }
        return sb.toString()
    }

    /**
     * Widens the selection so it never cuts a wide character (emoji, CJK) in half:
     * a start on a tail cell moves to its head, an end on a head cell moves to its tail.
     */
    fun snapToWideChars(screen: TerminalScreen) {
        if (!active) return
        val minRow = -screen.history.size
        val maxRow = screen.lines.size - 1
        if (startRow in minRow..maxRow) {
            val line = screen.externalLine(startRow)
            if (startCol in 1 until line.size && line.chars[startCol] == TerminalLine.WIDE_TAIL) startCol--
        }
        if (endRow in minRow..maxRow) {
            val line = screen.externalLine(endRow)
            if (endCol in 0 until line.size && line.isWideHead(endCol)) endCol++
        }
    }

    // A tail cell belongs to the wide character before it, so it never splits a word.
    private fun isWordChar(cp: Int): Boolean =
        cp == TerminalLine.WIDE_TAIL || (cp > ' '.code && cp !in WORD_DELIMITERS)

    companion object {
        // '/', '.', '-', '_', ':' and '~' count as word characters so paths and URLs select whole.
        private val WORD_DELIMITERS = "\"'`()[]{}<>|;,".map { it.code }.toSet()
    }
}
