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

/** Two rows of keys missing from phone keyboards: ESC, TAB, CTRL, ALT, arrows, etc. */
class ExtraKeysView(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    fun interface Listener {
        fun onExtraKey(key: String)
    }

    var listener: Listener? = null

    private var ctrlOn = false
    private var altOn = false
    private val modifierButtons = HashMap<String, TextView>()
    private val repeatHandler = Handler(Looper.getMainLooper())

    private val layoutRows = arrayOf(
        arrayOf("ESC", "/", "-", "HOME", "↑", "END", "PGUP"),
        arrayOf("TAB", "CTRL", "ALT", "←", "↓", "→", "PGDN"),
    )
    private val repeatable = setOf("↑", "↓", "←", "→", "PGUP", "PGDN", "/", "-")

    init {
        orientation = VERTICAL
        setBackgroundColor(CafeColors.ROAST)
        val rowHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 38f, resources.displayMetrics).toInt()
        for (row in layoutRows) {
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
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
