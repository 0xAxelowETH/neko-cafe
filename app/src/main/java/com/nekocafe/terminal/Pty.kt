package com.nekocafe.terminal

/** JNI bridge to pty.c */
object Pty {
    init {
        System.loadLibrary("cliterm")
    }

    /** Runs [cmd] inside a new PTY. Returns the master side file descriptor. */
    @JvmStatic
    external fun createSubprocess(
        cmd: String,
        cwd: String,
        args: Array<String>,
        env: Array<String>,
        pidOut: IntArray,
        rows: Int,
        cols: Int,
    ): Int

    @JvmStatic
    external fun setWindowSize(fd: Int, rows: Int, cols: Int)

    /** Waits for the process to end. >= 0: exit code, < 0: killed by that signal. */
    @JvmStatic
    external fun waitFor(pid: Int): Int
}
