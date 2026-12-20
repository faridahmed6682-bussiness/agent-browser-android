package com.farid.agentbrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Foreground service keeping (a) a long user-started browsing task and
 * (b) the Gemini Live microphone alive while Agent Browser is in the
 * background. Without the microphone FGS type Android silences mic capture
 * as soon as the activity leaves the foreground — that is why background
 * voice commands did not work. Started only from a visible activity with
 * RECORD_AUDIO granted (Android 14 mic-FGS rule); visible notification with
 * STOP the whole time.
 */
class AgentService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AgentBus.onServiceSync = { syncForeground() }
    }

    /** Recompute FGS type from live/task flags: downgrade mic type when
     *  Live stops during a task, stop entirely when both are off. */
    @SuppressLint("NewApi") // type constants inlined; subset mask intentional on API 29-33
    private fun syncForeground() {
        if (!AgentBus.liveActive && !AgentBus.taskActive) { stopSelf(); return }
        val type = if (AgentBus.liveActive)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, buildNotification(), type)
            else startForeground(NOTIF_ID, buildNotification())
        } catch (e: Exception) {
            AgentBus.liveActive = false; AgentBus.taskActive = false
            AgentBus.onServiceError?.invoke("Foreground service ব্যর্থ: ${e.message}")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        when (intent.action) {
            ACTION_STOP -> {
                // Notification STOP stops everything: task + Live mic.
                AgentBus.requestStop()
                AgentBus.onStopLive?.invoke()
                AgentBus.liveActive = false
                AgentBus.taskActive = false
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (intent.action == ACTION_LIVE) AgentBus.liveActive = true
                if (intent.action == ACTION_TASK) AgentBus.taskActive = true
                syncForeground()
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                if (wakeLock?.isHeld != true) {
                    wakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "AgentBrowser:task").apply {
                        setReferenceCounted(false)
                        acquire(2 * 60 * 60 * 1000L)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        AgentBus.onServiceSync = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(
                CHANNEL, "Agent Browser কাজ", NotificationManager.IMPORTANCE_LOW))
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, AgentService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val what = when {
            AgentBus.liveActive && AgentBus.taskActive -> "Live voice শুনছে + কাজ চলছে"
            AgentBus.liveActive -> "Live voice শুনছে — background-এও বলতে পারবেন"
            else -> "কাজ চলছে"
        }
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Agent Browser")
            .setContentText("$what — STOP করতে বাটন চাপুন")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(
                null, "STOP", stopIntent).build())
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.farid.agentbrowser.STOP"
        const val ACTION_TASK = "com.farid.agentbrowser.TASK"
        const val ACTION_LIVE = "com.farid.agentbrowser.LIVE"
        private const val CHANNEL = "agent_task"
        private const val NOTIF_ID = 42
    }
}

/** In-process stop/state signal shared by UI, notification and voice. */
object AgentBus {
    @Volatile var stopRequested = false
    @Volatile var liveActive = false
    @Volatile var taskActive = false
    @Volatile var onStop: (() -> Unit)? = null
    @Volatile var onStopLive: (() -> Unit)? = null
    @Volatile var onServiceSync: (() -> Unit)? = null
    @Volatile var onServiceError: ((String) -> Unit)? = null
    @Volatile var liveClient: GeminiLiveClient? = null
    fun requestStop() {
        stopRequested = true
        onStop?.invoke()
    }
    fun reset() { stopRequested = false }
}
