package com.nekocafe.terminal.view

import com.nekocafe.terminal.emulator.TextStyle

/** xterm 256-color palette, with the default colors of the chosen theme. */
object Palette {
    var FG = CafeColors.CREAM
        private set
    var BG = CafeColors.ESPRESSO
        private set
    var CURSOR = CafeColors.GINGER
        private set
    /** Background of selected text. */
    var SELECTION = CafeColors.SELECTION
        private set
    /** Text color of selected text. */
    var SELECTION_FG = CafeColors.CREAM
        private set

    /** Themes: "espresso" (dark, default), "latte" (light), "midnight" (high contrast). */
    fun applyTheme(theme: String) {
        when (theme) {
            "latte" -> {
                FG = 0xFF3B2A20.toInt(); BG = 0xFFF6EEE3.toInt(); CURSOR = 0xFFD9772B.toInt()
                SELECTION = 0xFFE8C9A8.toInt(); SELECTION_FG = 0xFF2A1F1A.toInt()
            }
            "midnight" -> {
                FG = 0xFFFFFFFF.toInt(); BG = 0xFF000000.toInt(); CURSOR = 0xFFFFB347.toInt()
                SELECTION = 0xFF5A4A00.toInt(); SELECTION_FG = 0xFFFFFFFF.toInt()
            }
            else -> {
                FG = CafeColors.CREAM; BG = CafeColors.ESPRESSO; CURSOR = CafeColors.GINGER
                SELECTION = CafeColors.SELECTION; SELECTION_FG = CafeColors.CREAM
            }
        }
    }

    private val colors = IntArray(256)

    init {
        val base = longArrayOf(
            0xFF000000, 0xFFCD3131, 0xFF0DBC79, 0xFFE5E510,
            0xFF2472C8, 0xFFBC3FBC, 0xFF11A8CD, 0xFFE5E5E5,
            0xFF666666, 0xFFF14C4C, 0xFF23D18B, 0xFFF5F543,
            0xFF3B8EEA, 0xFFD670D6, 0xFF29B8DB, 0xFFFFFFFF,
        )
        for (i in 0 until 16) colors[i] = base[i].toInt()
        fun level(x: Int) = if (x == 0) 0 else 55 + 40 * x
        for (i in 0 until 216) {
            val r = level(i / 36)
            val g = level((i / 6) % 6)
            val b = level(i % 6)
            colors[16 + i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        for (i in 0 until 24) {
            val v = 8 + 10 * i
            colors[232 + i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    fun resolve(color: Int): Int = when {
        color and TextStyle.TRUECOLOR_FLAG != 0 -> (0xFF shl 24) or (color and 0xFFFFFF)
        color == TextStyle.COLOR_FG -> FG
        color == TextStyle.COLOR_BG -> BG
        color in 0..255 -> colors[color]
        else -> FG
    }

    fun dim(color: Int): Int {
        val r = ((color shr 16) and 0xFF) * 2 / 3
        val g = ((color shr 8) and 0xFF) * 2 / 3
        val b = (color and 0xFF) * 2 / 3
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
