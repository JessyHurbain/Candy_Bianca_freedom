package com.candybianca.app

/**
 * Détecte trois anomalies pendant la surveillance :
 * - temps restant figé (même valeur pendant 10 min alors que le cycle tourne) ;
 * - cycle plus long que prévu (dépassement de la durée annoncée au début + 15 min) ;
 * - cycle qui ne démarre pas dans les 2 min après un lancement.
 * Chaque anomalie n'est signalée qu'une fois par cycle.
 */
class AnomalyDetector(
    private val frozenMs: Long = FROZEN_MS,
    private val overrunMarginMs: Long = OVERRUN_MARGIN_MS,
    private val startGraceMs: Long = START_GRACE_MS,
) {
    private var lastRemaining: Int? = null
    private var lastRemainingSince = 0L
    private var cycleStartAt = 0L
    private var expectedTotalSeconds: Int? = null
    private var frozenAlerted = false
    private var overrunAlerted = false
    private var startAlertedFor = 0L

    /**
     * À appeler après chaque relevé réussi.
     * @param pendingStartAt heure (ms) du dernier lancement envoyé, 0 si aucun lancement en attente
     * @return une alerte à afficher, ou null
     */
    fun onStatus(st: MachineStatus, now: Long, pendingStartAt: Long = 0L): CycleAlert.Alert? {
        // 1. Cycle qui ne démarre pas après un lancement.
        if (pendingStartAt > 0L) {
            if (st.state in Protocol.ACTIVE_STATES) {
                // Le cycle a démarré (en cours, en pause ou différé) : plus rien à signaler pour ce lancement.
                startAlertedFor = pendingStartAt
            } else if (now - pendingStartAt >= startGraceMs && pendingStartAt != startAlertedFor) {
                startAlertedFor = pendingStartAt
                return startAlert(st)
            }
        }

        // 2. Suivi du cycle en cours (uniquement quand la machine tourne).
        if (st.state != "running") {
            resetCycle()
            return null
        }
        val rem = st.remainingSeconds
        if (cycleStartAt == 0L) {
            cycleStartAt = now
            expectedTotalSeconds = rem
            lastRemaining = rem
            lastRemainingSince = now
            frozenAlerted = false
            overrunAlerted = false
            return null
        }

        // Temps restant figé.
        if (rem == null || rem != lastRemaining) {
            lastRemaining = rem
            lastRemainingSince = now
            frozenAlerted = false
        } else if (!frozenAlerted && now - lastRemainingSince >= frozenMs) {
            frozenAlerted = true
            return frozenAlert(st, rem, now - lastRemainingSince)
        }

        // Cycle plus long que prévu.
        val total = expectedTotalSeconds
        if (!overrunAlerted && total != null && total > 0 && now - cycleStartAt > total * 1000L + overrunMarginMs) {
            overrunAlerted = true
            return overrunAlert(st, now - cycleStartAt, total)
        }
        return null
    }

    private fun resetCycle() {
        cycleStartAt = 0L
        expectedTotalSeconds = null
        lastRemaining = null
        lastRemainingSince = 0L
        frozenAlerted = false
        overrunAlerted = false
    }

    private fun frozenAlert(st: MachineStatus, remSec: Int, unchangedMs: Long): CycleAlert.Alert {
        val prog = st.programLabel?.takeIf { it.isNotBlank() } ?: "Lavage"
        val mins = (unchangedMs / 60_000L).coerceAtLeast(1L)
        return CycleAlert.Alert(
            kind = KIND_FROZEN,
            title = "Temps restant figé",
            message = "Le temps restant du cycle $prog n'a pas bougé depuis $mins min (reste ${formatHmMin(remSec)}). " +
                "La machine est peut-être bloquée : vérifiez-la ou consultez l'application.",
        )
    }

    private fun overrunAlert(st: MachineStatus, elapsedMs: Long, expectedSec: Int): CycleAlert.Alert {
        val prog = st.programLabel?.takeIf { it.isNotBlank() } ?: "Lavage"
        val elapsedSec = (elapsedMs / 1000L).toInt()
        return CycleAlert.Alert(
            kind = KIND_OVERRUN,
            title = "Cycle plus long que prévu",
            message = "Le cycle $prog dure depuis ${formatHmMin(elapsedSec)} alors que la durée prévue était de " +
                "${formatHmMin(expectedSec)}. Vérifiez l'état de la machine.",
        )
    }

    private fun startAlert(st: MachineStatus): CycleAlert.Alert {
        val mins = (startGraceMs / 60_000L).coerceAtLeast(1L)
        val detail = if (st.state == "error") {
            val code = st.errorCode?.let { " $it" } ?: ""
            val label = st.errorLabel?.let { " ($it)" } ?: ""
            "La machine affiche une erreur$code$label."
        } else {
            "La machine indique « ${st.stateLabel} »."
        }
        return CycleAlert.Alert(
            kind = KIND_START,
            title = "Le cycle n'a pas démarré",
            message = "$mins min après le lancement, le cycle n'a pas commencé. $detail " +
                "Vérifiez la porte, la télécommande ou relancez depuis l'application.",
        )
    }

    companion object {
        const val KIND_FROZEN = "anomaly_frozen"
        const val KIND_OVERRUN = "anomaly_overrun"
        const val KIND_START = "anomaly_start"

        const val FROZEN_MS = 10 * 60_000L
        const val OVERRUN_MARGIN_MS = 15 * 60_000L
        const val START_GRACE_MS = 2 * 60_000L

        /** Vrai pour les alertes d'anomalie (notification dédiée). */
        fun isAnomaly(kind: String): Boolean = kind.startsWith("anomaly")
    }
}
