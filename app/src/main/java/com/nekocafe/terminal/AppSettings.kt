package com.nekocafe.terminal

import android.content.Context
import android.content.SharedPreferences

/** The app's settings (Settings screen), stored in SharedPreferences "settings". */
class AppSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme: String
        get() = prefs.getString("theme", THEME_ESPRESSO) ?: THEME_ESPRESSO
        set(v) = prefs.edit().putString("theme", v).apply()

    var font: String
        get() = prefs.getString("font", FONT_JETBRAINS) ?: FONT_JETBRAINS
        set(v) = prefs.edit().putString("font", v).apply()

    /** Text size in pixels, 0 = the default. Also changed by pinch-to-zoom. */
    var textSize: Float
        get() = prefs.getFloat("text_size", 0f)
        set(v) = prefs.edit().putFloat("text_size", v).apply()

    var bell: String
        get() = prefs.getString("bell", BELL_VIBRATE) ?: BELL_VIBRATE
        set(v) = prefs.edit().putString("bell", v).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keep_screen_on", false)
        set(v) = prefs.edit().putBoolean("keep_screen_on", v).apply()

    var showExtraKeys: Boolean
        get() = prefs.getBoolean("extra_keys", true)
        set(v) = prefs.edit().putBoolean("extra_keys", v).apply()

    /** Extra keys: one row per line, keys separated by spaces. */
    var extraKeys: String
        get() = prefs.getString("extra_keys_layout", DEFAULT_EXTRA_KEYS) ?: DEFAULT_EXTRA_KEYS
        set(v) = prefs.edit().putString("extra_keys_layout", v).apply()

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    /** Agents added from the Agents screen: one "name|npm package|command|KEY_VARIABLE" per line. */
    var customAgents: String
        get() = prefs.getString("custom_agents", "") ?: ""
        set(v) = prefs.edit().putString("custom_agents", v).apply()

    fun extraKeyRows(): List<List<String>> = parseExtraKeys(extraKeys)

    companion object {
        const val THEME_ESPRESSO = "espresso"
        const val THEME_LATTE = "latte"
        const val THEME_MIDNIGHT = "midnight"

        const val FONT_JETBRAINS = "jetbrains"
        const val FONT_SYSTEM = "system"

        const val BELL_OFF = "off"
        const val BELL_VIBRATE = "vibrate"
        const val BELL_SOUND = "sound"

        const val DEFAULT_EXTRA_KEYS = "ESC / - HOME ↑ END PGUP\nTAB CTRL ALT ← ↓ → PGDN"

        /** Rows of keys; blank lines are skipped, at most 3 rows of 12 keys. */
        fun parseExtraKeys(text: String): List<List<String>> {
            val rows = text.lines().map { line -> line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(12) }
                .filter { it.isNotEmpty() }.take(3)
            return rows.ifEmpty { parseExtraKeys(DEFAULT_EXTRA_KEYS) }
        }
    }
}
