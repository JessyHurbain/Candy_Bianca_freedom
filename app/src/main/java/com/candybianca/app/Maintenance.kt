package com.candybianca.app

/**
 * Entretien de la machine : tous les 30 cycles terminés, rappel de nettoyer le filtre de la pompe
 * et de lancer un auto-nettoyage du tambour. L'auto-nettoyage n'est pas lançable à distance par
 * l'interface Simply-Fi : le guide explique comment le lancer sur la machine.
 */
object Maintenance {
    const val CYCLES_BETWEEN_CLEAN = 30
    const val KIND_REMINDER = "maintenance"

    /** Nouveau compteur après un cycle terminé. */
    fun nextCount(cycles: Int): Int = cycles + 1

    /** Faut-il afficher le rappel d'entretien ? */
    fun shouldRemind(cycles: Int, alreadyReminded: Boolean): Boolean =
        cycles >= CYCLES_BETWEEN_CLEAN && !alreadyReminded

    /** Cycles restants avant le prochain rappel (0 si l'entretien est dû). */
    fun remaining(cycles: Int): Int = maxOf(0, CYCLES_BETWEEN_CLEAN - cycles)

    /** Remet le compteur à zéro (entretien fait). */
    fun markDone(prefs: Prefs) {
        prefs.cyclesSinceMaintenance = 0
        prefs.maintenanceReminded = false
    }

    fun alert(cycles: Int): CycleAlert.Alert = CycleAlert.Alert(
        kind = KIND_REMINDER,
        title = "Entretien de la machine",
        message = "Vous avez fait $cycles cycles depuis le dernier entretien. Nettoyez le filtre de la pompe et lancez un " +
            "auto-nettoyage du tambour (programme sur le sélecteur de la machine). Touchez « C'est fait » une fois terminé.",
    )

    fun summary(cycles: Int): String {
        val left = remaining(cycles)
        return if (left == 0) {
            "Cycles depuis le dernier entretien : $cycles. L'entretien est dû : nettoyez le filtre et lancez un auto-nettoyage."
        } else {
            "Cycles depuis le dernier entretien : $cycles sur $CYCLES_BETWEEN_CLEAN. Prochain rappel dans $left cycle(s)."
        }
    }

    val GUIDE: String =
        "• Nettoyage du filtre (tous les $CYCLES_BETWEEN_CLEAN cycles) : ouvrez la trappe en bas de la machine, " +
            "vidangez l'eau restante, dévissez le filtre, retirez pièces de monnaie et peluches, rincez-le, puis revissez-le bien.\n" +
            "• Auto-nettoyage du tambour : choisissez le programme Auto-nettoyage sur le sélecteur de la machine et lancez-le à vide. " +
            "Il n'est pas lançable à distance par l'interface Simply-Fi.\n" +
            "• Après l'entretien, touchez « Entretien fait » pour remettre le compteur à zéro."
}
