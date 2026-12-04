package com.zikr.ring.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.zikr.ring.App
import com.zikr.ring.R
import com.zikr.ring.logic.Checklist
import com.zikr.ring.logic.DHAKA
import com.zikr.ring.ui.MainActivity
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Evening reminder: at the chosen time, if today's checklist is not complete, show a notification.
 * Uses an inexact alarm (no exact-alarm permission), so it may come a few minutes late.
 */
object Reminder {
    private const val CHANNEL = "reminder"
    private const val NOTIF_ID = 2

    fun schedule(ctx: Context) {
        val app = ctx.applicationContext as App
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx)
        am.cancel(pi)
        if (!app.prefs.reminderOn) return
        val m = app.prefs.reminderMinutes
        val now = ZonedDateTime.now(DHAKA)
        var at = now.toLocalDate().atTime(m / 60, m % 60).atZone(DHAKA)
        if (!at.isAfter(now)) at = at.plusDays(1)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pi)
    }

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    suspend fun checkAndNotify(ctx: Context) {
        val app = ctx.applicationContext as App
        val w = app.db.worship()
        val date = LocalDate.now(DHAKA)
        val day = date.toString()
        val duas = w.duas().filter { Checklist.isDue(it, date) }
        val p = Checklist.progress(
            w.prayer(day), w.todos().map { it.id }, w.todoChecks(day).map { it.itemId }.toSet(),
            duas.map { it.id }, w.duaChecks(day).map { it.duaId }.toSet(),
        )
        if (p.complete) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Checklist reminder", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "Today"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_ring)
            .setContentTitle("Today's checklist")
            .setContentText("${p.done} of ${p.total} done. Tap to finish today's list.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) } // no notification permission: nothing to do
    }
}

/** One local notification after a catch-up while the app is in the background. */
object Notices {
    private const val CHANNEL = "catchup"
    private const val NOTIF_ID = 3

    fun catchUp(ctx: Context, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Offline counts", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_ring)
            .setContentTitle("Ring counts caught up")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(true)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext as App
        val done = goAsync()
        app.scope.launch {
            try { Reminder.checkAndNotify(ctx) } finally { Reminder.schedule(ctx); done.finish() }
        }
    }
}

/** Re-arms the reminder after a phone restart (does not start the ring service). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminder.schedule(ctx)
    }
}
