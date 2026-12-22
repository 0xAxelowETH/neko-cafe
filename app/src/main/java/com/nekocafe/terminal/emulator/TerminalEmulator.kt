package com.nekocafe.terminal.emulator

import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * xterm-style terminal emulator: consumes program output bytes and
 * updates the screen (text, colors, cursor position, etc).
 *
 * @param reply called when the terminal must answer the program (e.g. cursor position report).
 */
class TerminalEmulator(columns: Int, rows: Int, private val reply: (ByteArray) -> Unit) {

    var onTitleChanged: ((String) -> Unit)? = null
    var onBell: (() -> Unit)? = null

    var columns = columns
        private set
    var rows = rows
        private set

    private val mainScreen = TerminalScreen(columns, rows, HISTORY_SIZE)
    private val altScreen = TerminalScreen(columns, rows, 0)
    var screen: TerminalScreen = mainScreen
        private set
    val isAltScreen: Boolean get() = screen === altScreen

    var cursorRow = 0
        private set
    var cursorCol = 0
        private set
    var cursorVisible = true
        private set
    var appCursorKeys = false
        private set
    var bracketedPaste = false
        private set
    var title = ""
        private set

    private var autoWrap = true
    private var originMode = false
    private var insertMode = false
    private var aboutToWrap = false
    private var scrollTop = 0
    private var scrollBottom = rows // exclusive

    private var fg = TextStyle.COLOR_FG
    private var bg = TextStyle.COLOR_BG
    private var attr = 0
    private val style: Long get() = TextStyle.encode(fg, bg, attr)
    private val eraseStyle: Long get() = TextStyle.encode(TextStyle.COLOR_FG, bg, 0)

    private var savedRow = 0
    private var savedCol = 0
    private var savedFg = TextStyle.COLOR_FG
    private var savedBg = TextStyle.COLOR_BG
    private var savedAttr = 0

    private var lastPrinted = ' '.code
    /** Cell that received the last printed character, so joining code points can attach to it. */
    private var lastCellLine: TerminalLine? = null
    private var lastCellCol = 0
    /** true after a zero width joiner: the next character joins the same cluster. */
    private var joinNext = false

    // ---- parser state ----
    private var state = STATE_NORMAL
    private var utf8Remaining = 0
    private var utf8Code = 0
    /** Smallest code point the current sequence may encode (anything lower is an overlong form). */
    private var utf8Min = 0
    private val params = IntArray(MAX_PARAMS)
    private var nParams = 0
    private var curParam = -1
    /** Bit i set: params[i] is a sub-parameter, i.e. it followed a ':' ("38:2:255:0:0"). */
    private var subParamMask = 0
    private var nextIsSubParam = false
    private var privateMark = 0
    private var intermediate = 0
    private val oscBuffer = ByteArrayOutputStream()
    private var ignoreString = false

    fun append(data: ByteArray, length: Int = data.size) {
        for (i in 0 until length) processByte(data[i].toInt() and 0xFF)
    }

    fun appendText(text: String) {
        val b = text.toByteArray(Charsets.UTF_8)
        append(b, b.size)
    }

    fun resize(newCols: Int, newRows: Int) {
        if (newCols == columns && newRows == rows) return
        if (screen === mainScreen) {
            cursorRow = mainScreen.resize(newCols, newRows, cursorRow)
            altScreen.resize(newCols, newRows, 0)
        } else {
            cursorRow = altScreen.resize(newCols, newRows, cursorRow)
            savedRow = mainScreen.resize(newCols, newRows, savedRow)
        }
        columns = newCols
        rows = newRows
        scrollTop = 0
        scrollBottom = newRows
        cursorCol = min(cursorCol, newCols - 1)
        savedCol = min(savedCol, newCols - 1)
        aboutToWrap = false
    }

    fun reset() {
        fg = TextStyle.COLOR_FG; bg = TextStyle.COLOR_BG; attr = 0
        screen = mainScreen
        mainScreen.clearAll(TextStyle.DEFAULT)
        mainScreen.clearHistory()
        altScreen.clearAll(TextStyle.DEFAULT)
        cursorRow = 0; cursorCol = 0
        scrollTop = 0; scrollBottom = rows
        autoWrap = true; originMode = false; insertMode = false; aboutToWrap = false
        cursorVisible = true; appCursorKeys = false; bracketedPaste = false
        state = STATE_NORMAL
        utf8Remaining = 0
        breakCluster()
    }

    // ------------------------------------------------------------------
    // Parser
    // ------------------------------------------------------------------

    private fun processByte(b: Int) {
        when (state) {
            STATE_NORMAL -> processNormal(b)
            STATE_ESC -> processEsc(b)
            STATE_CSI -> processCsi(b)
            STATE_OSC -> when (b) {
                0x07 -> { finishOsc(); state = STATE_NORMAL }
                0x1B -> state = STATE_OSC_ESC
                else -> if (oscBuffer.size() < 8192) oscBuffer.write(b)
            }
            STATE_OSC_ESC -> {
                finishOsc()
                state = STATE_NORMAL
                if (b != '\\'.code) processEsc(b)
            }
            STATE_SKIP_ONE -> state = STATE_NORMAL
        }
    }

    private fun processNormal(b: Int) {
        if (utf8Remaining > 0) {
            if (b and 0xC0 == 0x80) {
                utf8Code = (utf8Code shl 6) or (b and 0x3F)
                utf8Remaining--
                if (utf8Remaining == 0) printChar(validCodePoint(utf8Code))
                return
            }
            utf8Remaining = 0
            printChar(REPLACEMENT_CHAR)
        }
        when {
            b < 0x20 || b == 0x7F -> control(b)
            b < 0x80 -> printChar(b)
            b and 0xE0 == 0xC0 -> { utf8Code = b and 0x1F; utf8Remaining = 1; utf8Min = 0x80 }
            b and 0xF0 == 0xE0 -> { utf8Code = b and 0x0F; utf8Remaining = 2; utf8Min = 0x800 }
            b and 0xF8 == 0xF0 -> { utf8Code = b and 0x07; utf8Remaining = 3; utf8Min = 0x10000 }
            else -> printChar(REPLACEMENT_CHAR)
        }
    }

    /**
     * Invalid UTF-8 (overlong forms, surrogates, values above U+10FFFF, e.g. from `cat` on a
     * binary file) becomes U+FFFD. Storing such values would crash text drawing and copying.
     */
    private fun validCodePoint(cp: Int): Int =
        if (cp < utf8Min || cp > 0x10FFFF || cp in 0xD800..0xDFFF) REPLACEMENT_CHAR else cp

    private fun control(b: Int) {
        breakCluster()
        when (b) {
            0x07 -> onBell?.invoke()
            0x08 -> {
                aboutToWrap = false
                if (cursorCol > 0) cursorCol--
            }
            0x09 -> cursorCol = min(columns - 1, (cursorCol / 8 + 1) * 8)
            0x0A, 0x0B, 0x0C -> lineFeed()
            0x0D -> { cursorCol = 0; aboutToWrap = false }
            0x1B -> state = STATE_ESC
            else -> {}
        }
    }

    private fun processEsc(b: Int) {
        breakCluster()
        state = STATE_NORMAL
        when (b.toChar()) {
            '[' -> {
                nParams = 0; curParam = -1; privateMark = 0; intermediate = 0
                subParamMask = 0; nextIsSubParam = false
                state = STATE_CSI
            }
            ']' -> { oscBuffer.reset(); ignoreString = false; state = STATE_OSC }
            'P', 'X', '^', '_' -> { oscBuffer.reset(); ignoreString = true; state = STATE_OSC }
            '(', ')', '*', '+', '-', '.', '/', '#', '%', ' ' -> state = STATE_SKIP_ONE
            '7' -> saveCursor()
            '8' -> restoreCursor()
            'D' -> lineFeed()
            'E' -> { cursorCol = 0; lineFeed() }
            'M' -> reverseIndex()
            'c' -> reset()
            '\u001b' -> state = STATE_ESC
            else -> {} // '=', '>' (keypad mode) and others are ignored
        }
    }

    private fun processCsi(b: Int) {
        when (b) {
            in 0x30..0x39 -> curParam = min((if (curParam < 0) 0 else curParam) * 10 + (b - 0x30), 99999)
            0x3A, 0x3B -> {
                pushParam()
                nextIsSubParam = b == 0x3A
            }
            0x3C, 0x3D, 0x3E, 0x3F -> privateMark = b
            in 0x20..0x2F -> intermediate = b
            in 0x40..0x7E -> {
                if (curParam >= 0 || nParams > 0) pushParam()
                state = STATE_NORMAL
                dispatchCsi(b)
            }
            0x1B -> state = STATE_ESC
            0x18, 0x1A -> state = STATE_NORMAL
            else -> if (b < 0x20) control(b)
        }
    }

    private fun pushParam() {
        if (nParams < MAX_PARAMS) {
            if (nextIsSubParam) subParamMask = subParamMask or (1 shl nParams)
            params[nParams++] = curParam
        }
        curParam = -1
    }

    private fun isSubParam(i: Int): Boolean = i in 0 until nParams && (subParamMask and (1 shl i)) != 0

    private fun param(i: Int, def: Int): Int {
        val v = if (i < nParams) params[i] else -1
        return if (v < 0) def else v
    }

    private fun param1(i: Int): Int = max(1, param(i, 1))

    private fun finishOsc() {
        if (!ignoreString) {
            val s = String(oscBuffer.toByteArray(), Charsets.UTF_8)
            val sep = s.indexOf(';')
            if (sep > 0) {
                when (s.substring(0, sep).toIntOrNull()) {
                    0, 2 -> {
                        title = cleanTitle(s.substring(sep + 1))
                        onTitleChanged?.invoke(title)
                    }
                }
            }
        }
        oscBuffer.reset()
    }

    // ------------------------------------------------------------------
    // CSI commands
    // ------------------------------------------------------------------

    private fun dispatchCsi(b: Int) {
        breakCluster()
        val c = b.toChar()
        if (privateMark == '?'.code) {
            when (c) {
                'h' -> for (i in 0 until max(1, nParams)) setDecMode(param(i, 0), true)
                'l' -> for (i in 0 until max(1, nParams)) setDecMode(param(i, 0), false)
            }
            return
        }
        if (privateMark != 0) {
            if (c == 'c' && privateMark == '>'.code) sendReply("\u001b[>1;10;0c")
            return
        }
        if (intermediate != 0) {
            if (intermediate == '!'.code && c == 'p') softReset()
            return // e.g. "CSI n SP q" (cursor shape) is ignored
        }

        when (c) {
            '@' -> insertChars(param1(0))
            'A' -> {
                val top = if (cursorRow >= scrollTop) scrollTop else 0
                setCursor(max(top, cursorRow - param1(0)), cursorCol)
            }
            'B', 'e' -> {
                val bottom = if (cursorRow < scrollBottom) scrollBottom - 1 else rows - 1
                setCursor(min(bottom, cursorRow + param1(0)), cursorCol)
            }
            'C', 'a' -> setCursor(cursorRow, cursorCol + param1(0))
            'D' -> setCursor(cursorRow, cursorCol - param1(0))
            'E' -> setCursor(cursorRow + param1(0), 0)
            'F' -> setCursor(cursorRow - param1(0), 0)
            'G', '`' -> setCursor(cursorRow, param1(0) - 1)
            'H', 'f' -> {
                var row = param1(0) - 1
                if (originMode) row = (row + scrollTop).coerceIn(scrollTop, scrollBottom - 1)
                setCursor(row, param1(1) - 1)
            }
            'd' -> setCursor(param1(0) - 1, cursorCol)
            'I' -> repeat(param1(0)) { cursorCol = min(columns - 1, (cursorCol / 8 + 1) * 8) }
            'Z' -> repeat(param1(0)) { cursorCol = max(0, ((cursorCol - 1) / 8) * 8) }
            'J' -> eraseInDisplay(param(0, 0))
            'K' -> eraseInLine(param(0, 0))
            'L' -> if (cursorRow in scrollTop until scrollBottom) {
                repeat(min(param1(0), scrollBottom - cursorRow)) {
                    screen.scrollDown(cursorRow, scrollBottom, eraseStyle)
                }
                cursorCol = 0
            }
            'M' -> if (cursorRow in scrollTop until scrollBottom) {
                repeat(min(param1(0), scrollBottom - cursorRow)) {
                    screen.scrollUp(cursorRow, scrollBottom, eraseStyle, false)
                }
                cursorCol = 0
            }
            'P' -> deleteChars(param1(0))
            'X' -> {
                screen[cursorRow].clear(cursorCol, cursorCol + param1(0), eraseStyle)
                screen[cursorRow].sanitizeWide()
            }
            'S' -> repeat(param1(0)) { screen.scrollUp(scrollTop, scrollBottom, eraseStyle, false) }
            'T' -> if (nParams <= 1) repeat(param1(0)) { screen.scrollDown(scrollTop, scrollBottom, eraseStyle) }
            'b' -> repeat(param1(0)) { printChar(lastPrinted) }
            'c' -> if (param(0, 0) == 0) sendReply("\u001b[?1;2c")
            'm' -> selectGraphicRendition()
            'n' -> when (param(0, 0)) {
                5 -> sendReply("\u001b[0n")
                6 -> sendReply("\u001b[${cursorRow + 1};${cursorCol + 1}R")
            }
            'r' -> {
                val top = param1(0) - 1
                val bottom = min(param(1, rows), rows)
                if (top < bottom - 1) {
                    scrollTop = top
                    scrollBottom = bottom
                    setCursor(if (originMode) scrollTop else 0, 0)
                }
            }
            's' -> saveCursor()
            'u' -> restoreCursor()
            'h' -> for (i in 0 until nParams) if (param(i, 0) == 4) insertMode = true
            'l' -> for (i in 0 until nParams) if (param(i, 0) == 4) insertMode = false
            't' -> if (param(0, 0) == 18) sendReply("\u001b[8;$rows;${columns}t")
            else -> {}
        }
    }

    private fun setDecMode(mode: Int, on: Boolean) {
        when (mode) {
            1 -> appCursorKeys = on
            6 -> { originMode = on; setCursor(if (on) scrollTop else 0, 0) }
            7 -> autoWrap = on
            25 -> cursorVisible = on
            47, 1047 -> switchScreen(on, false)
            1049 -> switchScreen(on, true)
            2004 -> bracketedPaste = on
        }
    }

    private fun switchScreen(alt: Boolean, saveRestoreCursor: Boolean) {
        if (alt == isAltScreen) return
        if (alt) {
            if (saveRestoreCursor) saveCursor()
            screen = altScreen
            altScreen.clearAll(eraseStyle)
        } else {
            screen = mainScreen
            if (saveRestoreCursor) restoreCursor()
        }
    }

    private fun selectGraphicRendition() {
        if (nParams == 0) {
            fg = TextStyle.COLOR_FG; bg = TextStyle.COLOR_BG; attr = 0
            return
        }
        var i = 0
        while (i < nParams) {
            val code = param(i, 0)
            // Sub-parameters ("38:2::255:0:0", "4:3") belong to this code.
            var subEnd = i + 1
            while (isSubParam(subEnd)) subEnd++
            if (subEnd > i + 1) {
                selectWithSubParams(code, i + 1, subEnd)
                i = subEnd
                continue
            }
            when (code) {
                0 -> { fg = TextStyle.COLOR_FG; bg = TextStyle.COLOR_BG; attr = 0 }
                1 -> attr = attr or TextStyle.BOLD
                2 -> attr = attr or TextStyle.DIM
                3 -> attr = attr or TextStyle.ITALIC
                4, 21 -> attr = attr or TextStyle.UNDERLINE
                7 -> attr = attr or TextStyle.INVERSE
                8 -> attr = attr or TextStyle.HIDDEN
                9 -> attr = attr or TextStyle.STRIKE
                22 -> attr = attr and (TextStyle.BOLD or TextStyle.DIM).inv()
                23 -> attr = attr and TextStyle.ITALIC.inv()
                24 -> attr = attr and TextStyle.UNDERLINE.inv()
                27 -> attr = attr and TextStyle.INVERSE.inv()
                28 -> attr = attr and TextStyle.HIDDEN.inv()
                29 -> attr = attr and TextStyle.STRIKE.inv()
                in 30..37 -> fg = code - 30
                39 -> fg = TextStyle.COLOR_FG
                in 40..47 -> bg = code - 40
                49 -> bg = TextStyle.COLOR_BG
                in 90..97 -> fg = code - 90 + 8
                in 100..107 -> bg = code - 100 + 8
                38, 48, 58 -> { // 58 = underline color: parsed so its numbers aren't misread, not drawn
                    var color = -1
                    when (param(i + 1, -1)) {
                        5 -> {
                            color = param(i + 2, 0) and 0xFF
                            i += 2
                        }
                        2 -> {
                            val r = param(i + 2, 0) and 0xFF
                            val g = param(i + 3, 0) and 0xFF
                            val bl = param(i + 4, 0) and 0xFF
                            color = TextStyle.TRUECOLOR_FLAG or (r shl 16) or (g shl 8) or bl
                            i += 4
                        }
                    }
                    if (color >= 0) {
                        if (code == 38) fg = color else if (code == 48) bg = color
                    }
                }
            }
            i++
        }
    }

    /**
     * An SGR code with ':' sub-parameters in params[from until to], e.g.
     * "38:5:208", "38:2:R:G:B" or "38:2:<colorspace>:R:G:B" (ITU T.416), "4:3" (curly underline).
     */
    private fun selectWithSubParams(code: Int, from: Int, to: Int) {
        val n = to - from
        when (code) {
            38, 48, 58 -> {
                val color = when (param(from, -1)) {
                    5 -> if (n >= 2) param(from + 1, 0) and 0xFF else -1
                    2 -> if (n >= 4) {
                        // The last three values are R, G, B; an optional color space id comes before.
                        val r = param(to - 3, 0) and 0xFF
                        val g = param(to - 2, 0) and 0xFF
                        val b = param(to - 1, 0) and 0xFF
                        TextStyle.TRUECOLOR_FLAG or (r shl 16) or (g shl 8) or b
                    } else -1
                    else -> -1
                }
                if (color >= 0) {
                    if (code == 38) fg = color else if (code == 48) bg = color
                }
            }
            4 -> attr = if (param(from, 1) == 0) attr and TextStyle.UNDERLINE.inv() else attr or TextStyle.UNDERLINE
            else -> {} // unknown sub-parameters are ignored together with their code
        }
    }

    // ------------------------------------------------------------------
    // Screen operations
    // ------------------------------------------------------------------

    private fun printChar(cp: Int) {
        val width = WcWidth.of(cp)

        // Joining code points (ZWJ sequences, skin tones, variation selectors, combining
        // marks) belong to the previous character's cluster instead of taking a cell.
        if (width == 0 || joinNext) {
            val attached = appendToLastCell(cp)
            joinNext = attached && cp == WcWidth.ZERO_WIDTH_JOINER
            if (attached || width == 0) return
        }
        // The second regional indicator of a pair forms a flag with the first one.
        if (WcWidth.isRegionalIndicator(cp) && completeFlag(cp)) return

        lastPrinted = cp
        if (aboutToWrap && autoWrap) {
            screen[cursorRow].wrapped = true
            cursorCol = 0
            lineFeed()
        }
        // A wide character that doesn't fit on the last column wraps to the next line.
        if (width == 2 && cursorCol == columns - 1) {
            if (autoWrap) {
                screen[cursorRow].clear(cursorCol, columns, eraseStyle)
                screen[cursorRow].wrapped = true
                cursorCol = 0
                lineFeed()
            } else {
                cursorCol = max(0, columns - 2)
            }
        }

        val line = screen[cursorRow]
        // Only repair the line when this write overlaps part of an existing wide character.
        val overlapsWide = insertMode ||
            line.chars[cursorCol] == TerminalLine.WIDE_TAIL || line.isWideHead(cursorCol) ||
            (width == 2 && line.isWideHead(cursorCol + 1))
        if (insertMode) {
            val n = columns - cursorCol - width
            if (n > 0) line.copyCells(cursorCol, cursorCol + width, n)
        }
        line.setCell(cursorCol, cp, style)
        if (width == 2 && cursorCol + 1 < columns) line.setCell(cursorCol + 1, TerminalLine.WIDE_TAIL, style)
        if (overlapsWide) line.sanitizeWide()
        lastCellLine = line
        lastCellCol = cursorCol

        val next = cursorCol + width
        if (next >= columns) {
            cursorCol = columns - 1
            aboutToWrap = autoWrap
        } else {
            cursorCol = next
        }
    }

    private fun breakCluster() {
        lastCellLine = null
        joinNext = false
    }

    private fun appendToLastCell(cp: Int): Boolean {
        val line = lastCellLine ?: return false
        if (lastCellCol >= line.size || line.chars[lastCellCol] == TerminalLine.WIDE_TAIL) return false
        line.appendExtra(lastCellCol, cp)
        return true
    }

    /** Joins a second regional indicator onto the previous one and makes the flag two cells wide. */
    private fun completeFlag(cp: Int): Boolean {
        val line = lastCellLine ?: return false
        val col = lastCellCol
        if (col >= line.size || !WcWidth.isRegionalIndicator(line.chars[col])) return false
        if (line.extra(col) != null || line.isWideHead(col)) return false
        line.appendExtra(col, cp)
        if (line === screen[cursorRow] && !aboutToWrap && cursorCol == col + 1) {
            line.setCell(cursorCol, TerminalLine.WIDE_TAIL, line.styles[col])
            if (cursorCol >= columns - 1) aboutToWrap = autoWrap else cursorCol++
        }
        return true
    }

    private fun lineFeed() {
        aboutToWrap = false
        if (cursorRow == scrollBottom - 1) {
            screen.scrollUp(scrollTop, scrollBottom, eraseStyle, scrollTop == 0 && !isAltScreen)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        aboutToWrap = false
        if (cursorRow == scrollTop) {
            screen.scrollDown(scrollTop, scrollBottom, eraseStyle)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun setCursor(row: Int, col: Int) {
        cursorRow = row.coerceIn(0, rows - 1)
        cursorCol = col.coerceIn(0, columns - 1)
        aboutToWrap = false
    }

    private fun eraseInDisplay(mode: Int) {
        val es = eraseStyle
        when (mode) {
            0 -> {
                screen[cursorRow].clear(cursorCol, columns, es)
                screen[cursorRow].sanitizeWide()
                for (r in cursorRow + 1 until rows) screen[r].clear(0, columns, es)
            }
            1 -> {
                for (r in 0 until cursorRow) screen[r].clear(0, columns, es)
                screen[cursorRow].clear(0, cursorCol + 1, es)
                screen[cursorRow].sanitizeWide()
            }
            2 -> screen.clearAll(es)
            3 -> screen.clearHistory()
        }
    }

    private fun eraseInLine(mode: Int) {
        val line = screen[cursorRow]
        val es = eraseStyle
        when (mode) {
            0 -> line.clear(cursorCol, columns, es)
            1 -> line.clear(0, cursorCol + 1, es)
            2 -> line.clear(0, columns, es)
        }
        line.sanitizeWide()
    }

    private fun insertChars(count: Int) {
        val line = screen[cursorRow]
        val n = min(count, columns - cursorCol)
        line.copyCells(cursorCol, cursorCol + n, columns - cursorCol - n)
        line.clear(cursorCol, cursorCol + n, eraseStyle)
        line.sanitizeWide()
    }

    private fun deleteChars(count: Int) {
        val line = screen[cursorRow]
        val n = min(count, columns - cursorCol)
        line.copyCells(cursorCol + n, cursorCol, columns - cursorCol - n)
        line.clear(columns - n, columns, eraseStyle)
        line.sanitizeWide()
    }

    private fun saveCursor() {
        savedRow = cursorRow; savedCol = cursorCol
        savedFg = fg; savedBg = bg; savedAttr = attr
    }

    private fun restoreCursor() {
        fg = savedFg; bg = savedBg; attr = savedAttr
        setCursor(savedRow, savedCol)
    }

    private fun softReset() {
        fg = TextStyle.COLOR_FG; bg = TextStyle.COLOR_BG; attr = 0
        scrollTop = 0; scrollBottom = rows
        originMode = false; insertMode = false; autoWrap = true
        cursorVisible = true; appCursorKeys = false
    }

    /**
     * A program sets the title freely; it is shown in the tabs and menus, so keep it to one
     * short line without control characters or direction overrides that could disguise text.
     */
    private fun cleanTitle(raw: String): String =
        raw.replace(Regex("[\\u0000-\\u001f\\u007f-\\u009f\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]"), "")
            .trim().take(MAX_TITLE)

    private fun sendReply(s: String) = reply(s.toByteArray(Charsets.UTF_8))

    companion object {
        const val HISTORY_SIZE = 3000
        private const val MAX_PARAMS = 32
        private const val REPLACEMENT_CHAR = 0xFFFD

        private const val STATE_NORMAL = 0
        private const val STATE_ESC = 1
        private const val STATE_CSI = 2
        private const val MAX_TITLE = 120
        private const val STATE_OSC = 3
        private const val STATE_OSC_ESC = 4
        private const val STATE_SKIP_ONE = 5
    }
}
