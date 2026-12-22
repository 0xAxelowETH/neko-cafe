package com.nekocafe.terminal

import android.content.Context
import com.nekocafe.terminal.pkg.PackageManager
import java.io.File

class ShellConfig(
    val shell: String,
    val args: Array<String>,
    val cwd: String,
    val env: Array<String>,
    val motd: String,
)

/**
 * Prepares a Unix-like directory layout:
 *   files/home      -> $HOME
 *   files/usr       -> $PREFIX
 *   files/usr/bin   -> added to $PATH (put your own programs/scripts here)
 *   files/usr/tmp   -> $TMPDIR
 */
object ShellEnvironment {

    /** The official package menu (signed; see PackageManager). */
    const val DEFAULT_SOURCE = PackageManager.OFFICIAL_SOURCE

    /** A line of assets/apt that tells our apt script apart from a real one. */
    private const val APT_MARKER = "# apt - common apt commands for Neko Cafe"

    fun prepare(context: Context): ShellConfig {
        val files = context.filesDir
        val home = File(files, "home").apply { mkdirs() }
        val prefix = File(files, "usr").apply { mkdirs() }
        val bin = File(prefix, "bin").apply { mkdirs() }
        val tmp = File(prefix, "tmp").apply { mkdirs() }

        // ~/.mkshrc is only created once so user changes are kept.
        val rc = File(home, ".mkshrc")
        if (!rc.exists()) copyAsset(context, "mkshrc", rc)

        // The `neko` and `pkg` commands are refreshed on every start so they stay up to date.
        installAsset(context, "neko", File(bin, "neko"), executable = true)
        installAsset(context, "pkg", File(bin, "pkg"), executable = true)
        // `apt` forwards to pkg, unless a package has installed a real apt there.
        val apt = File(bin, "apt")
        if (!apt.exists() || apt.readText().contains(APT_MARKER)) {
            installAsset(context, "apt", apt, executable = true)
        }

        // The official menu is the default package source; `neko source <url>` changes it.
        val sources = File(prefix, "etc/neko/sources")
        if (!sources.exists()) {
            sources.parentFile?.mkdirs()
            sources.writeText("# Neko Cafe package source (base URL that contains index.json)\n$DEFAULT_SOURCE\n")
        }

        // Use bash if the user has placed one in $PREFIX/bin, otherwise Android's built-in shell.
        val userBash = File(bin, "bash")
        val shell = if (userBash.canExecute()) userBash.absolutePath else "/system/bin/sh"

        val env = LinkedHashMap(System.getenv())
        env["HOME"] = home.absolutePath
        env["PREFIX"] = prefix.absolutePath
        env["TMPDIR"] = tmp.absolutePath
        env["PATH"] = bin.absolutePath + ":" + (System.getenv("PATH") ?: "/system/bin:/system/xbin")
        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        env["LANG"] = "en_US.UTF-8"
        // Claude Code (neko agent add claude) is pinned to the last version that runs on
        // Node.js; its self-updater would replace it with a native program made for Linux.
        // It also uses ripgrep from the menu instead of a bundled one built for Linux.
        env["DISABLE_AUTOUPDATER"] = "1"
        env["USE_BUILTIN_RIPGREP"] = "0"
        env["SHELL"] = shell
        env["ENV"] = rc.absolutePath // read by mksh for every interactive shell
        // `neko` runs its package manager from the app's APK through app_process.
        env["NEKO_APK"] = context.applicationInfo.sourceDir
        // ...and loads the app's native library from here to end the process cleanly.
        env["NEKO_LIBDIR"] = context.applicationInfo.nativeLibraryDir
        // Lets "#!/usr/bin/env node", "#!/bin/sh" and /usr/bin/... paths work (see neko_exec.c).
        val shim = File(context.applicationInfo.nativeLibraryDir, "libnekoexec.so")
        if (shim.isFile) env["LD_PRELOAD"] = shim.absolutePath
        // API keys stored with `neko agent key` (encrypted with the Android Keystore).
        // They never replace a variable the terminal has set (PATH, LD_PRELOAD, ...).
        for ((name, value) in AgentKeys.all(context)) if (name !in env) env[name] = value
        // Libraries of packages are found through the RUNPATH they are built with
        // ($PREFIX/lib). LD_LIBRARY_PATH is not set on purpose: it would also apply to
        // Android's own programs and could make them load an incompatible library.

        return ShellConfig(
            shell = shell,
            args = arrayOf(File(shell).name),
            cwd = home.absolutePath,
            env = env.map { (k, v) -> "$k=$v" }.toTypedArray(),
            motd = buildMotd(),
        )
    }

    private fun copyAsset(context: Context, name: String, target: File) {
        context.assets.open(name).use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }

    /**
     * Installs an asset only if it changed, through a temporary file and a rename, so a shell
     * in another session that is reading the old file at that moment never sees a half-written one.
     */
    private fun installAsset(context: Context, name: String, target: File, executable: Boolean) {
        val bytes = context.assets.open(name).use { it.readBytes() }
        if (target.isFile && target.canExecute() == executable && target.readBytes().contentEquals(bytes)) return
        val tmp = File(target.parentFile, ".${target.name}.new")
        tmp.writeBytes(bytes)
        if (executable) tmp.setExecutable(true, true)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            copyAsset(context, name, target) // fall back to a plain copy
            if (executable) target.setExecutable(true, true)
        }
    }

    private fun buildMotd(): String {
        val steam = "\u001b[2;37m"
        val cup = "\u001b[38;5;223m"
        val cat = "\u001b[38;5;208m"
        val bold = "\u001b[1m"
        val off = "\u001b[0m"

        val art = """
            |$steam    ( (      $cat  /\_/\
            |$steam     ) )     $cat ( o.o )
            |$cup  .________.  $cat  > ^ <
            |$cup  |  >_    |]
            |$cup  \________/$off
            |
            |$bold${cat}Welcome to Neko Cafe!$off  A cozy terminal for Android.
            |What would you like to order today?
            |
            |  - Tap the screen to show the keyboard, pinch to zoom
            |  - Long-press to select text, then Copy, Paste or More… for the menu
            |  - Tap + for a new session, long-press a tab to close it
            |  - Type ${bold}neko$off to meet the barista
            |  - Install software with ${bold}pkg update$off, then ${bold}pkg install python$off
            |  - Add an AI agent with ${bold}neko agent add gemini$off
            |
            |""".trimMargin()
        return art.replace("\n", "\r\n")
    }
}
