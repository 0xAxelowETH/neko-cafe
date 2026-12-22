package com.nekocafe.terminal

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.nekocafe.terminal.ui.CafeScreen
import java.io.File

/** Scripts in ~/.shortcuts, which the widget and home-screen shortcuts run. */
object Scripts {
    const val EXTRA_SCRIPT = "com.nekocafe.terminal.SCRIPT"
    private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,63}")

    fun dir(context: Context) = File(context.filesDir, "home/.shortcuts")

    /** Script names (files directly in ~/.shortcuts), sorted. */
    fun list(context: Context): List<String> =
        dir(context).listFiles()?.filter { it.isFile && isValidName(it.name) }?.map { it.name }?.sorted().orEmpty()

    fun isValidName(name: String) = NAME.matches(name)

    /** The shell command that runs [name]; the name is checked, so it is safe to type. */
    fun command(context: Context, name: String): String? {
        if (!isValidName(name)) return null
        val f = File(dir(context), name)
        if (!f.isFile) return null
        val path = "\"\$HOME/.shortcuts/$name\""
        return if (f.canExecute()) path else "sh $path"
    }

    fun runIntent(context: Context, name: String): Intent =
        Intent(context, RunScriptActivity::class.java)
            .setAction(Intent.ACTION_RUN)
            .putExtra(EXTRA_SCRIPT, name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Tells the widgets on the home screen that the list may have changed. */
    fun refreshWidgets(context: Context) {
        val wm = AppWidgetManager.getInstance(context) ?: return
        val ids = wm.getAppWidgetIds(ComponentName(context, ScriptsWidget::class.java))
        if (ids.isNotEmpty()) {
            @Suppress("DEPRECATION")
            wm.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }
    }

    fun pin(context: Context, name: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val info = ShortcutInfo.Builder(context, "script:$name")
            .setShortLabel(name.take(24))
            .setLongLabel("Run $name")
            .setIcon(Icon.createWithResource(context, R.drawable.ic_launcher))
            .setIntent(runIntent(context, name))
            .build()
        return sm.requestPinShortcut(info, null)
    }
}

/** Runs a script from ~/.shortcuts in a new session (from the widget or a shortcut). */
class RunScriptActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra(Scripts.EXTRA_SCRIPT)
        val command = name?.let { Scripts.command(this, it) }
        if (command == null) {
            Toast.makeText(this, "That script is no longer in ~/.shortcuts", Toast.LENGTH_LONG).show()
        } else {
            TerminalService.start(this)
            SessionManager.runInNewSession(this, command, name)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}

/** The Scripts screen: run a script, pin it to the home screen, or make an example. */
class ScriptsActivity : CafeScreen() {
    override val screenTitle = "Scripts & shortcuts"

    override fun onResume() {
        super.onResume()
        rebuild()
        Scripts.refreshWidgets(this)
    }

    override fun build() {
        paragraph(
            "Scripts you put in ~/.shortcuts can be run with one tap: from here, from a home-screen " +
                "shortcut, or from the Neko Cafe scripts widget (long-press your home screen → Widgets).",
            secondary = true,
        )
        val names = Scripts.list(this)
        section("Your scripts")
        if (names.isEmpty()) {
            paragraph("No scripts yet. Make one in the terminal:\n  mkdir -p ~/.shortcuts\n  nano ~/.shortcuts/backup-photos", secondary = true)
            buttons("Create an example" to { createExample() })
        }
        for (n in names) {
            val card = row(n, null)
            val actions = mutableListOf<Pair<String, () -> Unit>>("Run" to { startActivity(Scripts.runIntent(this, n)); finish() })
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                actions += "Add to home screen" to {
                    if (!Scripts.pin(this, n)) Toast.makeText(this, "Your home screen app does not accept shortcuts", Toast.LENGTH_LONG).show()
                }
            }
            buttons(*actions.toTypedArray(), into = card)
        }
        section("Notifications")
        paragraph(
            "Get a notification when a long command finishes:\n  make; neko notify \"Build finished\"\n" +
                "  python train.py && neko notify -t Training \"Done!\"",
            secondary = true,
        )
    }

    private fun createExample() {
        val dir = Scripts.dir(this).apply { mkdirs() }
        val f = File(dir, "hello")
        if (!f.exists()) {
            f.writeText(
                "#!/system/bin/sh\n# An example: shows the date and battery, then a notification.\n" +
                    "date\nneko about\nneko notify \"Hello from your script\"\n",
            )
            f.setExecutable(true, true)
        }
        rebuild()
        Scripts.refreshWidgets(this)
    }
}
