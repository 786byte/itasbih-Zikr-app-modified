package com.zikr.ring.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.zikr.ring.App
import com.zikr.ring.R
import com.zikr.ring.logic.ZikrLogic
import com.zikr.ring.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps the ring connection alive (behaviour C). */
class RingService : Service() {
    private val app get() = application as App
    private var notifJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ring connection", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !app.conn.hasPermissions()) {
            stopSelf(); return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        val started = runCatching { ServiceCompat.startForeground(this, NOTIF_ID, notification("Starting…"), type) }
        if (started.isFailure) { app.log.add("Foreground start failed: ${started.exceptionOrNull()}"); stopSelf(); return START_NOT_STICKY }

        app.engine.start()
        app.conn.start(app.prefs.deviceAddress)
        if (notifJob == null) notifJob = app.scope.launch {
            combine(app.engine.home, app.conn.state) { h, s ->
                val i = ZikrLogic.activeIndex(h.plan, h.day)
                val text = when {
                    h.plan.isEmpty() -> "No zikr in plan"
                    i == -1 -> "All done for today"
                    else -> h.plan[i].let { "${it.name}: ${h.day.countOf(it.id)} / ${it.target}" }
                }
                "$text · ${s.label}"
            }.collect { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(it)) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        notifJob?.cancel(); notifJob = null
        app.conn.stop()
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_ring)
            .setContentTitle("Zikr Ring")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "ring"
        private const val NOTIF_ID = 1
        const val ACTION_STOP = "stop"

        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, RingService::class.java)) }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, RingService::class.java))
        }
    }
}
