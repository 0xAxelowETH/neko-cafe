package com.nekocafe.terminal

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.nekocafe.terminal.pkg.TarExtractor
import com.nekocafe.terminal.pkg.TarWriter
import com.nekocafe.terminal.ui.CafeScreen
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Settings: looks, keyboard, bell, backup. Changes apply when the terminal comes back. */
class SettingsActivity : CafeScreen() {

    companion object {
        private const val REQUEST_BACKUP = 10
        private const val REQUEST_RESTORE = 11
        /** Written into the backup: the installed packages, one name per line. */
        const val PACKAGES_FILE = ".neko-packages"
    }

    override val screenTitle = "Settings"
    private val settings by lazy { AppSettings(this) }
    private val main = Handler(Looper.getMainLooper())

    override fun build() {
        section("Looks")
        choiceRow(
            "Theme",
            listOf(
                "Espresso (dark coffee)" to AppSettings.THEME_ESPRESSO,
                "Latte (light)" to AppSettings.THEME_LATTE,
                "Midnight (high contrast)" to AppSettings.THEME_MIDNIGHT,
            ),
            settings.theme,
        ) { settings.theme = it }
        choiceRow(
            "Font",
            listOf(
                "JetBrains Mono (included)" to AppSettings.FONT_JETBRAINS,
                "System monospace" to AppSettings.FONT_SYSTEM,
            ),
            settings.font,
        ) { settings.font = it }
        row("Text size", if (settings.textSize > 0f) "Changed with pinch-to-zoom. Tap to reset." else "Default. Pinch the terminal to zoom.") {
            settings.textSize = 0f
            Toast.makeText(this, "Text size reset (takes effect in the terminal)", Toast.LENGTH_SHORT).show()
            rebuild()
        }
        switchRow("Keep the screen on", "While the terminal is open", settings.keepScreenOn) { settings.keepScreenOn = it }

        section("Keyboard")
        switchRow("Extra keys", "The ESC, TAB, CTRL, arrows… rows above the keyboard", settings.showExtraKeys) {
            settings.showExtraKeys = it
        }
        row("Extra keys layout", settings.extraKeys.replace("\n", "  ⏎  ")) { editExtraKeys() }
        paragraph(
            "Keyboard shortcuts (hardware keyboard): Ctrl+Shift+T new session · Ctrl+Shift+W close · " +
                "Ctrl+Shift+V paste · Ctrl+Shift+C copy all · Ctrl+Shift+← / → switch · Ctrl+Shift+= / - zoom · " +
                "Ctrl+Shift+M menu",
            secondary = true,
        )

        section("Bell")
        choiceRow(
            "When a program rings the bell",
            listOf("Vibrate" to AppSettings.BELL_VIBRATE, "Beep" to AppSettings.BELL_SOUND, "Do nothing" to AppSettings.BELL_OFF),
            settings.bell,
        ) { settings.bell = it }

        section("Phone")
        row(
            "Shared storage",
            if (StorageAccess.isAllowed(this)) "Allowed: Download, DCIM, Pictures… are in ~/storage" else "Not allowed yet. Tap to allow.",
        ) {
            startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SETUP_STORAGE))
            finish()
        }
        row("Run in the background", "Ask Android not to stop sessions while the app is closed") {
            requestBatteryExemption()
        }

        section("Backup")
        paragraph(
            "Save your home folder (~) and the list of installed packages to a file you choose, " +
                "for example in Google Drive or on a new phone. API keys are not included.",
            secondary = true,
        )
        buttons("Back up home" to { pickBackupFile() }, "Restore" to { pickRestoreFile() })
    }

    private fun editExtraKeys() {
        val input = EditText(this).apply {
            setText(settings.extraKeys)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 3
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        dialog()
            .setTitle("Extra keys layout")
            .setMessage(
                "One row per line (up to 3 rows of 12 keys), keys separated by spaces.\n\n" +
                    "Special keys: ESC TAB CTRL ALT HOME END PGUP PGDN DEL INS BKSP ENTER SPACE PASTE " +
                    "F1…F12 ↑ ↓ ← →. Anything else is typed as text (for example | ~ { }).",
            )
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val text = input.text.toString().trim()
                settings.extraKeys = AppSettings.parseExtraKeys(text).joinToString("\n") { it.joinToString(" ") }
                rebuild()
            }
            .setNeutralButton("Default") { _, _ ->
                settings.extraKeys = AppSettings.DEFAULT_EXTRA_KEYS
                rebuild()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @android.annotation.SuppressLint("BatteryLife") // a terminal must keep long jobs running; the user decides
    private fun requestBatteryExemption() {
        val pm = getSystemService(android.os.PowerManager::class.java)
        if (pm != null && pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Already allowed", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: android.content.ActivityNotFoundException) {
            startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    // ---- Backup and restore (the system file picker; no storage permission needed) ----

    private fun pickBackupFile() {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/gzip")
            .putExtra(Intent.EXTRA_TITLE, "neko-cafe-home-$stamp.tar.gz")
        startForResultSafely(intent, REQUEST_BACKUP)
    }

    private fun pickRestoreFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/gzip", "application/x-gzip", "application/x-tar", "application/octet-stream"))
        startForResultSafely(intent, REQUEST_RESTORE)
    }

    private fun startForResultSafely(intent: Intent, request: Int) {
        try {
            startActivityForResult(intent, request)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "This phone has no file picker", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQUEST_BACKUP -> backup(uri)
            REQUEST_RESTORE -> confirmRestore(uri)
        }
    }

    private fun home() = File(filesDir, "home")

    private fun backup(uri: Uri) {
        val progress = progressDialog("Backing up your home folder…")
        val prefix = File(filesDir, "usr")
        thread(name = "NekoBackup") {
            val result = try {
                val installed = File(prefix, "var/lib/neko/installed").list()?.sorted().orEmpty()
                File(home(), PACKAGES_FILE).writeText(installed.joinToString("\n", postfix = "\n"))
                val count = contentResolver.openOutputStream(uri)?.use { out ->
                    // Caches can be large and are made again on their own.
                    TarWriter().write(home(), out) { it == ".cache" || it == ".npm/_cacache" }
                } ?: throw java.io.IOException("Could not write the file")
                "Backed up $count files and folders" + if (installed.isNotEmpty()) ", and the list of ${installed.size} packages" else ""
            } catch (e: Exception) {
                "Backup failed: ${e.message}"
            }
            main.post {
                progress.dismiss()
                dialog().setMessage(result).setPositiveButton("OK", null).show()
            }
        }
    }

    private fun confirmRestore(uri: Uri) {
        dialog()
            .setTitle("Restore this backup?")
            .setMessage(
                "Files from the backup are put in your home folder (~). Files with the same name are " +
                    "replaced; other files are kept.\n\nOnly restore a backup you made yourself: it can change " +
                    "your shell settings (~/.mkshrc) and scripts, which then run in new sessions.",
            )
            .setPositiveButton("Restore") { _, _ -> restore(uri) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun restore(uri: Uri) {
        val progress = progressDialog("Restoring…")
        thread(name = "NekoRestore") {
            var packages = emptyList<String>()
            val result = try {
                val written = contentResolver.openInputStream(uri)?.use { TarExtractor(home()).extract(it) }
                    ?: throw java.io.IOException("Could not read the file")
                val list = File(home(), PACKAGES_FILE)
                if (list.isFile) packages = list.readLines().map { it.trim() }.filter { it.matches(Regex("[a-z0-9][a-z0-9+._-]*")) }
                "Restored ${written.size} files."
            } catch (e: Exception) {
                "Restore failed: ${e.message}"
            }
            main.post {
                progress.dismiss()
                val d = dialog().setMessage(result)
                if (packages.isNotEmpty()) {
                    d.setMessage("$result\n\nThe backup lists ${packages.size} packages: ${packages.joinToString(", ")}. Install them now?")
                        .setPositiveButton("Install") { _, _ ->
                            SessionManager.runInNewSession(this, "pkg update && pkg install -y ${packages.joinToString(" ")}", "restore")
                            finish()
                        }
                        .setNegativeButton("Not now", null)
                } else {
                    d.setPositiveButton("OK", null)
                }
                d.show()
            }
        }
    }

    private fun progressDialog(message: String) = dialog().setMessage(message).setCancelable(false).show()
}
