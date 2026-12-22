package com.nekocafe.terminal.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Rows of keys missing from phone keyboards: ESC, TAB, CTRL, ALT, arrows, etc.
 * The keys can be changed in Settings ([setRows]).
 */
class ExtraKeysView(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    fun interface Listener {
        fun onExtraKey(key: String)
    }

    var listener: Listener? = null

    private var ctrlOn = false
    private var altOn = false
    private val modifierButtons = HashMap<String, TextView>()
    private val repeatHandler = Handler(Looper.getMainLooper())

    private val repeatable = setOf("↑", "↓", "←", "→", "PGUP", "PGDN", "/", "-", "DEL", "BKSP")
    private var rows: List<List<String>> = emptyList()

    init {
        orientation = VERTICAL
        setBackgroundColor(CafeColors.ROAST)
        setRows(
            listOf(
                listOf("ESC", "/", "-", "HOME", "↑", "END", "PGUP"),
                listOf("TAB", "CTRL", "ALT", "←", "↓", "→", "PGDN"),
            )
        )
    }

    /** Shows these rows of keys (the names of special keys are listed in the usage guide). */
    fun setRows(newRows: List<List<String>>) {
        if (newRows == rows) return
        rows = newRows
        removeAllViews()
        modifierButtons.clear()
        ctrlOn = false
        altOn = false
        val rowHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 38f, resources.displayMetrics).toInt()
        for (row in rows) {
            val rowLayout = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (key in row) rowLayout.addView(createButton(key), LayoutParams(0, rowHeight, 1f))
            addView(rowLayout, LayoutParams(LayoutParams.MATCH_PARENT, rowHeight))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createButton(key: String): TextView {
        val tv = TextView(context).apply {
            text = key
            gravity = Gravity.CENTER
            setTextColor(CafeColors.CREAM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (key.length > 4) 11f else 14f)
            contentDescription = key
        }
        if (key == "CTRL" || key == "ALT") modifierButtons[key] = tv

        tv.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.setBackgroundColor(CafeColors.MOCHA)
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    press(key)
                    if (key in repeatable) {
                        repeatHandler.postDelayed(object : Runnable {
                            override fun run() {
                                press(key)
                                repeatHandler.postDelayed(this, 60)
                            }
                        }, 400)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    repeatHandler.removeCallbacksAndMessages(null)
                    refreshModifiers()
                    if (key != "CTRL" && key != "ALT") v.setBackgroundColor(Color.TRANSPARENT)
                }
            }
            true
        }
        return tv
    }

    private fun press(key: String) {
        when (key) {
            "CTRL" -> { ctrlOn = !ctrlOn; refreshModifiers() }
            "ALT" -> { altOn = !altOn; refreshModifiers() }
            else -> listener?.onExtraKey(key)
        }
    }

    private fun refreshModifiers() {
        modifierButtons["CTRL"]?.setBackgroundColor(if (ctrlOn) CafeColors.GINGER else Color.TRANSPARENT)
        modifierButtons["ALT"]?.setBackgroundColor(if (altOn) CafeColors.GINGER else Color.TRANSPARENT)
    }

    /** Reads the CTRL state and turns it off (applies to the next key only). */
    fun readCtrl(): Boolean {
        val v = ctrlOn
        if (v) { ctrlOn = false; refreshModifiers() }
        return v
    }

    fun readAlt(): Boolean {
        val v = altOn
        if (v) { altOn = false; refreshModifiers() }
        return v
    }
}
