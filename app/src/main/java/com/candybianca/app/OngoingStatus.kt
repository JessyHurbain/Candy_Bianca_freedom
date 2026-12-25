package com.candybianca.app

/**
 * Titre et texte de la notification permanente (« Surveillance du cycle »).
 * Partagé avec le widget de l'écran d'accueil pour afficher le même état.
 */
object OngoingStatus {

    fun text(st: MachineStatus, failures: Int = 0, retryLabel: String = "30 s"): Pair<String, String> {
        if (!st.online) return "Machine injoignable" to
            (if (failures > 0) "$failures relevé(s) sans réponse · nouvel essai dans $retryLabel" else "Nouvel essai dans $retryLabel")
        return when (st.state) {
            "running" -> "Lavage en cours" to listOfNotNull(
                st.programLabel,
                st.phaseLabel?.takeIf { it != "Aucune" },
                st.remainingSeconds?.let { "reste ${formatHmMin(it)}" },
            ).joinToString(" · ").ifEmpty { "Cycle en cours" }
            "paused" -> "Cycle en pause" to (st.programLabel ?: "Lavage en pause")
            "delayed", "delay_selection" -> "Départ différé" to listOfNotNull(
                st.programLabel,
                st.remainingSeconds?.let { "reste ${formatHmMin(it)}" },
            ).joinToString(" · ").ifEmpty { "En attente du départ" }
            "finished" -> "Cycle terminé" to "Vous pouvez retirer le linge"
            "error" -> (if (st.errorCode != null) "Erreur machine ${st.errorCode}" else "Erreur machine") to
                (st.errorLabel ?: st.programLabel ?: "Consultez la machine")
            "ready", "off" -> "Surveillance active" to "En attente d'un cycle · relevé toutes les $retryLabel"
            else -> "Surveillance active" to (st.stateLabel.ifEmpty { "En attente d'un cycle" })
        }
    }
}
