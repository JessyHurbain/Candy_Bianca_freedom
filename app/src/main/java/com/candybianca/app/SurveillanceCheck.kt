package com.candybianca.app

/** Règles du contrôle de surveillance (sans dépendance Android, testables). */
object SurveillanceCheck {
    /** Délai sans battement de cœur du service au-delà duquel la surveillance est considérée arrêtée. */
    const val STALE_MS = 12 * 60_000L

    /** Intervalle minimal entre deux propositions d'autoriser la batterie en arrière-plan. */
    const val BATTERY_HINT_INTERVAL_MS = 3 * 24 * 60 * 60_000L

    const val TITLE = "Surveillance arrêtée"
    const val MESSAGE = "La surveillance ne tourne plus : les alertes de fin de cycle ne partiront pas. Touchez pour relancer la surveillance."

    /** La surveillance devrait tourner (activée + adresse réglée) mais le service ne donne plus signe de vie. */
    fun isStale(monitorEnabled: Boolean, ip: String, heartbeatAt: Long, now: Long): Boolean =
        monitorEnabled && ip.isNotBlank() && (heartbeatAt <= 0L || now - heartbeatAt > STALE_MS)

    fun shouldShowBatteryHint(lastShownAt: Long, now: Long): Boolean =
        lastShownAt <= 0L || now - lastShownAt >= BATTERY_HINT_INTERVAL_MS
}
