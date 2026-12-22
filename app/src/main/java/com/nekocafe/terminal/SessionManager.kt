package com.nekocafe.terminal

import android.content.Context

/**
 * Holds every session while the app process is alive (kept alive by [TerminalService]),
 * so sessions keep running even when the app screen is closed.
 */
object SessionManager {

    interface Listener {
        fun onSessionTextChanged(session: TerminalSession)
        fun onSessionTitleChanged(session: TerminalSession)
        fun onSessionFinished(session: TerminalSession)
        fun onSessionsChanged()
        fun onExitRequested()
    }

    var listener: Listener? = null
    val sessions = ArrayList<TerminalSession>()
    private var counter = 0
    private var appContext: Context? = null

    private val client = object : TerminalSession.Client {
        override fun onTextChanged(session: TerminalSession) {
            listener?.onSessionTextChanged(session)
        }

        override fun onTitleChanged(session: TerminalSession) {
            listener?.onSessionTitleChanged(session)
        }

        override fun onSessionFinished(session: TerminalSession) {
            listener?.onSessionFinished(session)
        }
    }

    fun createSession(context: Context): TerminalSession {
        appContext = context.applicationContext
        val session = TerminalSession(++counter, ShellEnvironment.prepare(context), client)
        sessions.add(session)
        listener?.onSessionsChanged()
        appContext?.let { TerminalService.refresh(it) }
        return session
    }

    fun removeSession(session: TerminalSession) {
        session.finish()
        sessions.remove(session)
        listener?.onSessionsChanged()
        appContext?.let { TerminalService.refresh(it) }
    }

    fun killAll() {
        sessions.forEach { it.finish() }
        sessions.clear()
    }
}
