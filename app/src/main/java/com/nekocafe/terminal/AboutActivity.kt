package com.nekocafe.terminal

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.nekocafe.terminal.ui.CafeScreen
import com.nekocafe.terminal.view.CafeColors
import java.security.MessageDigest

/** About: version, links, the release certificate, licenses, privacy and DYOR. */
class AboutActivity : CafeScreen() {

    companion object {
        const val REPO = "https://github.com/0xAxelowETH/neko-cafe"
        const val MENU_SITE = "https://0xaxeloweth.github.io/neko-cafe/"
    }

    override val screenTitle = "About Neko Cafe"

    private val version: String by lazy {
        try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (_: PackageManager.NameNotFoundException) {
            "?"
        }
    }

    override fun build() {
        val head = SpannableStringBuilder()
        head.append(" /\\_/\\\n( o.o )  Neko Cafe\n > ^ <   A cozy terminal for Android")
        paragraph(head).apply {
            typeface = Typeface.MONOSPACE
            setTextColor(CafeColors.GINGER)
        }
        paragraph("Version $version · Android ${Build.VERSION.RELEASE} · ${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"}", secondary = true)

        val dyor = SpannableStringBuilder("DYOR — Do Your Own Research\n")
        dyor.setSpan(StyleSpan(Typeface.BOLD), 0, dyor.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        dyor.setSpan(RelativeSizeSpan(1.25f), 0, dyor.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        dyor.append(
            "Neko Cafe is free software, given as it is, without warranty. Read what a command or " +
                "script does before you run it, keep your API keys and wallets to yourself, and check " +
                "anything that handles money or private data.",
        )
        section("Before you start")
        paragraph(dyor)

        section("Links")
        row("Source code", REPO) { open(REPO) }
        row("Package menu", MENU_SITE) { open(MENU_SITE) }
        row("Usage guide", "Every command, with examples") { open("$REPO/blob/main/docs/USAGE.md") }
        row("Report a problem", "Opens a new issue with your app and Android version filled in") { reportProblem() }
        row("Security", "How to report a vulnerability privately") { open("$REPO/security/policy") }

        section("Privacy")
        paragraph(
            "Neko Cafe has no accounts, ads, analytics or trackers. It connects to the internet only when " +
                "you ask: to download the package menu and packages (from GitHub), and for what you run in " +
                "the terminal. Your files stay in the app's own storage unless you share them. API keys saved " +
                "for AI agents are encrypted with the Android Keystore and never leave the phone, except to " +
                "the agent you run with them.",
        )

        section("Is this copy genuine?")
        val cert = certificateSha256()
        paragraph(
            "Official releases are signed with the Neko Cafe key. Compare this fingerprint with the one in the README.",
            secondary = true,
        )
        row("Signing certificate (SHA-256)", cert ?: "unknown") {
            if (cert != null) {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("certificate", cert))
                Toast.makeText(this, "Fingerprint copied", Toast.LENGTH_SHORT).show()
            }
        }

        section("Licenses")
        row("Neko Cafe", "Apache License 2.0") { open("$REPO/blob/main/LICENSE") }
        row("JetBrains Mono font", "SIL Open Font License 1.1") { showAsset("fonts/JetBrainsMono-OFL.txt") }
        row("Packages on the menu", "Each keeps its own license (GPL, MIT, BSD, …); see neko info <package>") {
            open(MENU_SITE)
        }
        gap(16)
        paragraph("Made with ☕ and 🐱", secondary = true)
    }

    private fun certificateSha256(): String? = try {
        val bytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            @android.annotation.SuppressLint("PackageManagerGetSignatures")
            val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        }
        bytes?.let { b -> MessageDigest.getInstance("SHA-256").digest(b).joinToString(":") { "%02x".format(it) } }
    } catch (_: Exception) {
        null
    }

    private fun reportProblem() {
        val body = """
            |**What happened?**
            |
            |
            |**What did you expect?**
            |
            |
            |**Steps to reproduce**
            |1.
            |
            |---
            |App: $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.joinToString()}
        """.trimMargin()
        open("$REPO/issues/new?labels=bug&body=" + Uri.encode(body))
    }

    private fun showAsset(name: String) {
        val text = try {
            assets.open(name).bufferedReader().use { it.readText() }
        } catch (_: java.io.IOException) {
            "Not found"
        }
        val tv = TextView(this).apply {
            this.text = text
            setTextIsSelectable(true)
            textSize = 12f
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        dialog().setView(ScrollView(this).apply { addView(tv) }).setPositiveButton("OK", null).show()
    }

    private fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show()
        }
    }
}
