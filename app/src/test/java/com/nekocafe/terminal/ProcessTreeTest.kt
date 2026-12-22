package com.nekocafe.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProcessTreeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun readsSessionIdFromStat() {
        assertEquals(4321, ProcessTree.sessionIdFromStat("4400 (sleep) S 4321 4400 4321 34816 4400 0 0"))
    }

    @Test
    fun handlesCommandNamesWithSpacesAndParentheses() {
        assertEquals(77, ProcessTree.sessionIdFromStat("90 (my (odd) prog) R 77 90 77 0 -1"))
    }

    @Test
    fun rejectsGarbage() {
        assertNull(ProcessTree.sessionIdFromStat("not a stat line"))
        assertNull(ProcessTree.sessionIdFromStat("1 (x) S"))
    }

    @Test
    fun findsShellAndBackgroundJobsOfOneSessionOnly() {
        val proc = tmp.newFolder("proc")
        fun fake(pid: Int, sid: Int, pgrp: Int = pid) {
            File(proc, "$pid").mkdirs()
            File(proc, "$pid/stat").writeText("$pid (sh) S 1 $pgrp $sid 34816 $pid 0 0\n")
        }
        fake(100, sid = 100)            // the shell (session leader)
        fake(101, sid = 100, pgrp = 101) // a background job in its own process group
        fake(102, sid = 100, pgrp = 101)
        fake(200, sid = 200)            // another terminal session
        File(proc, "self").mkdirs()     // non-numeric entries are ignored
        File(proc, "300").mkdirs()      // a process that ended (no stat file)

        assertEquals(listOf(100, 101, 102), ProcessTree.sessionMembers(100, proc).sorted())
    }
}
