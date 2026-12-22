package com.nekocafe.terminal

import android.content.Context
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

    fun prepare(context: Context): ShellConfig {
        val files = context.filesDir
        val home = File(files, "home").apply { mkdirs() }
        val prefix = File(files, "usr").apply { mkdirs() }
        val bin = File(prefix, "bin").apply { mkdirs() }
        val tmp = File(prefix, "tmp").apply { mkdirs() }

        // ~/.mkshrc is only created once so user changes are kept.
        val rc = File(home, ".mkshrc")
        if (!rc.exists()) copyAsset(context, "mkshrc", rc)

        // The `neko` command is refreshed on every start so it stays up to date.
        installAsset(context, "neko", File(bin, "neko"), executable = true)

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
        env["SHELL"] = shell
        env["ENV"] = rc.absolutePath // read by mksh for every interactive shell
        // `neko` runs its package manager from the app's APK through app_process.
        env["NEKO_APK"] = context.applicationInfo.sourceDir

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
            |  - Programs in ${'$'}PREFIX/bin can be run directly
            |
            |""".trimMargin()
        return art.replace("\n", "\r\n")
    }
}
