package com.nekocafe.terminal

import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.nekocafe.terminal.emulator.TerminalEmulator
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors

/**
 * One terminal session = one shell process inside a PTY + one emulator.
 * The process is started once the screen size is first known ([updateSize]).
 */
class TerminalSession(
    val id: Int,
    private val config: ShellConfig,
    private val client: Client,
) {
    interface Client {
        fun onTextChanged(session: TerminalSession)
        fun onTitleChanged(session: TerminalSession)
        fun onSessionFinished(session: TerminalSession)
        /** The program rang the bell (BEL). */
        fun onBell(session: TerminalSession) {}
    }

    /** A name the user gave this session (tab long-press → Rename); overrides [title]. */
    var customTitle: String? = null

    /** Typed into the shell as soon as it starts (e.g. "pkg install -y python\r"). */
    var initialInput: String? = null

    var emulator: TerminalEmulator? = null
        private set
    var isRunning = false
        private set
    var exitStatus = 0
        private set

    private var pid = -1
    private var fd = -1
    private var pfd: ParcelFileDescriptor? = null
    private var output: FileOutputStream? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()

    val title: String
        get() = customTitle?.takeIf { it.isNotBlank() }
            ?: emulator?.title?.takeIf { it.isNotBlank() } ?: config.args.firstOrNull() ?: "sh"

    fun updateSize(cols: Int, rows: Int) {
        val emu = emulator
        if (emu == null) {
            start(cols, rows)
        } else {
            emu.resize(cols, rows)
            if (isRunning) Pty.setWindowSize(fd, rows, cols)
        }
    }

    private fun start(cols: Int, rows: Int) {
        val emu = TerminalEmulator(cols, rows) { bytes -> write(bytes) }
        emu.onTitleChanged = { client.onTitleChanged(this) }
        emu.onBell = { client.onBell(this) }
        emulator = emu
        emu.appendText(config.motd)

        val pidOut = IntArray(1)
        try {
            fd = Pty.createSubprocess(config.shell, config.cwd, config.args, config.env, pidOut, rows, cols)
        } catch (e: RuntimeException) {
            emu.appendText("\r\n\u001b[31mFailed to start the shell: ${e.message}\u001b[0m\r\n")
            return
        }
        pid = pidOut[0]
        isRunning = true

        val p = ParcelFileDescriptor.adoptFd(fd)
        pfd = p
        output = FileOutputStream(p.fileDescriptor)
        val input = FileInputStream(p.fileDescriptor)

        val pump = OutputPump(input, post = { mainHandler.post(it) }, onChunk = { chunk ->
            emulator?.append(chunk, chunk.size)
            client.onTextChanged(this)
        })
        pump.start("TermReader-$id")
        initialInput?.let { write(it) }
        initialInput = null
        Thread({
            val code = Pty.waitFor(pid)
            // Let the last output reach the screen before the "[Process completed]" line.
            pump.awaitEnd(EXIT_OUTPUT_WAIT_MS)
            mainHandler.post { onProcessExit(code) }
        }, "TermWaiter-$id").apply { isDaemon = true }.start()
    }

    private fun onProcessExit(code: Int) {
        isRunning = false
        exitStatus = code
        val desc = if (code >= 0) "code $code" else "signal ${-code}"
        emulator?.appendText("\r\n\u001b[2m[Process completed ($desc) - press Enter to close this session]\u001b[0m")
        client.onTextChanged(this)
        client.onSessionFinished(this)
        writer.shutdown()
        try {
            pfd?.close()
        } catch (_: IOException) {
        }
    }

    fun write(data: ByteArray) {
        if (!isRunning) return
        val out = output ?: return
        try {
            writer.execute {
                try {
                    out.write(data)
                } catch (_: IOException) {
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    fun write(text: String) = write(text.toByteArray(Charsets.UTF_8))

    /** Sends one character, optionally prefixed with ESC (for the Alt key). */
    fun writeCodePoint(prependEscape: Boolean, codePoint: Int) {
        val sb = StringBuilder()
        if (prependEscape) sb.append('\u001b')
        sb.appendCodePoint(codePoint)
        write(sb.toString())
    }

    /**
     * Forcefully stops the shell and every process started from it, background jobs included.
     * Only done while the shell is alive: after it has exited its pid may already be reused.
     */
    fun finish() {
        if (!isRunning || pid <= 0) return
        val members = ProcessTree.sessionMembers(pid).filter { it != pid }
        for (p in members + pid) {
            try {
                Os.kill(p, OsConstants.SIGKILL)
            } catch (_: ErrnoException) {
                // Already gone.
            }
        }
    }

    private companion object {
        /** How long to wait for remaining output after the shell exited. */
        const val EXIT_OUTPUT_WAIT_MS = 1000L
    }
}
