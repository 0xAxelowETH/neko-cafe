package com.nekocafe.terminal

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.nekocafe.terminal.view.CafeColors
import com.nekocafe.terminal.view.ExtraKeysView
import com.nekocafe.terminal.view.TerminalView

class MainActivity : Activity(), SessionManager.Listener, TerminalView.Listener {

    companion object {
        const val ACTION_SETUP_STORAGE = "com.nekocafe.terminal.SETUP_STORAGE"
        private const val REQUEST_STORAGE = 1
    }

    private lateinit var terminalView: TerminalView
    private lateinit var extraKeys: ExtraKeysView
    private lateinit var tabs: LinearLayout
    private var current: TerminalSession? = null

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private var waitingForStorage = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        terminalView = findViewById(R.id.terminal_view)
        extraKeys = findViewById(R.id.extra_keys)
        tabs = findViewById(R.id.session_tabs)

        terminalView.listener = this
        extraKeys.listener = ExtraKeysView.Listener { key -> onExtraKey(key) }
        findViewById<View>(R.id.btn_new_session).setOnClickListener { newSession() }

        val savedSize = prefs.getFloat("text_size", 0f)
        if (savedSize > 0f) terminalView.applyTextSize(savedSize)
        extraKeys.visibility = if (prefs.getBoolean("extra_keys", true)) View.VISIBLE else View.GONE

        SessionManager.listener = this
        TerminalService.start(this)

        if (SessionManager.sessions.isEmpty()) {
            switchTo(SessionManager.createSession(this))
        } else {
            switchTo(SessionManager.sessions.last())
        }
        terminalView.requestFocus()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Requests the shell made through the bridge that need the screen (see BridgeServer). */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action != ACTION_SETUP_STORAGE) return
        setIntent(Intent(this, MainActivity::class.java)) // handle it once, not again on rotation
        if (StorageAccess.isAllowed(this)) {
            StorageAccess.createLinks(this)
            Toast.makeText(this, "Shared storage is linked in ~/storage", Toast.LENGTH_SHORT).show()
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            waitingForStorage = true
            Toast.makeText(this, "Turn on \"Allow access to manage all files\" for Neko Cafe", Toast.LENGTH_LONG).show()
            try {
                startActivity(StorageAccess.settingsIntent(this))
            } catch (_: android.content.ActivityNotFoundException) {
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
    }

    override fun onPause() {
        super.onPause()
        prefs.edit()
            .putFloat("text_size", terminalView.currentTextSize)
            .putBoolean("extra_keys", extraKeys.visibility == View.VISIBLE)
            .apply()
    }

    override fun onDestroy() {
        if (SessionManager.listener === this) SessionManager.listener = null
        super.onDestroy()
    }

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

    private fun closeSession(session: TerminalSession) {
        SessionManager.removeSession(session)
    }

    private fun confirmClose(session: TerminalSession) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setMessage("Close session ${SessionManager.sessions.indexOf(session) + 1}? Any process running in it will be stopped.")
            .setPositiveButton("Close") { _, _ -> closeSession(session) }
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
                setOnClickListener { switchTo(s) }
                setOnLongClickListener { confirmClose(s); true }
            }
            tabs.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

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

    // ---- TerminalView.Listener ----

    override fun onFinishedSessionEnter() {
        current?.let { closeSession(it) }
    }

    override fun readCtrl(): Boolean = extraKeys.readCtrl()

    override fun readAlt(): Boolean = extraKeys.readAlt()

    override fun onShowMenu() {
        val extraLabel = if (extraKeys.visibility == View.VISIBLE) "Hide extra keys" else "Show extra keys"
        val items = arrayOf("Paste", "Copy all text", "New session", "Close this session", "Reset terminal", extraLabel)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> terminalView.pasteFromClipboard()
                    1 -> copyAll()
                    2 -> newSession()
                    3 -> current?.let { confirmClose(it) }
                    4 -> {
                        current?.emulator?.reset()
                        current?.write("\u000c") // Ctrl+L: ask the shell to redraw its prompt
                        terminalView.invalidate()
                    }
                    5 -> extraKeys.visibility =
                        if (extraKeys.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
            .show()
    }

    private fun copyAll() {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("terminal", terminalView.transcriptText()))
        Toast.makeText(this, "Terminal text copied", Toast.LENGTH_SHORT).show()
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
            else -> null
        }
        if (keyCode != null) terminalView.sendKeyCode(keyCode) else terminalView.sendText(key)
    }
}
