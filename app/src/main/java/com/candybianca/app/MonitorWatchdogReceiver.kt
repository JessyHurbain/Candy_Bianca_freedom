package com.candybianca.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Récepteur du chien de garde : redémarrage de la surveillance après un reboot ou une mise à jour,
 * et contrôle périodique de l'alarme.
 */
class MonitorWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = Prefs(context)
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (prefs.monitorEnabled && prefs.ip.isNotEmpty()) {
                    MonitorWatchdog.schedule(context)
                    // Le service reprend tout seul ; l'alarme de contrôle (1 min après) alertera s'il n'a pas pu démarrer.
                    runCatching { CycleMonitorService.start(context) }
                } else {
                    MonitorWatchdog.cancelSchedule(context)
                }
            }
            MonitorWatchdog.ACTION_CHECK -> {
                if (prefs.monitorEnabled && prefs.ip.isNotEmpty()) {
                    MonitorWatchdog.checkAndNotify(context)
                } else {
                    MonitorWatchdog.cancelStopped(context)
                }
            }
        }
    }
}
