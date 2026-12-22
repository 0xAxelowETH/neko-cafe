package com.nekocafe.terminal

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.nekocafe.terminal.view.CafeColors
import com.nekocafe.terminal.view.ExtraKeysView
import com.nekocafe.terminal.view.Palette
import com.nekocafe.terminal.view.TerminalView

class MainActivity : Activity(), SessionManager.Listener, TerminalView.Listener {

    companion object {
        const val ACTION_SETUP_STORAGE = "com.nekocafe.terminal.SETUP_STORAGE"
        private const val REQUEST_STORAGE = 1

        private var jetBrainsMono: Typeface? = null
    }

    private lateinit var terminalView: TerminalView
    private lateinit var extraKeys: ExtraKeysView
    private lateinit var tabs: LinearLayout
    private var current: TerminalSession? = null

    private val settings by lazy { AppSettings(this) }
    private var waitingForStorage = false
    private var lastBell = 0L
    private var tone: ToneGenerator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        terminalView = findViewById(R.id.terminal_view)
        extraKeys = findViewById(R.id.extra_keys)
        tabs = findViewById(R.id.session_tabs)

        terminalView.listener = this
        extraKeys.listener = ExtraKeysView.Listener { key -> onExtraKey(key) }
        findViewById<View>(R.id.btn_new_session).setOnClickListener { newSession() }
        findViewById<View>(R.id.btn_menu).setOnClickListener { onShowMenu() }

        applySettings()

        SessionManager.listener = this
        TerminalService.start(this)

        if (SessionManager.sessions.isEmpty()) {
            switchTo(SessionManager.createSession(this))
        } else {
            switchTo(SessionManager.sessions.last())
        }
        terminalView.requestFocus()
        handleIntent(intent)
        if (!settings.onboarded) terminalView.post { showWelcome() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Requests the shell made through the bridge that need the screen (see BridgeServer). */
    private fun handleIntent(intent: Intent?) {
        if (intent != null && handleTestIntent(intent)) return
        if (intent?.action != ACTION_SETUP_STORAGE) return
        setIntent(Intent(this, MainActivity::class.java)) // handle it once, not again on rotation
        requestStorage()
    }

    /**
     * Debug builds only (the device tests): open one of the app's screens, or run a script from
     * ~/.shortcuts in a real session, since adb cannot start the app's private screens itself.
     */
    private fun handleTestIntent(intent: Intent): Boolean {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        val screen = intent.getStringExtra("neko.test.screen")
        val script = intent.getStringExtra("neko.test.run")
        if (screen == null && script == null) return false
        setIntent(Intent(this, MainActivity::class.java))
        val target = when (screen) {
            "settings" -> SettingsActivity::class.java
            "agents" -> AgentsActivity::class.java
            "packages" -> PackagesActivity::class.java
            "about" -> AboutActivity::class.java
            "scripts" -> ScriptsActivity::class.java
            else -> null
        }
        if (target != null) startActivity(Intent(this, target))
        if (script != null) startActivity(Scripts.runIntent(this, script))
        return true
    }

    /** Asks for shared storage (dialog up to Android 10, a settings screen from Android 11). */
    fun requestStorage() {
        if (StorageAccess.isAllowed(this)) {
            StorageAccess.createLinks(this)
            Toast.makeText(this, "Shared storage is linked in ~/storage", Toast.LENGTH_SHORT).show()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            waitingForStorage = true
            Toast.makeText(this, "Turn on \"Allow access to manage all files\" for Neko Cafe", Toast.LENGTH_LONG).show()
            try {
                startActivity(StorageAccess.settingsIntent(this))
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(
                arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE),
                REQUEST_STORAGE,
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_STORAGE) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            StorageAccess.createLinks(this)
            Toast.makeText(this, "Shared storage is linked in ~/storage", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Storage access was not allowed", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from the "All files access" settings screen.
        if (waitingForStorage) {
            waitingForStorage = false
            if (StorageAccess.isAllowed(this)) {
                StorageAccess.createLinks(this)
                Toast.makeText(this, "Shared storage is linked in ~/storage", Toast.LENGTH_SHORT).show()
            }
        }
        applySettings()
        // A session opened by another screen (Agents, Packages, a shortcut).
        SessionManager.pendingSwitch?.let { s ->
            SessionManager.pendingSwitch = null
            if (s in SessionManager.sessions) switchTo(s)
        }
    }

    override fun onPause() {
        super.onPause()
        settings.textSize = terminalView.currentTextSize.takeIf { it != terminalView.defaultTextSize } ?: 0f
        settings.showExtraKeys = extraKeys.visibility == View.VISIBLE
        Scripts.refreshWidgets(this)
    }

    override fun onDestroy() {
        if (SessionManager.listener === this) SessionManager.listener = null
        tone?.release()
        super.onDestroy()
    }

    /** Applies what can be changed in Settings. */
    private fun applySettings() {
        // 0 = the default size (also what "Text size" in Settings resets to).
        val size = settings.textSize.takeIf { it > 0f } ?: terminalView.defaultTextSize
        if (size != terminalView.currentTextSize) terminalView.applyTextSize(size)
        Palette.applyTheme(settings.theme)
        window.decorView.setBackgroundColor(Palette.BG)
        terminalView.setFont(
            if (settings.font == AppSettings.FONT_JETBRAINS) jetBrainsMono() else Typeface.MONOSPACE
        )
        extraKeys.setRows(settings.extraKeyRows())
        extraKeys.visibility = if (settings.showExtraKeys) View.VISIBLE else View.GONE
        if (settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        terminalView.invalidate()
    }

    private fun jetBrainsMono(): Typeface = jetBrainsMono ?: try {
        Typeface.createFromAsset(assets, "fonts/JetBrainsMono-Regular.ttf")
    } catch (_: RuntimeException) {
        Typeface.MONOSPACE
    }.also { jetBrainsMono = it }

    // ------------------------------------------------------------------
    // Sessions
    // ------------------------------------------------------------------

    private fun newSession() {
        switchTo(SessionManager.createSession(this))
    }

    private fun switchTo(session: TerminalSession) {
        current = session
        terminalView.session = session
        rebuildTabs()
        terminalView.requestFocus()
    }

    private fun switchBy(offset: Int) {
        val list = SessionManager.sessions
        if (list.isEmpty()) return
        val i = list.indexOf(current).coerceAtLeast(0)
        switchTo(list[(i + offset + list.size) % list.size])
    }

    private fun closeSession(session: TerminalSession) {
        SessionManager.removeSession(session)
    }

    private fun confirmClose(session: TerminalSession) {
        dialog()
            .setMessage("Close session ${SessionManager.sessions.indexOf(session) + 1}? Any process running in it will be stopped.")
            .setPositiveButton("Close") { _, _ -> closeSession(session) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun sessionMenu(session: TerminalSession) {
        dialog()
            .setTitle("Session ${SessionManager.sessions.indexOf(session) + 1}: ${session.title}")
            .setItems(arrayOf("Rename", "Close")) { _, which ->
                if (which == 0) renameSession(session) else confirmClose(session)
            }
            .show()
    }

    private fun renameSession(session: TerminalSession) {
        val input = EditText(this).apply {
            setText(session.customTitle ?: "")
            hint = "e.g. server, notes, build"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
        }
        dialog()
            .setTitle("Rename session")
            .setView(padded(input))
            .setPositiveButton("Save") { _, _ ->
                session.customTitle = input.text.toString().trim().take(30).ifEmpty { null }
                rebuildTabs()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun rebuildTabs() {
        tabs.removeAllViews()
        val pad = dp(12)
        SessionManager.sessions.forEachIndexed { index, s ->
            var label = "${index + 1}: ${s.title}"
            if (label.length > 20) label = label.take(19) + "…"
            if (!s.isRunning && s.emulator != null) label += " ✕"
            val active = s === current
            val tv = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(if (active) CafeColors.CREAM else CafeColors.LATTE)
                setBackgroundColor(if (active) CafeColors.MOCHA else Color.TRANSPARENT)
                setPadding(pad, 0, pad, 0)
                contentDescription = "Session ${index + 1}, ${s.title}" + if (active) ", current" else ""
                setOnClickListener { switchTo(s) }
                setOnLongClickListener { sessionMenu(s); true }
            }
            tabs.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun padded(view: View): View = LinearLayout(this).apply {
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    // ---- SessionManager.Listener ----

    override fun onSessionTextChanged(session: TerminalSession) {
        if (session === current) terminalView.onScreenUpdated()
    }

    override fun onSessionTitleChanged(session: TerminalSession) = rebuildTabs()

    override fun onSessionFinished(session: TerminalSession) = rebuildTabs()

    override fun onSessionsChanged() {
        val sessions = SessionManager.sessions
        if (sessions.isEmpty()) {
            TerminalService.stop(this)
            finish()
            return
        }
        val cur = current
        if (cur == null || cur !in sessions) switchTo(sessions.last()) else rebuildTabs()
    }

    override fun onExitRequested() = finish()

    override fun onBell(session: TerminalSession) {
        if (session !== current) return
        val now = SystemClock.uptimeMillis()
        if (now - lastBell < 300) return // a burst of bells is one bell
        lastBell = now
        when (settings.bell) {
            AppSettings.BELL_VIBRATE -> vibrate()
            AppSettings.BELL_SOUND -> {
                val t = tone ?: try {
                    ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60).also { tone = it }
                } catch (_: RuntimeException) {
                    return
                }
                t.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            }
        }
    }

    private fun vibrate() {
        val v = getSystemService(Vibrator::class.java) ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(40)
        }
    }

    // ---- TerminalView.Listener ----

    override fun onFinishedSessionEnter() {
        current?.let { closeSession(it) }
    }

    override fun readCtrl(): Boolean = extraKeys.readCtrl()

    override fun readAlt(): Boolean = extraKeys.readAlt()

    override fun onLinkTapped(url: String) {
        dialog()
            .setTitle("Open link?")
            .setMessage(url)
            .setPositiveButton("Open") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Copy") { _, _ ->
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link", url))
                Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun confirmMultilinePaste(lines: Int, proceed: () -> Unit) {
        dialog()
            .setTitle("Paste $lines lines?")
            .setMessage("Each line runs as a command as soon as it is pasted. Paste only text you have read and trust.")
            .setPositiveButton("Paste") { _, _ -> proceed() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onShowMenu() {
        val extraLabel = if (extraKeys.visibility == View.VISIBLE) "Hide extra keys" else "Show extra keys"
        val items = arrayOf(
            "Paste", "Copy all text", "New session", "Rename this session", "Close this session",
            "Reset terminal", extraLabel, "Packages", "AI agents", "Scripts & shortcuts", "Settings", "About Neko Cafe",
        )
        dialog()
            .setItems(items) { _, which ->
                when (which) {
                    0 -> terminalView.pasteFromClipboard()
                    1 -> copyAll()
                    2 -> newSession()
                    3 -> current?.let { renameSession(it) }
                    4 -> current?.let { confirmClose(it) }
                    5 -> {
                        current?.emulator?.reset()
                        current?.write("\u000c") // Ctrl+L: ask the shell to redraw its prompt
                        terminalView.invalidate()
                    }
                    6 -> {
                        extraKeys.visibility = if (extraKeys.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        settings.showExtraKeys = extraKeys.visibility == View.VISIBLE
                    }
                    7 -> startActivity(Intent(this, PackagesActivity::class.java))
                    8 -> startActivity(Intent(this, AgentsActivity::class.java))
                    9 -> startActivity(Intent(this, ScriptsActivity::class.java))
                    10 -> startActivity(Intent(this, SettingsActivity::class.java))
                    11 -> startActivity(Intent(this, AboutActivity::class.java))
                }
            }
            .show()
    }

    private fun copyAll() {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("terminal", terminalView.transcriptText()))
        Toast.makeText(this, "Terminal text copied", Toast.LENGTH_SHORT).show()
    }

    /** Typed into the current session, as if the user typed it and pressed Enter. */
    private fun typeCommand(command: String) {
        val s = current ?: return
        if (!s.isRunning) return
        s.write(command + "\r")
        terminalView.scrollToBottom()
    }

    // ---- First start ----

    private fun showWelcome() {
        if (isFinishing) return
        val text = TextView(this).apply {
            setTextColor(CafeColors.CREAM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(0f, 1.2f)
            text = "Welcome to Neko Cafe! ☕🐱\n\n" +
                "• This is a real Linux-style terminal. Tap the screen for the keyboard; pinch to zoom.\n" +
                "• Install software from the menu: pkg install python\n" +
                "• The ☰ button (top right) has Packages, AI agents, Settings and more.\n\n" +
                "What would you like first?"
        }
        // The text comes first and the choices after it. (AlertDialog.setItems would put the
        // list above the text.)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(text)
        }
        var shown: AlertDialog? = null
        fun choice(label: String, action: () -> Unit) {
            box.addView(TextView(this).apply {
                this.text = label
                setTextColor(CafeColors.GINGER)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(14), 0, dp(14))
                val ripple = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                setBackgroundResource(ripple.resourceId)
                isClickable = true
                setOnClickListener { shown?.dismiss(); action() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        choice("Install Python and git") { typeCommand("pkg update && pkg install -y python git") }
        choice("Link my phone's storage (Download, photos)") { requestStorage() }
        choice("Add an AI agent") { startActivity(Intent(this, AgentsActivity::class.java)) }
        choice("Just let me explore") {}
        shown = dialog()
            .setTitle("A cozy terminal for Android")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setOnDismissListener { settings.onboarded = true }
            .show()
    }

    // ---- Keyboard shortcuts (hardware keyboards) ----

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.isCtrlPressed && event.isShiftPressed) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_T -> { newSession(); return true }
                KeyEvent.KEYCODE_W -> { current?.let { confirmClose(it) }; return true }
                KeyEvent.KEYCODE_V -> { terminalView.pasteFromClipboard(); return true }
                KeyEvent.KEYCODE_C -> { copyAll(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_TAB -> { switchBy(1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { switchBy(-1); return true }
                KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS -> { terminalView.zoomBy(1.1f); return true }
                KeyEvent.KEYCODE_MINUS -> { terminalView.zoomBy(1 / 1.1f); return true }
                KeyEvent.KEYCODE_M -> { onShowMenu(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---- Extra keys ----

    private fun onExtraKey(key: String) {
        val keyCode = when (key) {
            "ESC" -> KeyEvent.KEYCODE_ESCAPE
            "TAB" -> KeyEvent.KEYCODE_TAB
            "↑" -> KeyEvent.KEYCODE_DPAD_UP
            "↓" -> KeyEvent.KEYCODE_DPAD_DOWN
            "←" -> KeyEvent.KEYCODE_DPAD_LEFT
            "→" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "HOME" -> KeyEvent.KEYCODE_MOVE_HOME
            "END" -> KeyEvent.KEYCODE_MOVE_END
            "PGUP" -> KeyEvent.KEYCODE_PAGE_UP
            "PGDN" -> KeyEvent.KEYCODE_PAGE_DOWN
            "DEL" -> KeyEvent.KEYCODE_FORWARD_DEL
            "INS" -> KeyEvent.KEYCODE_INSERT
            "BKSP" -> KeyEvent.KEYCODE_DEL
            "ENTER" -> KeyEvent.KEYCODE_ENTER
            else -> Regex("F([1-9]|1[0-2])").matchEntire(key)?.let { KeyEvent.KEYCODE_F1 + it.groupValues[1].toInt() - 1 }
        }
        if (key == "SPACE") { terminalView.sendText(" "); return }
        if (key == "PASTE") { terminalView.pasteFromClipboard(); return }
        if (keyCode != null) terminalView.sendKeyCode(keyCode) else terminalView.sendText(key)
    }
}
