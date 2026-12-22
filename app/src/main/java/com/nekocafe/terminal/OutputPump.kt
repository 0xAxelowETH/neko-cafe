package com.nekocafe.terminal

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Semaphore

/**
 * Reads a process's output on its own thread and hands it to the UI thread in chunks.
 *
 * At most [maxPending] chunks wait for the UI thread at any time. When a program prints faster
 * than the screen can keep up (`yes`, `cat` on a huge file), the reader simply waits, which
 * in turn makes the program wait on its PTY, instead of queueing output until memory runs out.
 */
class OutputPump(
    private val input: InputStream,
    /** Runs a task on the UI thread (Handler.post in the app). */
    private val post: (Runnable) -> Unit,
    /** Called on the UI thread with each chunk, in order. */
    private val onChunk: (ByteArray) -> Unit,
    private val maxPending: Int = 16,
    private val chunkSize: Int = 8192,
) {
    private val slots = Semaphore(maxPending)
    private var thread: Thread? = null

    fun start(name: String) {
        thread = Thread({ pump() }, name).apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Waits until all output has been read and handed over, or [timeoutMs] passed (a
     * background job may keep the terminal open after the shell has exited).
     */
    fun awaitEnd(timeoutMs: Long) {
        thread?.join(timeoutMs)
    }

    private fun pump() {
        val buffer = ByteArray(chunkSize)
        try {
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                val chunk = buffer.copyOf(n)
                slots.acquire()
                post(Runnable {
                    try {
                        onChunk(chunk)
                    } finally {
                        slots.release()
                    }
                })
            }
        } catch (_: IOException) {
            // PTY closed: the process has ended.
        } catch (_: InterruptedException) {
        }
    }
}
