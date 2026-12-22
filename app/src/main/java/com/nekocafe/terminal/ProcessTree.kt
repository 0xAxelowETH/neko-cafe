package com.nekocafe.terminal

import java.io.File
import java.io.IOException

/**
 * Finds every process that belongs to a terminal session.
 *
 * The shell is started with setsid(), so its pid is also the session id. Background
 * jobs get their own process group (job control) but keep that session id, so
 * looking at the session id in /proc/<pid>/stat finds them all.
 */
object ProcessTree {

    /** Pids in session [sid] (the session leader itself included, if still alive). */
    fun sessionMembers(sid: Int, procDir: File = File("/proc")): List<Int> {
        val dirs = procDir.listFiles() ?: return emptyList()
        val result = ArrayList<Int>()
        for (dir in dirs) {
            val pid = dir.name.toIntOrNull() ?: continue
            val stat = try {
                File(dir, "stat").readText()
            } catch (_: IOException) {
                continue // the process ended meanwhile, or belongs to someone else
            }
            if (sessionIdFromStat(stat) == sid) result.add(pid)
        }
        return result
    }

    /**
     * Reads the session id from a /proc/<pid>/stat line:
     *   "pid (comm) state ppid pgrp session ..."
     * The command name may contain spaces and ')', so parsing starts after the last ')'.
     */
    fun sessionIdFromStat(stat: String): Int? {
        val end = stat.lastIndexOf(')')
        if (end < 0) return null
        val fields = stat.substring(end + 1).trim().split(' ')
        return fields.getOrNull(3)?.toIntOrNull()
    }
}
