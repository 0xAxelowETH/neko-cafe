package com.nekocafe.terminal

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.nekocafe.terminal.pkg.PackageIndex
import com.nekocafe.terminal.pkg.PackageManager
import com.nekocafe.terminal.ui.CafeScreen
import com.nekocafe.terminal.view.CafeColors
import java.io.File
import kotlin.concurrent.thread

/**
 * The package menu with Install / Update / Remove buttons. The work itself runs as a
 * `pkg` command in a new terminal session, so its output (and any question) is visible.
 */
class PackagesActivity : CafeScreen() {

    override val screenTitle = "Packages"
    private val main = Handler(Looper.getMainLooper())

    private val pm by lazy {
        PackageManager(
            prefix = File(filesDir, "usr"),
            arch = PackageManager.detectArch(System.getProperty("os.arch")),
        )
    }

    private var index: PackageIndex? = null
    private var installed: Map<String, String> = emptyMap()
    private var error: String? = null
    private var loading = true
    private var filter = ""
    private var list: LinearLayout? = null

    override fun onResume() {
        super.onResume()
        load(refresh = false)
    }

    private fun load(refresh: Boolean) {
        loading = true
        thread(name = "NekoMenu") {
            val result = try {
                Triple(if (refresh) pm.refresh() else pm.index(), pm.installed(), null as String?)
            } catch (e: Exception) {
                Triple(null, pm.installed(), e.message ?: e.toString())
            }
            main.post {
                if (isFinishing) return@post
                index = result.first ?: index
                installed = result.second
                error = result.third
                loading = false
                showList()
            }
        }
    }

    override fun build() {
        val search = EditText(this).apply {
            hint = "Search packages"
            setText(filter)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setTextColor(CafeColors.CREAM)
            setHintTextColor(CafeColors.LATTE)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    filter = s?.toString()?.trim() ?: ""
                    showList()
                }
            })
        }
        content.addView(search)
        buttons(
            "Refresh menu" to { load(refresh = true); showList() },
            "Update all" to { run("pkg update && pkg upgrade -y", "upgrade") },
        )
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        showList()
    }

    private fun showList() {
        val box = list ?: return
        box.removeAllViews()
        fun note(text: String) = box.addView(TextView(this).apply {
            this.text = text
            setTextColor(CafeColors.LATTE)
            textSize = 14f
            setPadding(0, dp(12), 0, dp(12))
        })
        if (loading && index == null) { note("Reading the menu…"); return }
        error?.let { note("Could not read the menu: $it") }
        val idx = index ?: return
        val t = filter.lowercase()
        val shown = idx.packages.values
            .filter { t.isEmpty() || t in it.name.lowercase() || t in it.description.lowercase() }
            .sortedWith(compareBy({ it.name !in installed }, { it.name }))
        val updates = shown.count { installed[it.name]?.let { v -> v != it.version } == true }
        note("${idx.packages.size} on ${idx.title} · ${installed.size} installed" + if (updates > 0) " · $updates updates" else "")
        for (p in shown) {
            val have = installed[p.name]
            val forThisPhone = p.fileFor(pm.arch) != null
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(CafeColors.ROAST)
                }
            }
            card.addView(TextView(this).apply {
                text = "${p.name}  ${p.version}"
                setTextColor(CafeColors.CREAM)
                textSize = 16f
            })
            card.addView(TextView(this).apply {
                text = p.description + when {
                    have == null -> ""
                    have != p.version -> "\nInstalled: $have (update available)"
                    else -> "\nInstalled"
                } + if (!forThisPhone) "\nNo build for this phone (${pm.arch})" else ""
                setTextColor(CafeColors.LATTE)
                textSize = 13f
            })
            val actions = mutableListOf<Pair<String, () -> Unit>>()
            if (forThisPhone && have == null) actions += "Install" to { run("pkg install -y ${p.name}", p.name) }
            if (forThisPhone && have != null && have != p.version) actions += "Update" to { run("pkg install -y ${p.name}", p.name) }
            if (have != null) actions += "Remove" to { confirmRemove(p.name) }
            if (actions.isNotEmpty()) buttons(*actions.toTypedArray(), into = card)
            box.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) })
        }
    }

    private fun confirmRemove(name: String) {
        dialog().setMessage("Remove $name?")
            .setPositiveButton("Remove") { _, _ -> run("pkg uninstall $name", "remove $name") }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun run(command: String, name: String) {
        SessionManager.runInNewSession(this, command, name)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        finish()
    }
}
