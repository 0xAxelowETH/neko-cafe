package com.nekocafe.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiveNameTest {
    @Test
    fun sharedNamesCannotLeaveDownloadsOrHideTheirType() {
        assertEquals("passwd", ReceiveActivity.safeName("../../etc/passwd"))
        assertEquals("bashrc", ReceiveActivity.safeName(".bashrc"))
        assertEquals("photognp.sh", ReceiveActivity.safeName("photo\u202Egnp.sh"))
        assertEquals("a_b", ReceiveActivity.safeName("a\u0000b"))
        assertEquals("shared-file", ReceiveActivity.safeName("..."))
    }
}
