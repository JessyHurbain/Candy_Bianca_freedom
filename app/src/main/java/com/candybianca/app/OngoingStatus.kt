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
                st.remainingSeconds?.let { rem ->
                    endTimeLabel("fin vers", st, rem)?.let { "$it (reste ${formatHmMin(rem)})" }
                        ?: "reste ${formatHmMin(rem)}"
                },
            ).joinToString(" · ").ifEmpty { "Cycle en cours" }
            "paused" -> "Cycle en pause" to (st.programLabel ?: "Lavage en pause")
            "delayed", "delay_selection" -> "Départ différé" to listOfNotNull(
                st.programLabel,
                st.remainingSeconds?.let { rem ->
                    endTimeLabel("départ vers", st, rem)?.let { "$it (reste ${formatHmMin(rem)})" }
                        ?: "reste ${formatHmMin(rem)}"
                },
            ).joinToString(" · ").ifEmpty { "En attente du départ" }
            "finished" -> "Cycle terminé" to "Vous pouvez retirer le linge"
            "error" -> (if (st.errorCode != null) "Erreur machine ${st.errorCode}" else "Erreur machine") to
                (st.errorLabel ?: st.programLabel ?: "Consultez la machine")
            "ready", "off" -> "Surveillance active" to "En attente d'un cycle · relevé toutes les $retryLabel"
            else -> "Surveillance active" to (st.stateLabel.ifEmpty { "En attente d'un cycle" })
        }
    }

    /** « fin vers 20:15 » calculé depuis l'heure du relevé et le temps restant (null si heure inconnue). */
    private fun endTimeLabel(prefix: String, st: MachineStatus, remainingSeconds: Int): String? {
        if (remainingSeconds <= 0 || st.polledAt <= 0L) return null
        val end = java.time.Instant.ofEpochMilli(st.polledAt + remainingSeconds * 1000L)
            .atZone(java.time.ZoneId.systemDefault())
        val clock = end.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        return "$prefix $clock"
    }
}
