package com.candybianca.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Chien de garde de la surveillance : une alarme périodique vérifie que le service de
 * surveillance tourne encore. S'il a été tué par Android, une notification « Surveillance arrêtée »
 * propose de le relancer. L'alarme est aussi reprogrammée après un redémarrage du téléphone.
 */
object MonitorWatchdog {
    const val ACTION_CHECK = "com.candybianca.app.action.CHECK_SURVEILLANCE"
    private const val CHANNEL = "surveillance_stopped"
    private const val NOTIF_STOPPED = 1008
    private const val REQ_CHECK = 31
    private const val REQ_RESTART = 32
    private const val REQ_OPEN = 33
    private const val CHECK_INTERVAL_MS = 15 * 60_000L

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            am.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 60_000L,
                CHECK_INTERVAL_MS,
                checkPendingIntent(context),
            )
        } catch (_: Exception) {
        }
    }

    fun cancelSchedule(context: Context) {
        try {
            context.getSystemService(AlarmManager::class.java)?.cancel(checkPendingIntent(context))
        } catch (_: Exception) {
        }
    }

    /** Contrôle immédiat : alerte si la surveillance devrait tourner mais ne donne plus signe de vie. */
    fun checkAndNotify(context: Context) {
        val prefs = Prefs(context)
        val now = System.currentTimeMillis()
        if (SurveillanceCheck.isStale(prefs.monitorEnabled, prefs.ip, prefs.monitorHeartbeatAt, now)) {
            notifyStopped(context)
        } else {
            cancelStopped(context)
        }
    }

    fun cancelStopped(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIF_STOPPED)
        } catch (_: SecurityException) {
        }
    }

    private fun notifyStopped(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL,
            "Surveillance arrêtée",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Prévient quand la surveillance de la machine ne tourne plus."
            enableVibration(true)
        }
        nm?.createNotificationChannel(channel)

        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("start_monitor", true)
        val openPi = PendingIntent.getActivity(
            context, REQ_OPEN, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val restart = Intent(context, CycleMonitorService::class.java)
            .setAction(CycleMonitorService.ACTION_RESTART)
        val restartPi = PendingIntent.getForegroundService(
            context, REQ_RESTART, restart,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cycle)
            .setContentTitle(SurveillanceCheck.TITLE)
            .setContentText("Touchez pour relancer la surveillance.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(SurveillanceCheck.MESSAGE))
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_stat_cycle, "Relancer la surveillance", restartPi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_STOPPED, notif)
        } catch (_: SecurityException) {
        }
    }

    private fun checkPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MonitorWatchdogReceiver::class.java).setAction(ACTION_CHECK)
        return PendingIntent.getBroadcast(
            context, REQ_CHECK, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
