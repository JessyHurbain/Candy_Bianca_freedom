package com.candybianca.app

/** Rappel « linge oublié » : 20 min après la fin, si la machine est toujours sur « Terminé ». */
object ForgottenLaundry {
    const val DELAY_MS = 20 * 60_000L
    const val KIND = "forgotten"

    /**
     * @param finishedSince heure (ms) d'entrée dans l'état « Terminé », 0 si la machine n'est pas terminée
     * @param alreadyReminded vrai si le rappel a déjà été affiché pour cette fin de cycle
     */
    fun shouldRemind(state: String, finishedSince: Long, now: Long, alreadyReminded: Boolean): Boolean =
        state == "finished" && finishedSince > 0L && !alreadyReminded && now - finishedSince >= DELAY_MS

    fun alert(program: String?): CycleAlert.Alert {
        val prog = program?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        return CycleAlert.Alert(
            kind = KIND,
            title = "Linge oublié",
            message = "Le cycle$prog est terminé depuis 20 min et la machine est toujours sur « Terminé ». " +
                "Pensez à sortir le linge et à vérifier le filtre de la pompe.",
        )
    }
}
