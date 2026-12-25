package com.candybianca.app

/** Alerte quand la machine reste injoignable pendant plusieurs relevés en arrière-plan. */
object OfflineAlert {
    /** Nombre de relevés en échec consécutifs avant l'alerte (3 × 30 s ≈ 90 s). */
    const val THRESHOLD = 3

    fun shouldAlert(consecutiveFailures: Int, alreadyAlerted: Boolean): Boolean =
        consecutiveFailures >= THRESHOLD && !alreadyAlerted

    fun title(): String = "Machine injoignable"

    fun message(consecutiveFailures: Int): String {
        val polls = maxOf(consecutiveFailures, THRESHOLD)
        val minutes = (polls * 30) / 60
        val duration = if (minutes <= 1) "environ 1 min" else "environ $minutes min"
        return "La Candy Bianca ne répond plus depuis $polls relevés ($duration). Vérifiez le Wi-Fi et la machine."
    }
}
