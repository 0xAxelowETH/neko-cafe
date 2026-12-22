package com.nekocafe.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class OutputPumpTest {

    /** Endless output, like `yes`. */
    private class EndlessInput : InputStream() {
        override fun read(): Int = 'y'.code
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            b.fill('y'.code.toByte(), off, off + len)
            return len
        }
    }

    @Test
    fun aSlowUiThreadMakesTheReaderWaitInsteadOfQueueingForever() {
        val queue = LinkedBlockingQueue<Runnable>() // stands in for the UI thread's message queue
        val pump = OutputPump(EndlessInput(), post = { queue.add(it) }, onChunk = {}, maxPending = 4, chunkSize = 16)
        pump.start("test-reader")

        Thread.sleep(300) // the "UI thread" is busy and handles nothing
        assertEquals(4, queue.size)

        // Once the UI thread catches up, reading continues, but never more than 4 ahead.
        repeat(10) { queue.poll(1, TimeUnit.SECONDS)!!.run() }
        Thread.sleep(100)
        assertEquals(4, queue.size)
    }

    @Test
    fun deliversAllOutputInOrderAndEndsAtEof() {
        val text = (1..2000).joinToString(" ")
        val received = StringBuilder()
        val queue = LinkedBlockingQueue<Runnable>()
        val pump = OutputPump(
            ByteArrayInputStream(text.toByteArray()),
            post = { queue.add(it) },
            onChunk = { received.append(String(it)) },
            maxPending = 2,
            chunkSize = 100,
        )
        pump.start("test-reader")

        // Act as the UI thread until the reader is done and every chunk is handled.
        val readerDone = AtomicBoolean(false)
        val ui = Thread {
            while (!(readerDone.get() && queue.isEmpty())) {
                queue.poll(20, TimeUnit.MILLISECONDS)?.run()
            }
        }
        ui.start()
        pump.awaitEnd(5000)
        readerDone.set(true)
        ui.join(5000)

        assertEquals(text, received.toString())
        assertTrue(queue.isEmpty())
    }
}
