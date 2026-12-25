package com.candybianca.app

/**
 * Alerte « machine injoignable » pendant un cycle : attend N minutes sans réponse
 * avant de prévenir, avec la durée réelle et le programme en cours.
 */
object CycleOffline {
    /** Durée sans réponse avant l'alerte pendant un cycle actif. */
    const val DELAY_MS = 3 * 60_000L

    fun shouldAlert(offlineSince: Long, now: Long, alreadyAlerted: Boolean): Boolean =
        offlineSince > 0L && !alreadyAlerted && now - offlineSince >= DELAY_MS

    fun title(): String = "Machine injoignable pendant le cycle"

    fun message(program: String?, elapsedMs: Long): String {
        val minutes = maxOf(1L, elapsedMs / 60_000L)
        val prog = program?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        return "La Candy Bianca ne répond plus depuis $minutes min pendant le cycle$prog. " +
            "Vérifiez le Wi-Fi et que la machine est toujours allumée."
    }
}
