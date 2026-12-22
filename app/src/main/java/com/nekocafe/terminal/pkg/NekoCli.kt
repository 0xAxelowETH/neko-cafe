package com.nekocafe.terminal.pkg

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.PrintStream
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Entry point of the package commands of `neko`. The `neko` shell script starts it with:
 *
 *   app_process -Djava.class.path=$NEKO_APK /system/bin com.nekocafe.terminal.pkg.NekoCli <args>
 *
 * so it runs as a plain command-line Java program (no Activity), sharing the app's
 * user id, files and network permission.
 */
object NekoCli {

    /**
     * Colors only when printing to the terminal: `neko list | grep x` or `neko menu > file`
     * get plain text. NO_COLOR (https://no-color.org) turns them off as well.
     */
    private val useColor: Boolean = System.getenv("NO_COLOR").isNullOrEmpty() && isTerminal(FileDescriptor.out)

    private fun ansi(code: String) = if (useColor) "\u001b[${code}m" else ""

    private val ORANGE = ansi("38;5;208")
    private val CREAM = ansi("38;5;223")
    private val DIM = ansi("2")
    private val BOLD = ansi("1")
    private val RED = ansi("31")
    private val GREEN = ansi("32")
    private val OFF = ansi("0")

    private val out: PrintStream = System.out

    @JvmStatic
    fun main(args: Array<String>) {
        val code = try {
            run(args.toList())
        } catch (e: NekoException) {
            error(e.message ?: "Unknown error")
            1
        } catch (e: Exception) {
            error("${e.javaClass.simpleName}: ${e.message}")
            1
        }
        out.flush()
        System.err.flush()
        exitProcess(code)
    }

    /**
     * Ends the process without the runtime's shutdown. Under app_process on Android 10 the
     * shutdown can crash or abort after a successful command ("Segmentation fault", or exit
     * code 134), and even Runtime.halt() still runs the C library's exit handlers, where the
     * abort happens. The app's native library offers _exit(), which skips them; halt() is the
     * fallback if it cannot be loaded. The work is done and flushed by then.
     */
    // load() with a full path: under app_process there is no app class loader that knows the
    // app's library folder, so loadLibrary() cannot find it. The path comes from the app itself.
    @android.annotation.SuppressLint("UnsafeDynamicallyLoadedCode")
    private fun exitProcess(code: Int) {
        val libDir = System.getenv("NEKO_LIBDIR")
        if (!libDir.isNullOrEmpty()) {
            try {
                System.load(File(libDir, "libcliterm.so").absolutePath)
                exitNow(code)
            } catch (_: Throwable) {
                // Not loadable here: fall back to halt().
            }
        }
        Runtime.getRuntime().halt(code)
    }

    @JvmStatic
    private external fun exitNow(code: Int)

    private fun run(args: List<String>): Int {
        val prefixPath = System.getenv("PREFIX") ?: throw NekoException("\$PREFIX is not set; run neko inside Neko Cafe")
        val prefix = File(prefixPath)
        val pm = PackageManager(
            prefix = prefix,
            // NEKO_ARCH installs packages built for another architecture (used by the tests).
            arch = System.getenv("NEKO_ARCH")?.takeIf { it.isNotBlank() }
                ?: PackageManager.detectArch(System.getProperty("os.arch")),
            out = ConsoleOutput(),
        )
        val command = args.firstOrNull() ?: "help"
        val rest = args.drop(1)

        // Requests for the running app: they need no package state.
        when (command) {
            "open" -> return open(rest)
            "share" -> return share(rest)
            "copy" -> return copy(rest)
            "paste" -> return paste()
            "setup-storage", "storage" -> return answer(bridge("storage"))
            "wake-lock" -> return answer(bridge("wake-lock"))
            "wake-unlock" -> return answer(bridge("wake-unlock"))
            "battery" -> return answer(bridge("battery"))
            "agent-key" -> return agentKey(rest)
            "notify" -> return notify(rest)
        }

        return when (command) {
            "menu", "search" -> menu(pm, rest.firstOrNull())
            "order", "install" -> withLock(prefix) { order(pm, rest) }
            "remove", "uninstall" -> withLock(prefix) { remove(pm, rest) }
            "list", "installed" -> list(pm)
            "info", "show" -> info(pm, rest)
            "refresh", "update" -> withLock(prefix) { refresh(pm) }
            "upgrade" -> withLock(prefix) { upgrade(pm) }
            "source" -> source(pm, rest)
            "files" -> files(pm, rest)
            "clean" -> withLock(prefix) { clean(pm) }
            else -> throw NekoException("Unknown command '$command'. Try: neko help")
        }
    }

    // ------------------------------------------------------------------
    // Commands
    // ------------------------------------------------------------------

    private fun menu(pm: PackageManager, term: String?): Int {
        val index = pm.index()
        val results = pm.search(term)
        val installed = pm.installed()
        out.println("$ORANGE$BOLD${index.title}$OFF ${DIM}(${pm.arch})$OFF")
        if (results.isEmpty()) {
            out.println(if (term == null) "The menu is empty." else "Nothing on the menu matches '$term'.")
            return 0
        }
        for (p in results) {
            val mark = when {
                installed[p.name] == p.version -> "$GREEN[installed]$OFF"
                installed.containsKey(p.name) -> "$ORANGE[update: ${installed[p.name]} -> ${p.version}]$OFF"
                p.fileFor(pm.arch) == null -> "$DIM[not for ${pm.arch}]$OFF"
                else -> ""
            }
            out.println("  $BOLD${p.name}$OFF $DIM${p.version}$OFF $mark")
            if (p.description.isNotEmpty()) out.println("      ${p.description}")
        }
        return 0
    }

    private fun order(pm: PackageManager, args: List<String>): Int {
        val reinstall = "--reinstall" in args
        // Flags such as -y / --yes are accepted for familiarity; neko never asks anyway.
        val names = args.filter { !it.startsWith("-") }
        if (names.isEmpty()) throw NekoException("What would you like to order? Usage: neko order <package>...")

        val plan = pm.resolve(pm.index(), names)
        val extras = plan.map { it.name }.filter { it !in names }
        out.println("${CREAM}Order:$OFF ${names.joinToString(", ")}" +
            if (extras.isNotEmpty()) " $DIM(+ ${extras.joinToString(", ")})$OFF" else "")

        val served = pm.order(names, reinstall)
        if (served.isEmpty()) {
            out.println("Everything is already on your table. ${DIM}(use --reinstall to brew again)$OFF")
        } else {
            out.println("$ORANGE=^.^=$OFF Enjoy!")
        }
        return 0
    }

    private fun remove(pm: PackageManager, args: List<String>): Int {
        val force = "--force" in args
        val names = args.filter { !it.startsWith("-") }
        if (names.isEmpty()) throw NekoException("Usage: neko remove <package>...")
        for (name in names) {
            pm.remove(name, force)
            out.println("Removed $BOLD$name$OFF")
        }
        return 0
    }

    private fun list(pm: PackageManager): Int {
        val installed = pm.installed()
        if (installed.isEmpty()) {
            out.println("Nothing installed yet. Browse with: neko menu")
            return 0
        }
        for ((name, version) in installed) out.println("  $BOLD$name$OFF $DIM$version$OFF")
        return 0
    }

    private fun files(pm: PackageManager, args: List<String>): Int {
        val name = args.firstOrNull { !it.startsWith("-") } ?: throw NekoException("Usage: neko files <package>")
        if (name !in pm.installed()) throw NekoException("'$name' is not installed")
        for (f in pm.filesOf(name)) out.println("${pm.prefix.path}/$f")
        return 0
    }

    private fun clean(pm: PackageManager): Int {
        val freed = pm.clean()
        out.println(if (freed > 0) "Cleared ${formatSize(freed)} of leftover downloads." else "Nothing to clean: the cup is spotless.")
        return 0
    }

    private fun info(pm: PackageManager, args: List<String>): Int {
        val name = args.firstOrNull() ?: throw NekoException("Usage: neko info <package>")
        val p = pm.index()[name] ?: throw NekoException("'$name' is not on the menu")
        val installed = pm.installed()[name]
        val file = p.fileFor(pm.arch)
        out.println("$BOLD${p.name}$OFF ${p.version}")
        if (p.description.isNotEmpty()) out.println("  ${p.description}")
        out.println("  Depends:   ${if (p.depends.isEmpty()) "-" else p.depends.joinToString(", ")}")
        out.println("  Available: ${p.files.keys.joinToString(", ")}")
        out.println("  Size:      ${if (file != null && file.size > 0) formatSize(file.size) else "-"}")
        out.println("  Installed: ${installed ?: "no"}")
        return 0
    }

    private fun refresh(pm: PackageManager): Int {
        warnIfInsecure(pm)
        val index = pm.refresh()
        out.println("Menu refreshed: ${index.packages.size} package(s) on ${index.title}")
        val updates = pm.upgradable()
        if (updates.isNotEmpty()) {
            out.println("${ORANGE}${updates.size} update(s) available:$OFF ${updates.joinToString(", ") { it.name }}")
            out.println("Run: neko upgrade")
        }
        return 0
    }

    private fun upgrade(pm: PackageManager): Int {
        val updates = pm.upgradable()
        if (updates.isEmpty()) {
            out.println("Everything is up to date.")
            return 0
        }
        pm.order(updates.map { it.name })
        return 0
    }

    private fun source(pm: PackageManager, args: List<String>): Int {
        val url = args.firstOrNull()
        if (url == null) {
            out.println(pm.source() ?: "No source set. Use: neko source <url>")
        } else {
            pm.setSource(url)
            out.println("Source set to ${pm.source()}")
            warnIfInsecure(pm)
            out.println("Fetch its menu with: neko refresh")
        }
        return 0
    }

    private fun warnIfInsecure(pm: PackageManager) {
        if (!pm.isInsecureSource()) return
        System.err.println(
            "${ORANGE}Warning:$OFF this source uses plain http://. Anyone on the network could change\n" +
                "the menu and its checksums. Use an https:// source unless this is a trusted local network."
        )
        System.err.flush()
    }

    // ------------------------------------------------------------------
    // Requests for the app (see BridgeServer)
    // ------------------------------------------------------------------

    /** neko notify [--title <title>] <text...>: a phone notification, e.g. after a long job. */
    private fun notify(args: List<String>): Int {
        var title = "Neko Cafe"
        val words = ArrayList<String>()
        var i = 0
        while (i < args.size) {
            if ((args[i] == "--title" || args[i] == "-t") && i + 1 < args.size) {
                title = args[i + 1]
                i += 2
            } else {
                words += args[i++]
            }
        }
        val text = words.joinToString(" ").ifEmpty { "Done" }
        return answer(bridge("notify", title, text))
    }

    private fun open(args: List<String>): Int {
        val target = args.firstOrNull { !it.startsWith("-") }
            ?: throw NekoException("Usage: neko open [--chooser] <file or URL>")
        val value = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(target)) target else absolute(target)
        return answer(bridge(*(listOf("open", value) + args.filter { it == "--chooser" }).toTypedArray()))
    }

    private fun share(args: List<String>): Int {
        if ("--text" in args) {
            val words = args.filter { it != "--text" }
            val text = if (words.isEmpty()) readStdin() else words.joinToString(" ")
            if (text.isEmpty()) throw NekoException("Nothing to share")
            return answer(bridge("share", "--text", text))
        }
        val file = args.firstOrNull { !it.startsWith("-") }
            ?: throw NekoException("Usage: neko share <file>   or   neko share --text <text>")
        return answer(bridge("share", absolute(file)))
    }

    private fun copy(args: List<String>): Int {
        val text = if (args.isEmpty()) readStdin() else args.joinToString(" ")
        return answer(bridge("copy", text))
    }

    private fun paste(): Int {
        val (code, text) = bridge("paste")
        if (code != BridgeProtocol.OK) throw NekoException(text)
        out.print(text)
        if (isTerminal(FileDescriptor.out) && text.isNotEmpty() && !text.endsWith("\n")) out.println()
        return 0
    }

    /** neko agent-key list | set <NAME> (the key is read from stdin) | delete <NAME> */
    private fun agentKey(args: List<String>): Int {
        when (args.firstOrNull()) {
            "list" -> {
                val (code, names) = bridge("agent-key", "list")
                if (code != BridgeProtocol.OK) throw NekoException(names)
                if (names.isNotEmpty()) out.println(names)
                return 0
            }
            "set" -> {
                val name = args.getOrNull(1) ?: throw NekoException("Usage: neko agent-key set <NAME>  (key on stdin)")
                // From stdin, never from the command line: arguments are visible to other processes.
                val value = readStdin().trim()
                return answer(bridge("agent-key", "set", name, value))
            }
            "delete" -> {
                val name = args.getOrNull(1) ?: throw NekoException("Usage: neko agent-key delete <NAME>")
                return answer(bridge("agent-key", "delete", name))
            }
        }
        throw NekoException("Usage: neko agent-key list | set <NAME> | delete <NAME>")
    }

    private fun bridge(vararg request: String): Pair<Int, String> {
        val socket = android.net.LocalSocket()
        try {
            socket.connect(android.net.LocalSocketAddress(BridgeProtocol.SOCKET_NAME))
        } catch (e: IOException) {
            socket.close()
            throw NekoException("Cannot reach the Neko Cafe app. Is it open? (${e.message})")
        }
        socket.use { s ->
            // The socket name is public (abstract namespace): another app could take it first.
            // Talk only to a server running as this app, before anything (like an API key) is sent.
            val peer = try {
                s.peerCredentials.uid
            } catch (e: IOException) {
                throw NekoException("Cannot check who answers the bridge (${e.message})")
            }
            if (peer != android.os.Process.myUid()) {
                throw NekoException(
                    "Another app (uid $peer) answered in place of Neko Cafe; nothing was sent. " +
                        "Restart Neko Cafe, and uninstall apps you do not trust.",
                )
            }
            s.soTimeout = 60_000
            BridgeProtocol.writeRequest(DataOutputStream(s.outputStream), request.toList())
            return BridgeProtocol.readResponse(DataInputStream(s.inputStream))
        }
    }

    private fun answer(response: Pair<Int, String>): Int {
        val (code, message) = response
        if (code == BridgeProtocol.FAILED) throw NekoException(message)
        if (message.isNotEmpty()) out.println(message)
        return 0
    }

    /** A path made absolute against the shell's working directory (passed as PWD by neko). */
    private fun absolute(path: String): String {
        val f = File(path)
        if (f.isAbsolute) return f.path
        val pwd = System.getenv("PWD")?.takeIf { it.startsWith("/") } ?: System.getProperty("user.dir") ?: "/"
        return File(pwd, path).path
    }

    private fun readStdin(): String = System.`in`.readBytes().toString(Charsets.UTF_8)

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Prevents two neko commands from changing $PREFIX at the same time. */
    private fun withLock(prefix: File, block: () -> Int): Int {
        val lockFile = File(prefix, "var/lib/neko/lock").apply { parentFile?.mkdirs() }
        RandomAccessFile(lockFile, "rw").use { raf ->
            val lock = raf.channel.tryLock()
                ?: throw NekoException("Another neko command is running. Please wait for it to finish.")
            try {
                return block()
            } finally {
                lock.release()
            }
        }
    }

    private fun error(message: String) {
        System.err.println("${RED}neko:$OFF $message")
        System.err.flush()
    }

    private fun isTerminal(fd: FileDescriptor): Boolean = try {
        android.system.Os.isatty(fd)
    } catch (_: Throwable) {
        false // not on Android (e.g. a JVM test run)
    }

    // Locale.ROOT: the app's text is English, so "1.5 MB" stays "1.5 MB" on any system language.
    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private class ConsoleOutput : PackageManager.Output {
        private var lastPercent = -1

        override fun step(message: String) {
            lastPercent = -1
            NekoCli.out.println("$CREAM$message$OFF")
        }

        override fun progress(done: Long, total: Long) {
            if (total <= 0) return
            val percent = (done * 100 / total).toInt().coerceIn(0, 100)
            if (percent == lastPercent) return
            lastPercent = percent
            val width = 20
            val filled = percent * width / 100
            val bar = "#".repeat(filled) + "-".repeat(width - filled)
            NekoCli.out.print(String.format(Locale.ROOT, "\r  [%s] %3d%%  %s", bar, percent, NekoCli.formatSize(total)))
            if (percent == 100) NekoCli.out.println()
            NekoCli.out.flush()
        }

        override fun done(message: String) {
            NekoCli.out.println("  $GREEN$message$OFF")
        }
    }
}
