package com.nekocafe.terminal.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.nekocafe.terminal.view.CafeColors

/**
 * A simple scrolling screen in the cafe's colors, built from code (the app has no
 * support libraries). Subclasses fill [content] in [build], and call [rebuild] to redraw.
 */
abstract class CafeScreen : Activity() {

    protected lateinit var content: LinearLayout
        private set

    /** The screen's title, shown at the top. */
    protected abstract val screenTitle: String

    /** Adds the screen's rows to [content]. */
    protected abstract fun build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CafeColors.ESPRESSO)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(CafeColors.ROAST)
        }
        bar.addView(TextView(this).apply {
            text = "←"
            gravity = Gravity.CENTER
            setTextColor(CafeColors.GINGER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            contentDescription = "Back"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        bar.addView(TextView(this).apply {
            text = screenTitle
            setTextColor(CafeColors.CREAM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        // On tablets and unfolded phones the column stays readable instead of very wide.
        val column = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        column.addView(content, LinearLayout.LayoutParams(
            minOf(resources.displayMetrics.widthPixels, dp(640)), ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        scroll.addView(column)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // Ignore taps while another app draws over this screen (tapjacking): these screens
        // install software, save keys and restore backups.
        root.filterTouchesWhenObscured = true
        setContentView(root)
        build()
    }

    /** Clears and builds the screen again (after something changed). */
    protected fun rebuild() {
        content.removeAllViews()
        build()
    }

    // ---- building blocks ----

    protected fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    protected fun dialog(): AlertDialog.Builder =
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    protected fun section(title: String) {
        content.addView(TextView(this).apply {
            text = title.uppercase()
            setTextColor(CafeColors.GINGER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setPadding(0, dp(20), 0, dp(6))
        })
    }

    protected fun paragraph(text: CharSequence, secondary: Boolean = false): TextView {
        val tv = TextView(this).apply {
            this.text = text
            setTextColor(if (secondary) CafeColors.LATTE else CafeColors.CREAM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (secondary) 13f else 15f)
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(4), 0, dp(4))
            setTextIsSelectable(true)
            movementMethod = LinkMovementMethod.getInstance()
            setLinkTextColor(CafeColors.GINGER)
        }
        content.addView(tv)
        return tv
    }

    /** A tappable row: a label, an optional value under it, and an action. */
    protected fun row(label: String, value: String? = null, onClick: (() -> Unit)? = null): LinearLayout {
        val box = card()
        box.addView(TextView(this).apply {
            text = label
            setTextColor(CafeColors.CREAM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        })
        if (!value.isNullOrEmpty()) {
            box.addView(TextView(this).apply {
                text = value
                setTextColor(CafeColors.LATTE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, dp(2), 0, 0)
            })
        }
        if (onClick != null) {
            box.isClickable = true
            box.setOnClickListener { onClick() }
        }
        return box
    }

    protected fun switchRow(label: String, value: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
        val box = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = label
            setTextColor(CafeColors.CREAM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        })
        if (value != null) {
            texts.addView(TextView(this).apply {
                text = value
                setTextColor(CafeColors.LATTE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            })
        }
        box.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = checked
            contentDescription = label
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        box.addView(sw)
        box.setOnClickListener { sw.toggle() }
    }

    /** A row that picks one of [options] (label to value) in a dialog. */
    protected fun choiceRow(label: String, options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
        val shown = options.firstOrNull { it.second == current }?.first ?: current
        row(label, shown) {
            val labels = options.map { it.first }.toTypedArray()
            val index = options.indexOfFirst { it.second == current }
            dialog().setTitle(label)
                .setSingleChoiceItems(labels, index) { d, which ->
                    d.dismiss()
                    onPick(options[which].second)
                    rebuild()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    /** A row of buttons. */
    protected fun buttons(vararg items: Pair<String, () -> Unit>, into: LinearLayout = content): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        for ((label, action) in items) {
            bar.addView(button(label, action), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40),
            ).apply { marginEnd = dp(8) })
        }
        into.addView(bar)
        return bar
    }

    protected fun button(label: String, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(CafeColors.ESPRESSO)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(CafeColors.GINGER)
        }
        isClickable = true
        setOnClickListener { action() }
    }

    /** A rounded box that rows are put in. */
    protected fun card(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(CafeColors.ROAST)
            }
        }
        content.addView(box, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(8) })
        return box
    }

    protected fun gap(heightDp: Int = 8) {
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(heightDp)))
    }
}
