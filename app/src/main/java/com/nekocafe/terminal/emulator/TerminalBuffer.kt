package com.nekocafe.terminal.emulator

/**
 * Style of a single cell, packed into one Long:
 *  bit 0-24  : foreground color (palette index 0..255, default, or truecolor)
 *  bit 25-49 : background color
 *  bit 50+   : attributes (bold, italic, underline, ...)
 */
object TextStyle {
    const val COLOR_FG = 256
    const val COLOR_BG = 257
    const val TRUECOLOR_FLAG = 0x1000000
    private const val MASK = 0x1FFFFFFL

    const val BOLD = 1
    const val DIM = 2
    const val ITALIC = 4
    const val UNDERLINE = 8
    const val INVERSE = 16
    const val HIDDEN = 32
    const val STRIKE = 64

    fun encode(fg: Int, bg: Int, attr: Int): Long =
        (fg.toLong() and MASK) or ((bg.toLong() and MASK) shl 25) or (attr.toLong() shl 50)

    fun fg(style: Long): Int = (style and MASK).toInt()
    fun bg(style: Long): Int = ((style ushr 25) and MASK).toInt()
    fun attr(style: Long): Int = (style ushr 50).toInt()

    val DEFAULT: Long = encode(COLOR_FG, COLOR_BG, 0)
}

/**
 * A single row of the terminal screen.
 *
 * A wide character (CJK, emoji) occupies two cells: the code point in the first ("head") cell
 * and [WIDE_TAIL] in the second. Joining code points of a grapheme cluster (ZWJ sequences,
 * skin tones, variation selectors, flag pairs) are kept in [extras] next to the head cell.
 */
class TerminalLine(cols: Int, style: Long) {
    var chars = IntArray(cols) { ' '.code }
        private set
    var styles = LongArray(cols) { style }
        private set
    /** Extra code points that follow chars[i] in the same cluster; allocated on first use. */
    private var extras: Array<String?>? = null
    /** true if this line continues (auto-wrap) onto the next line. */
    var wrapped = false

    val size: Int get() = chars.size

    fun extra(i: Int): String? = extras?.get(i)

    fun isWideHead(i: Int): Boolean = i + 1 < chars.size && chars[i + 1] == WIDE_TAIL && chars[i] != WIDE_TAIL

    fun setCell(i: Int, cp: Int, style: Long) {
        chars[i] = cp
        styles[i] = style
        extras?.set(i, null)
    }

    fun appendExtra(i: Int, cp: Int) {
        val e = extras ?: arrayOfNulls<String>(chars.size).also { extras = it }
        e[i] = (e[i] ?: "") + String(Character.toChars(cp))
    }

    /** Appends cell i (code point + cluster extras) to [sb]; tail cells add nothing. */
    fun appendCell(sb: StringBuilder, i: Int) {
        val cp = chars[i]
        if (cp == WIDE_TAIL) return
        sb.appendCodePoint(cp)
        extras?.get(i)?.let { sb.append(it) }
    }

    /** Moves [length] cells from [src] to [dst] within this line (like System.arraycopy). */
    fun copyCells(src: Int, dst: Int, length: Int) {
        if (length <= 0) return
        System.arraycopy(chars, src, chars, dst, length)
        System.arraycopy(styles, src, styles, dst, length)
        extras?.let { System.arraycopy(it, src, it, dst, length) }
    }

    fun clear(from: Int, to: Int, style: Long) {
        val end = minOf(to, chars.size)
        val e = extras
        for (i in maxOf(0, from) until end) {
            chars[i] = ' '.code
            styles[i] = style
            e?.set(i, null)
        }
    }

    /**
     * Repairs wide characters that lost one of their halves (after overwrites, erases,
     * insert/delete or a resize): the orphaned half becomes a blank cell.
     */
    fun sanitizeWide() {
        for (i in chars.indices) {
            val cp = chars[i]
            if (cp == WIDE_TAIL) {
                val head = if (i > 0) chars[i - 1] else WIDE_TAIL
                val validHead = head != WIDE_TAIL && (WcWidth.of(head) == 2 || WcWidth.isRegionalIndicator(head))
                if (!validHead) setCell(i, ' '.code, styles[i])
            } else if (WcWidth.of(cp) == 2 && !isWideHead(i)) {
                setCell(i, ' '.code, styles[i])
            }
        }
    }

    fun resize(newCols: Int) {
        if (newCols == chars.size) return
        val nc = IntArray(newCols) { ' '.code }
        val ns = LongArray(newCols) { TextStyle.DEFAULT }
        val n = minOf(newCols, chars.size)
        System.arraycopy(chars, 0, nc, 0, n)
        System.arraycopy(styles, 0, ns, 0, n)
        extras = extras?.let { old -> arrayOfNulls<String>(newCols).also { System.arraycopy(old, 0, it, 0, n) } }
        chars = nc
        styles = ns
        sanitizeWide()
    }

    fun isBlank(): Boolean {
        for (i in chars.indices) {
            if (chars[i] != ' '.code || TextStyle.bg(styles[i]) != TextStyle.COLOR_BG) return false
        }
        return true
    }

    fun text(trimEnd: Boolean = true): String {
        val sb = StringBuilder(chars.size)
        for (i in chars.indices) appendCell(sb, i)
        return if (trimEnd) sb.trimEnd().toString() else sb.toString()
    }

    companion object {
        /** Marker stored in the second cell of a wide character. */
        const val WIDE_TAIL = -1
    }
}

/** Visible rows plus scrollback history. */
class TerminalScreen(cols: Int, rows: Int, private val maxHistory: Int) {
    var cols = cols
        private set
    var rows = rows
        private set
    val lines = ArrayList<TerminalLine>(rows)
    val history = ArrayDeque<TerminalLine>()

    /**
     * How many lines the content has moved up (into history) so far; lines pulled back down
     * from history count negative. Lets the view keep a scrolled-back position and a text
     * selection anchored to the same text while new output arrives.
     */
    var linesMovedUp = 0L
        private set

    init {
        repeat(rows) { lines.add(TerminalLine(cols, TextStyle.DEFAULT)) }
    }

    operator fun get(row: Int): TerminalLine = lines[row]

    /** Negative index = history line (-1 is the most recent history line). */
    fun externalLine(index: Int): TerminalLine =
        if (index < 0) history[history.size + index] else lines[index]

    /** Scrolls region [top, bottom) up by one line. */
    fun scrollUp(top: Int, bottom: Int, style: Long, saveToHistory: Boolean) {
        val removed = lines.removeAt(top)
        if (saveToHistory && maxHistory > 0) {
            history.addLast(removed)
            if (history.size > maxHistory) history.removeFirst()
            linesMovedUp++
        }
        lines.add(bottom - 1, TerminalLine(cols, style))
    }

    /** Scrolls region [top, bottom) down by one line. */
    fun scrollDown(top: Int, bottom: Int, style: Long) {
        lines.removeAt(bottom - 1)
        lines.add(top, TerminalLine(cols, style))
    }

    fun clearAll(style: Long) {
        for (l in lines) {
            l.clear(0, cols, style)
            l.wrapped = false
        }
    }

    fun clearHistory() = history.clear()

    /** Resizes the screen and returns the new cursor row. */
    fun resize(newCols: Int, newRows: Int, cursorRow: Int): Int {
        var cr = cursorRow
        if (newCols != cols) {
            lines.forEach { it.resize(newCols) }
            history.forEach { it.resize(newCols) }
            cols = newCols
        }
        if (newRows < rows) {
            var toRemove = rows - newRows
            // First drop blank lines below the cursor.
            while (toRemove > 0 && lines.size - 1 > cr && lines.last().isBlank()) {
                lines.removeAt(lines.size - 1)
                toRemove--
            }
            // Move the rest from the top into history.
            while (toRemove > 0) {
                val l = lines.removeAt(0)
                if (maxHistory > 0) {
                    history.addLast(l)
                    if (history.size > maxHistory) history.removeFirst()
                }
                linesMovedUp++
                cr--
                toRemove--
            }
        } else if (newRows > rows) {
            var toAdd = newRows - rows
            while (toAdd > 0 && history.isNotEmpty()) {
                lines.add(0, history.removeLast())
                linesMovedUp--
                cr++
                toAdd--
            }
            while (toAdd > 0) {
                lines.add(TerminalLine(cols, TextStyle.DEFAULT))
                toAdd--
            }
        }
        rows = newRows
        return cr.coerceIn(0, rows - 1)
    }
}
