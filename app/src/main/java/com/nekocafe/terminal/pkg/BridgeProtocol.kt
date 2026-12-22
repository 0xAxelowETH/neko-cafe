package com.nekocafe.terminal.pkg

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * The wire format between shell commands (NekoCli under app_process) and the running app
 * ([com.nekocafe.terminal.BridgeServer]), over a local socket.
 *
 * Request:  int count, then count strings (the command first, then its arguments).
 * Response: int code (0 = done), then one string (a message, or the requested text).
 * A string is an int byte length followed by that many UTF-8 bytes.
 */
object BridgeProtocol {
    /** Name of the socket in the abstract namespace. The server only answers its own app's uid. */
    const val SOCKET_NAME = "com.nekocafe.terminal.bridge"

    const val OK = 0
    const val FAILED = 1

    /** The request was passed on to the screen: the user decides there (e.g. a permission). */
    const val ASKED = 2

    private const val MAX_ARGS = 64
    private const val MAX_STRING = 4 * 1024 * 1024

    fun writeRequest(out: DataOutputStream, args: List<String>) {
        require(args.isNotEmpty() && args.size <= MAX_ARGS) { "bad request size" }
        out.writeInt(args.size)
        for (a in args) writeString(out, a)
        out.flush()
    }

    fun readRequest(input: DataInputStream): List<String> {
        val n = input.readInt()
        if (n < 1 || n > MAX_ARGS) throw IOException("bad request size: $n")
        return List(n) { readString(input) }
    }

    fun writeResponse(out: DataOutputStream, code: Int, message: String) {
        out.writeInt(code)
        writeString(out, message)
        out.flush()
    }

    fun readResponse(input: DataInputStream): Pair<Int, String> = input.readInt() to readString(input)

    private fun writeString(out: DataOutputStream, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_STRING) throw IOException("text too long (${bytes.size} bytes)")
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readString(input: DataInputStream): String {
        val len = input.readInt()
        if (len < 0 || len > MAX_STRING) throw IOException("bad text length: $len")
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
