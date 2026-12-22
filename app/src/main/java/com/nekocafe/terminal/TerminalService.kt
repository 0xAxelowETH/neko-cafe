package com.nekocafe.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Foreground service so the system doesn't kill terminal sessions while the app is in the
 * background. It also runs the [BridgeServer] for `neko open`, `neko copy`, ... and holds
 * the optional wake lock.
 */
class TerminalService : Service() {

    private var bridge: BridgeServer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        isRunning = true
        createChannel(this)
        startForeground(NOTIFICATION_ID, buildNotification(this))
        bridge = BridgeServer(this).also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_EXIT -> {
                SessionManager.killAll()
                SessionManager.listener?.onExitRequested()
                setWakeLock(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_TOGGLE_WAKE_LOCK -> setWakeLock(wakeLock == null)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        bridge?.stop()
        bridge = null
        setWakeLock(false)
        isRunning = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Keeps the CPU running with the screen off (for long jobs), or lets it sleep again. */
    @android.annotation.SuppressLint("Wakelock") // released in setWakeLock(false) and onDestroy
    fun setWakeLock(on: Boolean) {
        if (on && wakeLock == null) {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NekoCafe:sessions").apply {
                setReferenceCounted(false)
                @Suppress("WakelockTimeout") // held on purpose until the user releases it or exits
                acquire()
            }
        } else if (!on) {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
        refresh(this)
    }

    val isWakeLockHeld: Boolean get() = wakeLock != null

    companion object {
        private const val CHANNEL_ID = "terminal"
        private const val NOTIFICATION_ID = 1
        const val ACTION_EXIT = "com.nekocafe.terminal.ACTION_EXIT"
        const val ACTION_TOGGLE_WAKE_LOCK = "com.nekocafe.terminal.ACTION_TOGGLE_WAKE_LOCK"

        @Volatile
        var instance: TerminalService? = null
            private set

        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, TerminalService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TerminalService::class.java))
        }

        fun refresh(context: Context) {
            if (!isRunning) return
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(context))
        }

        private const val NOTIFY_CHANNEL_ID = "notify"
        private var notifyCounter = 100

        /** `neko notify`: a notification from a command (e.g. "build finished"). */
        fun postUserNotification(context: Context, title: String, text: String) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(NOTIFY_CHANNEL_ID, "Messages from commands (neko notify)", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val open = PendingIntent.getActivity(
                context, 3, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, NOTIFY_CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context).setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)
            }
            nm.notify(
                notifyCounter++,
                builder.setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }

        private fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val channel = NotificationChannel(CHANNEL_ID, "Terminal sessions", NotificationManager.IMPORTANCE_LOW)
            channel.setShowBadge(false)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        private fun buildNotification(context: Context): Notification {
            val openIntent = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val exitIntent = PendingIntent.getService(
                context, 1,
                Intent(context, TerminalService::class.java).setAction(ACTION_EXIT),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val wakeIntent = PendingIntent.getService(
                context, 2,
                Intent(context, TerminalService::class.java).setAction(ACTION_TOGGLE_WAKE_LOCK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val awake = instance?.isWakeLockHeld == true
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            val count = SessionManager.sessions.size
            return builder
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(
                    (if (count == 1) "1 session brewing" else "$count sessions brewing") +
                        if (awake) " · staying awake" else ""
                )
                .setContentIntent(openIntent)
                .setOngoing(true)
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_notification),
                        "Exit",
                        exitIntent,
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_notification),
                        if (awake) "Release wake lock" else "Stay awake",
                        wakeIntent,
                    ).build()
                )
                .build()
        }
    }
}
