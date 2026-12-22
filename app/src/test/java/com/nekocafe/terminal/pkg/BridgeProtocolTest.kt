package com.nekocafe.terminal.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

class BridgeProtocolTest {

    @Test
    fun requestsAndResponsesRoundTrip() {
        val bytes = ByteArrayOutputStream()
        val args = listOf("copy", "héllo 🐱\nsecond line", "")
        BridgeProtocol.writeRequest(DataOutputStream(bytes), args)
        assertEquals(args, BridgeProtocol.readRequest(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))

        val reply = ByteArrayOutputStream()
        BridgeProtocol.writeResponse(DataOutputStream(reply), BridgeProtocol.ASKED, "Allow it on the screen")
        assertEquals(
            BridgeProtocol.ASKED to "Allow it on the screen",
            BridgeProtocol.readResponse(DataInputStream(ByteArrayInputStream(reply.toByteArray()))),
        )
    }

    @Test
    fun refusesBrokenInput() {
        for (bad in listOf(intArrayOf(0), intArrayOf(1000), intArrayOf(1, -5), intArrayOf(1, 999_999_999))) {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).apply { bad.forEach { writeInt(it) } }
            try {
                BridgeProtocol.readRequest(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
                fail("accepted ${bad.toList()}")
            } catch (_: IOException) {
            }
        }
    }
}
