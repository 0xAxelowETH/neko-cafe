package com.nekocafe.terminal

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import com.nekocafe.terminal.pkg.BridgeProtocol
import com.nekocafe.terminal.pkg.BridgeProtocol.ASKED
import com.nekocafe.terminal.pkg.BridgeProtocol.FAILED
import com.nekocafe.terminal.pkg.BridgeProtocol.OK
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Lets commands in the shell ask the app for things only an app can do: open a file or link
 * in another app, share, use the clipboard, set up shared storage, keep the phone awake,
 * and store API keys. `neko open`, `neko copy`, ... talk to it through [BridgeProtocol].
 *
 * The socket is in the abstract namespace, which any app could connect to, so every
 * connection is checked: only processes of this app's own user id are answered.
 */
class BridgeServer(private val service: TerminalService) {

    private val context: Context = service.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var server: LocalServerSocket? = null

    fun start() {
        if (server != null) return
        val socket = try {
            LocalServerSocket(BridgeProtocol.SOCKET_NAME)
        } catch (_: IOException) {
            return // another copy of the app (e.g. a second user profile) has the name
        }
        server = socket
        Thread({ acceptLoop(socket) }, "neko-bridge").apply { isDaemon = true }.start()
    }

    fun stop() {
        val s = server ?: return
        server = null
        try {
            s.close()
        } catch (_: IOException) {
        }
    }

    private fun acceptLoop(socket: LocalServerSocket) {
        while (server === socket) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            Thread({ serve(client) }, "neko-bridge-client").apply { isDaemon = true }.start()
        }
    }

    private fun serve(client: LocalSocket) {
        client.use { s ->
            try {
                val out = DataOutputStream(s.outputStream)
                if (s.peerCredentials.uid != Process.myUid()) {
                    BridgeProtocol.writeResponse(out, FAILED, "not allowed")
                    return
                }
                val request = BridgeProtocol.readRequest(DataInputStream(s.inputStream))
                val (code, message) = try {
                    handle(request)
                } catch (e: Exception) {
                    FAILED to (e.message ?: e.javaClass.simpleName)
                }
                BridgeProtocol.writeResponse(out, code, message)
            } catch (_: IOException) {
                // The command went away; nothing to answer.
            }
        }
    }

    private fun handle(request: List<String>): Pair<Int, String> {
        val args = request.drop(1)
        return when (request[0]) {
            "ping" -> OK to "pong"
            "open" -> open(args)
            "share" -> share(args)
            "copy" -> onMain {
                clipboard().setPrimaryClip(ClipData.newPlainText("Neko Cafe", args.firstOrNull() ?: ""))
                OK to ""
            }
            "paste" -> onMain {
                val clip = clipboard().primaryClip
                val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else ""
                OK to text
            }
            "storage" -> storage()
            "wake-lock" -> onMain { service.setWakeLock(true); OK to "The phone stays awake while sessions run." }
            "wake-unlock" -> onMain { service.setWakeLock(false); OK to "Wake lock released." }
            "battery" -> battery()
            "agent-key" -> agentKey(args)
            "notify" -> onMain {
                val title = args.getOrNull(0)?.take(200)?.ifBlank { null } ?: "Neko Cafe"
                val text = args.getOrNull(1)?.take(2000) ?: ""
                TerminalService.postUserNotification(context, title, text)
                OK to ""
            }
            else -> FAILED to "unknown request '${request[0]}' (is the app up to date?)"
        }
    }

    // ---- open / share ----

    private fun open(args: List<String>): Pair<Int, String> {
        val target = args.firstOrNull() ?: return FAILED to "nothing to open"
        val intent = if (looksLikeUrl(target)) {
            Intent(Intent.ACTION_VIEW, Uri.parse(target))
        } else {
            val file = File(target)
            if (!file.isFile) return FAILED to "no such file: $target"
            val uri = FilesProvider.uriFor(context, file)
                ?: return FAILED to "only files in Neko Cafe's folders or shared storage can be opened"
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, FilesProvider.mimeTypeOf(file.name))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = "--chooser" in args
        return startActivity(if (chooser) Intent.createChooser(intent, "Open with") else intent)
    }

    private fun share(args: List<String>): Pair<Int, String> {
        val textMode = "--text" in args
        val value = args.firstOrNull { it != "--text" } ?: return FAILED to "nothing to share"
        val send = Intent(Intent.ACTION_SEND)
        if (textMode) {
            send.type = "text/plain"
            send.putExtra(Intent.EXTRA_TEXT, value)
        } else {
            val file = File(value)
            if (!file.isFile) return FAILED to "no such file: $value"
            val uri = FilesProvider.uriFor(context, file)
                ?: return FAILED to "only files in Neko Cafe's folders or shared storage can be shared"
            send.type = FilesProvider.mimeTypeOf(file.name)
            send.putExtra(Intent.EXTRA_STREAM, uri)
            send.clipData = ClipData.newRawUri(file.name, uri)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun looksLikeUrl(s: String) =
        Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(s) && !s.startsWith("/") &&
            !s.startsWith("file:", ignoreCase = true)

    private fun startActivity(intent: Intent): Pair<Int, String> = onMain {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            OK to ""
        } catch (_: ActivityNotFoundException) {
            FAILED to "no app on this phone can open that"
        }
    }

    // ---- storage / battery ----

    private fun storage(): Pair<Int, String> {
        if (StorageAccess.isAllowed(context)) {
            val dir = StorageAccess.createLinks(context)
            return OK to "Shared storage is linked in ${dir.absolutePath}"
        }
        return onMain {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_SETUP_STORAGE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            ASKED to if (StorageAccess.usesSettingsScreen) {
                "Turn on \"Allow access to manage all files\" for Neko Cafe on the screen;\n~/storage appears when you come back."
            } else {
                "Allow storage access on the screen; ~/storage appears once you do."
            }
        }
    }

    private fun battery(): Pair<Int, String> {
        val pm = context.getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(context.packageName)) {
            return OK to "Battery optimization is already off for Neko Cafe."
        }
        @Suppress("BatteryLife") // a terminal must keep long jobs running; the user decides
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        val (code, message) = startActivity(intent)
        return if (code == OK) ASKED to "Choose Allow on the screen to let sessions run in the background." else code to message
    }

    // ---- agent keys ----

    private fun agentKey(args: List<String>): Pair<Int, String> {
        when (args.firstOrNull()) {
            "list" -> return OK to AgentKeys.names(context).joinToString("\n")
            "set" -> {
                val name = args.getOrNull(1) ?: return FAILED to "which key?"
                if (!AgentKeys.isValidName(name)) return FAILED to "not a valid variable name: $name"
                val value = args.getOrNull(2)?.trim().orEmpty()
                if (value.isEmpty()) return FAILED to "the key is empty"
                AgentKeys.set(context, name, value)
                return OK to "Saved $name. Sessions you open from now on have it."
            }
            "delete" -> {
                val name = args.getOrNull(1) ?: return FAILED to "which key?"
                return if (AgentKeys.delete(context, name)) OK to "Deleted $name." else FAILED to "$name is not stored"
            }
        }
        return FAILED to "usage: agent-key list | set <NAME> <value> | delete <NAME>"
    }

    // ---- helpers ----

    private fun clipboard() = context.getSystemService(ClipboardManager::class.java)

    /** Runs [block] on the main thread (UI and clipboard calls belong there) and waits for it. */
    private fun onMain(block: () -> Pair<Int, String>): Pair<Int, String> {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var result: Pair<Int, String> = FAILED to "the app did not answer in time"
        val done = CountDownLatch(1)
        main.post {
            result = try {
                block()
            } catch (e: Exception) {
                FAILED to (e.message ?: e.javaClass.simpleName)
            }
            done.countDown()
        }
        done.await(10, TimeUnit.SECONDS)
        return result
    }
}
