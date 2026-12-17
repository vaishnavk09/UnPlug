package com.unplug.app

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** Session notification, the "session finished" alert, and the alarm that fires at the end. */
object Notifier {
    private const val CH_SESSION = "session"
    private const val CH_DONE = "done"
    private const val ID_SESSION = 1
    private const val ID_DONE = 2

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_SESSION, "Focus session", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Countdown while a focus session is running" },
                NotificationChannel(CH_DONE, "Session finished", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Tells you when a focus session ends" },
            )
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun endAlarm(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, SessionEndReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("MissingPermission")
    fun showOngoing(context: Context, endAt: Long, strict: Boolean) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(context, CH_SESSION)
            .setSmallIcon(R.drawable.ic_stat_focus)
            .setContentTitle("Focus session running")
            .setContentText(if (strict) "Strict mode is on. Blocked apps stay locked." else "Your blocked apps are locked.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(endAt)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter((endAt - System.currentTimeMillis()).coerceAtLeast(1000L))
            .setContentIntent(openApp(context))
            .build()
        nm.notify(ID_SESSION, n)
    }

    fun cancelOngoing(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_SESSION)
    }

    @SuppressLint("MissingPermission")
    fun showDone(context: Context) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(context, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_focus)
            .setContentTitle("Focus session complete")
            .setContentText("Nice work. Your apps are unlocked.")
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        nm.notify(ID_DONE, n)
    }

    fun scheduleEnd(context: Context, endAt: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        // Inexact but allowed while idle; needs no special alarm permission.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, endAlarm(context))
    }

    fun cancelEnd(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(endAlarm(context))
    }
}

/** Fires when a session's timer runs out. */
class SessionEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Store.init(context)
        if (Store.finalizeIfEnded()) {
            Notifier.cancelOngoing(context)
            Notifier.showDone(context)
        }
    }
}
