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

/** Cadence de la surveillance : au plus une interrogation de la machine toutes les 30 s. */
object MonitorSchedule {
    const val MIN_INTERVAL_MS = 30_000L

    /** Temps d'attente avant la prochaine interrogation (0 si l'intervalle est déjà écoulé). */
    fun waitMs(lastPollAt: Long, now: Long, minIntervalMs: Long = MIN_INTERVAL_MS): Long {
        if (lastPollAt <= 0L) return 0L
        return (minIntervalMs - (now - lastPollAt)).coerceIn(0L, minIntervalMs)
    }
}
