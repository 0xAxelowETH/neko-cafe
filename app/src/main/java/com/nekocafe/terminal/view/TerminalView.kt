package com.nekocafe.terminal.view

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.InputType
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ActionMode
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.nekocafe.terminal.TerminalSession
import com.nekocafe.terminal.emulator.KeyHandler
import com.nekocafe.terminal.emulator.TerminalLine
import com.nekocafe.terminal.emulator.TerminalScreen
import com.nekocafe.terminal.emulator.TextStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** View that draws the emulator screen, forwards typing to the session and handles text selection. */
class TerminalView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    interface Listener {
        /** Show the app menu (new session, close session, reset, ...). */
        fun onShowMenu()
        fun onFinishedSessionEnter()
        /** Reads (and resets) the CTRL state of the extra keys row. */
        fun readCtrl(): Boolean
        fun readAlt(): Boolean
        /** A link (http/https URL) on the screen was tapped. */
        fun onLinkTapped(url: String) {}
        /**
         * Text with several lines is about to be pasted into a program that would run each line
         * as it arrives (no bracketed paste); call [proceed] to paste it.
         */
        fun confirmMultilinePaste(lines: Int, proceed: () -> Unit) = proceed()
    }

    var listener: Listener? = null

    var session: TerminalSession? = null
        set(value) {
            clearSelection()
            field = value
            topRow = 0
            scrollRemainder = 0f
            anchorScreen = null
            updateSize()
            invalidate()
        }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val bgPaint = Paint()
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CafeColors.GINGER }
    private var charWidth = 1f
    private var lineHeight = 1
    private var baselineOffset = 0
    /** 0 = at the bottom, negative = viewing history. */
    private var topRow = 0
    private var scrollRemainder = 0f
    private val runText = StringBuilder()
    /** Screen and its [TerminalScreen.linesMovedUp] at the last draw, to follow scrolled content. */
    private var anchorScreen: TerminalScreen? = null
    private var anchorMovedUp = 0L

    private val minTextSize = sp(6f)
    private val maxTextSize = sp(40f)

    // ---- selection state ----
    private val selection = TextSelection()
    private val handleRadius = dp(11f)
    /** 0 = none, 1 = start handle, 2 = end handle. */
    private var draggingHandle = 0
    private var actionMode: ActionMode? = null
    private var restartingActionMode = false

    val currentTextSize: Float get() = textPaint.textSize

    /** The text size before any zoom. */
    val defaultTextSize: Float get() = sp(13f)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        applyTextSize(defaultTextSize)
    }

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    /** The font for the terminal text (monospace). */
    fun setFont(typeface: Typeface) {
        textPaint.typeface = typeface
        applyTextSize(textPaint.textSize)
    }

    /** Makes the text bigger (> 1) or smaller (< 1), like pinch-to-zoom. */
    fun zoomBy(factor: Float) = applyTextSize(textPaint.textSize * factor)

    fun applyTextSize(px: Float) {
        textPaint.textSize = px.coerceIn(minTextSize, maxTextSize)
        charWidth = textPaint.measureText("M")
        lineHeight = ceil(textPaint.fontSpacing).toInt().coerceAtLeast(1)
        baselineOffset = ceil(-textPaint.ascent()).toInt()
        updateSize()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateSize()
    }

    private fun updateSize() {
        val s = session ?: return
        if (width == 0 || height == 0) return
        val cols = max(4, (width / charWidth).toInt())
        val rows = max(4, height / lineHeight)
        s.updateSize(cols, rows)
    }

    /** Called when the shell produced new output. */
    fun onScreenUpdated() {
        invalidate()
    }

    fun scrollToBottom() {
        if (topRow != 0) {
            topRow = 0
            invalidate()
        }
    }

    // ------------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Palette.BG)
        val emu = session?.emulator ?: return
        val screen = emu.screen
        followContent(screen)
        topRow = topRow.coerceIn(-screen.history.size, 0)

        for (r in 0 until emu.rows) {
            val lineIndex = topRow + r
            val line = screen.externalLine(lineIndex)
            val y = r * lineHeight
            val cursorCol = if (emu.cursorVisible && lineIndex == emu.cursorRow) emu.cursorCol else -1
            val n = min(emu.columns, line.size)
            var c = 0
            while (c < n) {
                val style = line.styles[c]
                val isCursor = c == cursorCol
                val selected = selection.contains(lineIndex, c)
                var end = c + 1
                if (isCursor) {
                    if (line.isWideHead(c) && c + 2 <= n) end = c + 2 // cursor covers the whole wide char
                } else {
                    while (end < n && end != cursorCol && line.styles[end] == style &&
                        selection.contains(lineIndex, end) == selected
                    ) end++
                }
                drawRun(canvas, line, c, end, style, isCursor, selected, y)
                c = end
            }
        }

        if (selection.active) drawHandles(canvas, emu.rows)
    }

    /**
     * New output moves older lines up into history. When the user has scrolled back, keep
     * showing the same lines instead of drifting, and keep a selection on the same text.
     */
    private fun followContent(screen: TerminalScreen) {
        if (screen !== anchorScreen) {
            // Another session or the alternate screen: the old coordinates mean nothing here.
            if (anchorScreen != null && selection.active) post { clearSelection() }
            anchorScreen = screen
            anchorMovedUp = screen.linesMovedUp
            return
        }
        val delta = (screen.linesMovedUp - anchorMovedUp).coerceIn(-1_000_000L, 1_000_000L).toInt()
        anchorMovedUp = screen.linesMovedUp
        if (delta == 0) return
        if (topRow < 0) topRow -= delta
        if (selection.active) {
            selection.shift(-delta, -screen.history.size)
            if (selection.active) actionMode?.invalidateContentRect() else post { clearSelection() }
        }
    }

    private fun drawRun(
        canvas: Canvas, line: TerminalLine, start: Int, end: Int, style: Long,
        cursor: Boolean, selected: Boolean, y: Int,
    ) {
        val attr = TextStyle.attr(style)
        var fgIndex = TextStyle.fg(style)
        if (attr and TextStyle.BOLD != 0 && fgIndex < 8) fgIndex += 8
        var fg = Palette.resolve(fgIndex)
        var bg = Palette.resolve(TextStyle.bg(style))
        if (attr and TextStyle.INVERSE != 0) {
            val t = fg; fg = bg; bg = t
        }
        if (cursor) {
            bg = Palette.CURSOR
            fg = Palette.BG
        } else if (selected) {
            bg = Palette.SELECTION
            fg = Palette.SELECTION_FG
        }
        if (attr and TextStyle.DIM != 0) fg = Palette.dim(fg)
        if (attr and TextStyle.HIDDEN != 0) fg = bg

        val left = start * charWidth
        if (bg != Palette.BG) {
            bgPaint.color = bg
            canvas.drawRect(left, y.toFloat(), end * charWidth, (y + lineHeight).toFloat(), bgPaint)
        }

        val underline = attr and TextStyle.UNDERLINE != 0
        val strike = attr and TextStyle.STRIKE != 0
        var hasText = underline || strike
        var allAscii = true
        for (i in start until end) {
            val ch = line.chars[i]
            if (ch != ' '.code && ch != TerminalLine.WIDE_TAIL) hasText = true
            if (ch < 32 || ch > 126 || line.extra(i) != null) allAscii = false
        }
        if (!hasText) return

        textPaint.color = fg
        textPaint.isFakeBoldText = attr and TextStyle.BOLD != 0
        textPaint.textSkewX = if (attr and TextStyle.ITALIC != 0) -0.25f else 0f
        textPaint.isUnderlineText = underline
        textPaint.isStrikeThruText = strike
        val baseline = (y + baselineOffset).toFloat()

        if (allAscii) {
            runText.setLength(0)
            for (i in start until end) runText.append(line.chars[i].toChar())
            canvas.drawText(runText, 0, runText.length, left, baseline, textPaint)
        } else {
            // Non-ASCII text is drawn cell by cell to keep columns aligned.
            for (i in start until end) {
                if (line.chars[i] == TerminalLine.WIDE_TAIL) continue
                runText.setLength(0)
                line.appendCell(runText, i)
                val cells = if (line.isWideHead(i)) 2 else 1
                drawCluster(canvas, i * charWidth, cells, y, baseline)
            }
        }
    }

    /** Draws [runText] into [cells] cells, shrinking glyphs (e.g. emoji) that would overflow. */
    private fun drawCluster(canvas: Canvas, x: Float, cells: Int, y: Int, baseline: Float) {
        val available = cells * charWidth
        val measured = textPaint.measureText(runText, 0, runText.length)
        if (measured <= available * 1.05f || measured <= 0f) {
            canvas.drawText(runText, 0, runText.length, x, baseline, textPaint)
            return
        }
        val scale = available / measured
        canvas.save()
        canvas.scale(scale, scale, x, y + lineHeight / 2f)
        canvas.drawText(runText, 0, runText.length, x, baseline, textPaint)
        canvas.restore()
    }

    /** Classic Android teardrop handles below the start and end of the selection. */
    private fun drawHandles(canvas: Canvas, rows: Int) {
        val r = handleRadius
        if (selection.startRow - topRow in 0 until rows) {
            val x = selection.startCol * charWidth
            val y = (selection.startRow - topRow + 1f) * lineHeight
            canvas.drawCircle(x - r, y + r, r, handlePaint)
            canvas.drawRect(x - r, y, x, y + r, handlePaint)
        }
        if (selection.endRow - topRow in 0 until rows) {
            val x = (selection.endCol + 1) * charWidth
            val y = (selection.endRow - topRow + 1f) * lineHeight
            canvas.drawCircle(x + r, y + r, r, handlePaint)
            canvas.drawRect(x, y, x + r, y + r, handlePaint)
        }
    }

    // ------------------------------------------------------------------
    // Touch
    // ------------------------------------------------------------------

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (!selection.active) {
                val url = linkAt(e.x, e.y)
                if (url != null) {
                    listener?.onLinkTapped(url)
                    return true
                }
            }
            performClick()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            startSelection(e.x, e.y)
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            doScroll(distanceY)
            return true
        }
    })

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            applyTextSize(textPaint.textSize * detector.scaleFactor)
            return true
        }
    })

    /** A tap (also from accessibility services): drop the selection, or show the keyboard. */
    override fun performClick(): Boolean {
        super.performClick()
        if (selection.active) {
            clearSelection()
        } else {
            requestFocus()
            showKeyboard()
        }
        return true
    }

    // Taps are recognized by the GestureDetector, which calls performClick() (onSingleTapUp).
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (selection.active && handleSelectionTouch(event)) return true
        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) gestureDetector.onTouchEvent(event)
        return true
    }

    private fun doScroll(dy: Float) {
        val s = session ?: return
        val emu = s.emulator ?: return
        scrollRemainder += dy
        val lines = (scrollRemainder / lineHeight).toInt()
        if (lines == 0) return
        scrollRemainder -= lines * lineHeight
        if (emu.isAltScreen && !selection.active) {
            // Full-screen programs (less, vim, ...): send arrow keys instead.
            val key = if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
            val code = KeyHandler.codeFor(key, false, false, false, emu.appCursorKeys) ?: return
            repeat(abs(lines)) { s.write(code) }
        } else {
            topRow = (topRow + lines).coerceIn(-emu.screen.history.size, 0)
            actionMode?.invalidateContentRect()
            invalidate()
        }
    }

    /** Shows the on-screen keyboard; an explicit request (flags 0), since the user tapped for it. */
    fun showKeyboard() {
        val imm = context.getSystemService(InputMethodManager::class.java)
        imm?.showSoftInput(this, 0)
    }

    // ------------------------------------------------------------------
    // Links
    // ------------------------------------------------------------------

    /** The URL shown at a point of the screen, if any (one screen line; no wrapped URLs). */
    private fun linkAt(x: Float, y: Float): String? {
        val emu = session?.emulator ?: return null
        val row = floor(y / lineHeight).toInt() + topRow
        if (row < -emu.screen.history.size || row >= emu.rows) return null
        val col = (x / charWidth).toInt()
        val line = emu.screen.externalLine(row)
        val text = StringBuilder()
        val columnOf = ArrayList<Int>()
        for (c in 0 until min(emu.columns, line.size)) {
            val before = text.length
            line.appendCell(text, c)
            repeat(text.length - before) { columnOf.add(c) }
        }
        for (m in URL_PATTERN.findAll(text)) {
            val url = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"')
            if (url.length < 10) continue
            val first = columnOf[m.range.first]
            val last = columnOf[m.range.first + url.length - 1]
            if (col in first..last) return url
        }
        return null
    }

    // ------------------------------------------------------------------
    // Text selection
    // ------------------------------------------------------------------

    private fun startSelection(x: Float, y: Float) {
        val emu = session?.emulator ?: return
        val row = (floor(y / lineHeight).toInt() + topRow).coerceIn(-emu.screen.history.size, emu.rows - 1)
        val col = (x / charWidth).toInt().coerceIn(0, emu.columns - 1)
        selection.selectWord(emu.screen, row, col)
        selection.snapToWideChars(emu.screen)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
        showSelectionToolbar()
    }

    fun selectAll() {
        val emu = session?.emulator ?: return
        selection.set(-emu.screen.history.size, 0, emu.rows - 1, emu.columns - 1)
        invalidate()
        actionMode?.invalidateContentRect() ?: showSelectionToolbar()
    }

    fun clearSelection() {
        if (!selection.active && actionMode == null) return
        selection.clear()
        draggingHandle = 0
        val mode = actionMode
        actionMode = null
        mode?.finish()
        invalidate()
    }

    /** Returns true if the touch was used to drag a selection handle. */
    private fun handleSelectionTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                draggingHandle = hitHandle(event.x, event.y)
                if (draggingHandle != 0) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    hideSelectionToolbar()
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> if (draggingHandle != 0) {
                dragHandle(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (draggingHandle != 0) {
                draggingHandle = 0
                showSelectionToolbar()
                return true
            }
        }
        return false
    }

    private fun hitHandle(x: Float, y: Float): Int {
        val emu = session?.emulator ?: return 0
        val r = handleRadius
        val touchSlop = r * 2.2f
        if (selection.endRow - topRow in 0 until emu.rows) {
            val cx = (selection.endCol + 1) * charWidth + r
            val cy = (selection.endRow - topRow + 1f) * lineHeight + r
            if (hypot(x - cx, y - cy) < touchSlop) return 2
        }
        if (selection.startRow - topRow in 0 until emu.rows) {
            val cx = selection.startCol * charWidth - r
            val cy = (selection.startRow - topRow + 1f) * lineHeight + r
            if (hypot(x - cx, y - cy) < touchSlop) return 1
        }
        return 0
    }

    private fun dragHandle(x: Float, y: Float) {
        val emu = session?.emulator ?: return
        val history = emu.screen.history.size

        // Auto-scroll when a handle is dragged to the top or bottom edge.
        if (y < lineHeight && topRow > -history) topRow--
        else if (y > height - lineHeight && topRow < 0) topRow++

        // The finger sits on the handle, which hangs below the text line.
        val row = (floor((y - handleRadius - lineHeight * 0.5f) / lineHeight).toInt() + topRow)
            .coerceIn(-history, emu.rows - 1)

        var sRow = selection.startRow
        var sCol = selection.startCol
        var eRow = selection.endRow
        var eCol = selection.endCol
        if (draggingHandle == 1) {
            sRow = row
            sCol = ((x + handleRadius) / charWidth).roundToInt().coerceIn(0, emu.columns - 1)
        } else {
            eRow = row
            eCol = (((x - handleRadius) / charWidth).roundToInt() - 1).coerceIn(0, emu.columns - 1)
        }
        // If the handles crossed, the dragged handle becomes the other end.
        if (sRow > eRow || (sRow == eRow && sCol > eCol)) draggingHandle = 3 - draggingHandle
        selection.set(sRow, sCol, eRow, eCol)
        selection.snapToWideChars(emu.screen)
        invalidate()
    }

    private fun selectedText(): String {
        val emu = session?.emulator ?: return ""
        return selection.text(emu.screen)
    }

    private fun copySelection() {
        val text = selectedText()
        clearSelection()
        if (text.isEmpty()) return
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("terminal", text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    fun pasteFromClipboard() {
        val cm = context.getSystemService(ClipboardManager::class.java)
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (text.isNullOrEmpty()) {
            Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
        } else {
            paste(text)
        }
    }

    private fun hideSelectionToolbar() {
        val mode = actionMode ?: return
        restartingActionMode = true
        actionMode = null
        mode.finish()
        restartingActionMode = false
    }

    private fun showSelectionToolbar() {
        hideSelectionToolbar()
        actionMode = startActionMode(selectionCallback, ActionMode.TYPE_FLOATING)
    }

    private val selectionCallback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.add(Menu.NONE, MENU_COPY, 0, "Copy")
            menu.add(Menu.NONE, MENU_PASTE, 1, "Paste")
            menu.add(Menu.NONE, MENU_SELECT_ALL, 2, "Select all")
            menu.add(Menu.NONE, MENU_MORE, 3, "More…")
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                MENU_COPY -> copySelection()
                MENU_PASTE -> {
                    clearSelection()
                    pasteFromClipboard()
                }
                MENU_SELECT_ALL -> selectAll()
                MENU_MORE -> {
                    clearSelection()
                    listener?.onShowMenu()
                }
                else -> return false
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            if (actionMode === mode) actionMode = null
            // Closed by the system (e.g. Back pressed): drop the selection too.
            if (!restartingActionMode && draggingHandle == 0 && selection.active) {
                selection.clear()
                invalidate()
            }
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            val emu = session?.emulator
            if (emu == null || !selection.active) {
                outRect.set(0, 0, width, height)
                return
            }
            val firstVisible = max(selection.startRow, topRow)
            val lastVisible = min(selection.endRow, topRow + emu.rows - 1)
            val top = (firstVisible - topRow) * lineHeight
            val bottom = (lastVisible - topRow + 1) * lineHeight + (handleRadius * 2).toInt()
            if (selection.startRow == selection.endRow) {
                outRect.set(
                    (selection.startCol * charWidth).toInt(), top,
                    ((selection.endCol + 1) * charWidth).toInt(), bottom,
                )
            } else {
                outRect.set(0, top, width, bottom)
            }
        }
    }

    // ------------------------------------------------------------------
    // Keyboard
    // ------------------------------------------------------------------

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_ACTION_NONE

        return object : BaseInputConnection(this, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                super.commitText(text, newCursorPosition)
                flush()
                return true
            }

            override fun finishComposingText(): Boolean {
                super.finishComposingText()
                flush()
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val del = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)
                for (i in 0 until beforeLength) sendKeyEvent(del)
                return super.deleteSurroundingText(beforeLength, afterLength)
            }

            private fun flush() {
                val e = editable ?: return
                if (e.isNotEmpty()) {
                    sendText(e.toString())
                    e.clear()
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK ||
            keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            return super.onKeyDown(keyCode, event)
        }
        val s = session ?: return super.onKeyDown(keyCode, event)
        if (!s.isRunning) {
            if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                listener?.onFinishedSessionEnter()
            }
            return true
        }
        val emu = s.emulator ?: return true

        val ctrl = event.isCtrlPressed or (listener?.readCtrl() == true)
        val alt = event.isAltPressed or (listener?.readAlt() == true)

        val code = KeyHandler.codeFor(keyCode, event.isShiftPressed, alt, ctrl, emu.appCursorKeys)
        if (code != null) {
            clearSelection()
            s.write(code)
            scrollToBottom()
            return true
        }

        val meta = event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv()
        val cp = event.getUnicodeChar(meta)
        if (cp == 0) return super.onKeyDown(keyCode, event)
        if (cp and KeyCharacterMap.COMBINING_ACCENT != 0) return true
        sendCodePoint(cp, ctrl, alt)
        return true
    }

    /** Text from the on-screen keyboard. */
    fun sendText(text: String) {
        val s = session ?: return
        if (!s.isRunning) {
            if (text.contains('\n')) listener?.onFinishedSessionEnter()
            return
        }
        val ctrl = listener?.readCtrl() == true
        val alt = listener?.readAlt() == true
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            sendCodePoint(cp, ctrl, alt)
            i += Character.charCount(cp)
        }
    }

    /** Special keys from the extra keys row (ESC, TAB, arrows, ...). */
    fun sendKeyCode(keyCode: Int) {
        val s = session ?: return
        if (!s.isRunning) return
        val emu = s.emulator ?: return
        val ctrl = listener?.readCtrl() == true
        val alt = listener?.readAlt() == true
        clearSelection()
        KeyHandler.codeFor(keyCode, false, alt, ctrl, emu.appCursorKeys)?.let { s.write(it) }
        scrollToBottom()
    }

    private fun sendCodePoint(codePoint: Int, ctrl: Boolean, alt: Boolean) {
        val s = session ?: return
        var cp = codePoint
        if (cp == '\n'.code) cp = '\r'.code
        if (ctrl) cp = KeyHandler.applyCtrl(cp)
        clearSelection()
        s.writeCodePoint(alt, cp)
        scrollToBottom()
    }

    fun paste(text: String) {
        val s = session ?: return
        val emu = s.emulator ?: return
        // No escape sequences from the clipboard: "ESC[201~" inside the text would end a
        // bracketed paste early and let the rest run as typed commands.
        val clean = text.replace("\u001b", "")
        val lines = clean.trimEnd('\n', '\r').count { it == '\n' } + 1
        val doPaste = {
            var t = clean.replace("\r\n", "\r").replace('\n', '\r')
            if (emu.bracketedPaste) t = "\u001b[200~$t\u001b[201~"
            clearSelection()
            s.write(t)
            scrollToBottom()
        }
        if (lines > 1 && !emu.bracketedPaste) listener?.confirmMultilinePaste(lines, doPaste) ?: doPaste() else doPaste()
    }

    /** All text (history + screen) for copying. */
    fun transcriptText(): String {
        val emu = session?.emulator ?: return ""
        val screen = emu.screen
        val sb = StringBuilder()
        for (i in -screen.history.size until emu.rows) {
            val line = screen.externalLine(i)
            sb.append(line.text(trimEnd = !line.wrapped))
            if (!line.wrapped) sb.append('\n')
        }
        return sb.toString().trimEnd()
    }

    companion object {
        private const val MENU_COPY = 1
        private const val MENU_PASTE = 2
        private const val MENU_SELECT_ALL = 3
        private const val MENU_MORE = 4
        private val URL_PATTERN = Regex("""https?://[^\s<>"'`]+""")
    }
}
