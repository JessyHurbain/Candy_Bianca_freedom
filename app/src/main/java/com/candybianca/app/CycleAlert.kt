package com.candybianca.app

/** Décide quand afficher la notification de fin de cycle (terminé ou erreur). */
object CycleAlert {

    data class Alert(
        val kind: String,   // "finished", "error" ou "offline"
        val title: String,
        val message: String,
    )

    private val ACTIVE_STATES = setOf("running", "paused", "delayed", "delay_selection")

    /**
     * Renvoie une alerte si la machine passe d'un état actif à « terminé » ou « erreur ».
     * @param previousState état lu au relevé précédent (null si inconnu)
     */
    fun detect(
        previousState: String?,
        newState: String,
        program: String? = null,
        errorCode: String? = null,
        errorLabel: String? = null,
    ): Alert? {
        if (previousState == null || previousState !in ACTIVE_STATES) return null
        val programName = program?.takeIf { it.isNotBlank() } ?: "Lavage"
        return when (newState) {
            "finished" -> Alert(
                kind = "finished",
                title = "Cycle terminé",
                message = "$programName terminé. Vous pouvez retirer le linge.",
            )
            "error" -> Alert(
                kind = "error",
                title = if (errorCode != null) "Erreur machine $errorCode" else "Erreur machine",
                message = "$programName : ${errorLabel ?: "consultez la machine"}",
            )
            else -> null
        }
    }
}

/**
 * Cadence de la surveillance : 30 s pendant un cycle, 5 min quand la machine est prête, arrêtée
 * ou hors ligne depuis assez longtemps.
 */
object MonitorSchedule {
    const val ACTIVE_INTERVAL_MS = 30_000L
    const val IDLE_INTERVAL_MS = 300_000L
    const val MIN_INTERVAL_MS = ACTIVE_INTERVAL_MS
    private val ACTIVE_STATES = setOf("running", "paused", "delayed", "delay_selection")

    /**
     * Délai entre deux relevés.
     * @param online vrai si le dernier relevé a répondu
     * @param consecutiveFailures nombre de relevés en échec consécutifs
     * @param cycleAlerted vrai si l'alerte hors ligne pendant un cycle a déjà été affichée
     */
    fun intervalMs(
        online: Boolean,
        state: String?,
        consecutiveFailures: Int = 0,
        cycleAlerted: Boolean = false,
    ): Long = when {
        // Hors ligne pendant un cycle : cadence rapide tant que l'alerte « cycle » n'est pas partie.
        !online -> if (state != null && state in ACTIVE_STATES && !cycleAlerted) {
            ACTIVE_INTERVAL_MS
        } else if (consecutiveFailures < OfflineAlert.THRESHOLD) {
            ACTIVE_INTERVAL_MS
        } else {
            IDLE_INTERVAL_MS
        }
        state != null && state in ACTIVE_STATES -> ACTIVE_INTERVAL_MS
        else -> IDLE_INTERVAL_MS
    }

    /** Temps d'attente avant la prochaine interrogation (0 si le délai est déjà écoulé). */
    fun waitMs(lastPollAt: Long, now: Long, minIntervalMs: Long = MIN_INTERVAL_MS): Long {
        if (lastPollAt <= 0L) return 0L
        return (minIntervalMs - (now - lastPollAt)).coerceIn(0L, minIntervalMs)
    }

    /** Texte court d'un délai : « 30 s » ou « 5 min ». */
    fun label(intervalMs: Long): String =
        if (intervalMs >= 60_000L) "${intervalMs / 60_000L} min" else "${intervalMs / 1000L} s"
}
