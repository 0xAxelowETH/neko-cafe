package com.nekocafe.terminal

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.nekocafe.terminal.ui.CafeScreen
import com.nekocafe.terminal.view.CafeColors
import java.io.File

/**
 * AI agents: install one, save its API key (encrypted on the phone, see [AgentKeys]),
 * and start it. Installing and starting happen in a new terminal session, so the user
 * sees everything that runs.
 */
class AgentsActivity : CafeScreen() {

    /** An agent: what `neko agent add` installs, and where its key comes from. */
    data class Agent(
        val name: String,
        val title: String,
        val about: String,
        /** What `neko agent add` is given: a known agent name or an npm package. */
        val install: String,
        val command: String,
        val keyVar: String,
        val keyUrl: String?,
        val available: Boolean = true,
        val custom: Boolean = false,
    )

    override val screenTitle = "AI agents"
    private val settings by lazy { AppSettings(this) }

    private fun builtIn() = listOf(
        Agent(
            "gemini", "Gemini CLI", "Google's coding agent. Free tier with an AI Studio key.",
            "gemini", "gemini", "GEMINI_API_KEY", "https://aistudio.google.com/apikey",
        ),
        Agent(
            "claude", "Claude Code", "Anthropic's coding agent (version 2.1.112, the last one that runs on Node.js).",
            "claude", "claude", "ANTHROPIC_API_KEY", "https://console.anthropic.com/settings/keys",
        ),
        Agent(
            "codex", "Codex CLI", "OpenAI's coding agent. Not available on Android yet: its program is made for Linux " +
                "and cannot reach the internet on Android.",
            "codex", "codex", "OPENAI_API_KEY", null, available = false,
        ),
    )

    private fun custom(): List<Agent> = settings.customAgents.lines().mapNotNull { line ->
        val p = line.split('|')
        if (p.size < 4 || p[0].isBlank()) return@mapNotNull null
        Agent(p[0], p[0], "Your agent from npm: ${p[1]}", p[1], p[2], p[3], null, custom = true)
    }

    override fun build() {
        paragraph(
            "Agents run in the terminal with your own API key. Keys are encrypted on this phone " +
                "(Android Keystore) and given to new sessions; they are never sent anywhere else, " +
                "and are not in backups.",
            secondary = true,
        )
        val keys = AgentKeys.names(this).toSet()
        val bin = File(filesDir, "usr/bin")
        section("Agents")
        for (a in builtIn() + custom()) agentCard(a, File(bin, a.command).exists(), a.keyVar in keys)

        section("Your own")
        paragraph("Any agent published on npm can be added: give its package, the command it installs and its key variable.", secondary = true)
        buttons("Add my agent" to { addCustom() })

        section("Saved keys")
        if (keys.isEmpty()) {
            paragraph("No keys saved yet.", secondary = true)
        } else {
            for (k in keys.sorted()) {
                row(k, "Tap to delete") {
                    dialog().setMessage("Delete the saved $k?")
                        .setPositiveButton("Delete") { _, _ -> AgentKeys.delete(this, k); rebuild() }
                        .setNegativeButton("Cancel", null).show()
                }
            }
        }
        paragraph("In the terminal: neko agent, neko agent add <name>, neko agent key <name>.", secondary = true)
    }

    private fun agentCard(a: Agent, installed: Boolean, hasKey: Boolean) {
        val status = when {
            !a.available -> "Not available on Android yet"
            installed && hasKey -> "Installed · key saved · ready"
            installed -> "Installed · no key yet"
            hasKey -> "Key saved · not installed"
            else -> "Not installed"
        }
        val card = row(a.title, status)
        card.addView(TextView(this).apply {
            text = a.about
            setTextColor(CafeColors.LATTE)
            textSize = 13f
            setPadding(0, dp(4), 0, dp(4))
        })
        if (!a.available) return
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (!installed) actions += "Install" to { run("neko agent add ${a.install}", a.name) }
        if (installed) actions += "Start" to { start(a, hasKey) }
        actions += (if (hasKey) "Change key" else "Save key") to { saveKey(a) }
        if (!hasKey && a.keyUrl != null) actions += "Get a key" to { open(a.keyUrl) }
        val bar = buttons(*actions.toTypedArray(), into = card)
        bar.setPadding(0, dp(6), 0, 0)
        if (installed || a.custom) {
            card.setOnLongClickListener { remove(a, installed); true }
            card.addView(TextView(this).apply {
                text = "Long-press to remove"
                setTextColor(CafeColors.LATTE)
                textSize = 11f
            })
        }
    }

    private fun run(command: String, name: String) {
        SessionManager.runInNewSession(this, command, name)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        finish()
    }

    private fun start(a: Agent, hasKey: Boolean) {
        if (!hasKey) {
            dialog().setMessage("${a.title} needs ${a.keyVar}. Save a key first, or start anyway to sign in another way.")
                .setPositiveButton("Start anyway") { _, _ -> run(a.command, a.name) }
                .setNegativeButton("Save key") { _, _ -> saveKey(a) }
                .show()
            return
        }
        run(a.command, a.name)
    }

    private fun saveKey(a: Agent) {
        val input = EditText(this).apply {
            hint = a.keyVar
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val d = dialog()
            .setTitle("Save ${a.keyVar}")
            .setMessage("Paste your key. It is encrypted on this phone and used by new sessions.")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isEmpty()) return@setPositiveButton
                try {
                    AgentKeys.set(this, a.keyVar, value)
                    forgetCopiedKey(value)
                    Toast.makeText(this, "Saved. New sessions have ${a.keyVar}.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Could not save the key: ${e.message}", Toast.LENGTH_LONG).show()
                }
                rebuild()
            }
            .setNegativeButton("Cancel", null)
        // The clipboard is read only when Paste is tapped (Android shows a notice on every read).
        val cm = getSystemService(ClipboardManager::class.java)
        val canPaste = cm != null && cm.hasPrimaryClip()
        if (canPaste) d.setNeutralButton("Paste") { _, _ -> }
        val shown = d.show()
        shown.window?.let { w ->
            // The key never shows up in screenshots, screen recordings or the recent-apps preview,
            // and taps are ignored while another app draws over the dialog.
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            w.decorView.filterTouchesWhenObscured = true
        }
        if (canPaste) {
            shown.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val clip = cm!!.primaryClip
                if (clip != null && clip.itemCount > 0) input.setText(clip.getItemAt(0).coerceToText(this).toString().trim())
            }
        }
    }

    /** Once a pasted key is saved, take it off the clipboard so other apps cannot read it later. */
    private fun forgetCopiedKey(value: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        try {
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0 || clip.getItemAt(0).coerceToText(this).toString().trim() != value) return
            if (android.os.Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip()
            else cm.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
        } catch (_: Exception) {
        }
    }

    private fun remove(a: Agent, installed: Boolean) {
        dialog().setMessage("Remove ${a.title}?" + if (installed) " Its program is uninstalled; a saved key is kept." else "")
            .setPositiveButton("Remove") { _, _ ->
                if (a.custom) {
                    settings.customAgents = settings.customAgents.lines()
                        .filter { it.isNotBlank() && it.substringBefore('|') != a.name }.joinToString("\n")
                }
                if (installed) run("neko agent remove ${a.install}", "remove ${a.name}") else rebuild()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addCustom() {
        fun field(hint: String) = EditText(this).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        val pkg = field("npm package, e.g. @scope/agent-cli")
        val cmd = field("command it installs, e.g. agent")
        val key = field("key variable, e.g. MY_AGENT_API_KEY")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(pkg); addView(cmd); addView(key)
        }
        dialog()
            .setTitle("Add my agent")
            .setView(box)
            .setPositiveButton("Add and install") { _, _ ->
                val p = pkg.text.toString().trim()
                val c = cmd.text.toString().trim()
                val k = key.text.toString().trim().uppercase()
                when {
                    !p.matches(Regex("(@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*(@[A-Za-z0-9.^~_-]+)?")) ->
                        toast("That does not look like an npm package name")
                    !c.matches(Regex("[A-Za-z0-9._-]+")) -> toast("The command should be one word")
                    k.isNotEmpty() && !AgentKeys.isValidName(k) -> toast("The key variable should look like MY_API_KEY")
                    else -> {
                        val name = c
                        val lines = settings.customAgents.lines().filter { it.isNotBlank() && it.substringBefore('|') != name }
                        settings.customAgents = (lines + "$name|$p|$c|$k").joinToString("\n")
                        run("neko agent add $p", name)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            toast("No app can open $url")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
