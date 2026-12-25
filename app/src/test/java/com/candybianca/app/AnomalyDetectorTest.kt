package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnomalyDetectorTest {

    private fun running(rem: Int?) = MachineStatus(
        online = true,
        state = "running",
        stateLabel = "En cours",
        programLabel = "Coton (1)",
        remainingSeconds = rem,
    )

    private fun state(s: String, label: String) = MachineStatus(
        online = true,
        state = s,
        stateLabel = label,
        programLabel = "Coton (1)",
    )

    @Test
    fun frozenRemainingAlertsOnceAfter10Min() {
        val d = AnomalyDetector()
        val t0 = 1_000_000L
        assertNull(d.onStatus(running(1800), t0))
        assertNull(d.onStatus(running(1800), t0 + 5 * 60_000L))
        val a = d.onStatus(running(1800), t0 + 10 * 60_000L)
        assertNotNull(a)
        assertEquals(AnomalyDetector.KIND_FROZEN, a!!.kind)
        assertEquals("Temps restant figé", a.title)
        assertTrue(a.message.contains("Coton (1)"))
        assertTrue(a.message.contains("10 min"))
        assertTrue(a.message.contains("0:30"))
        assertTrue(AnomalyDetector.isAnomaly(a.kind))
        // Pas de seconde alerte pour le même blocage.
        assertNull(d.onStatus(running(1800), t0 + 15 * 60_000L))
    }

    @Test
    fun remainingMovingResetsFrozenTimer() {
        val d = AnomalyDetector()
        val t0 = 1_000_000L
        d.onStatus(running(1800), t0)
        assertNull(d.onStatus(running(1740), t0 + 6 * 60_000L))
        assertNull(d.onStatus(running(1680), t0 + 12 * 60_000L))
        // Le temps se fige à partir de t0 + 12 min.
        assertNull(d.onStatus(running(1680), t0 + 15 * 60_000L))
        assertNotNull(d.onStatus(running(1680), t0 + 22 * 60_000L))
    }

    @Test
    fun frozenAlertCanHappenAgainAfterTimeMoves() {
        val d = AnomalyDetector()
        val t0 = 1_000_000L
        d.onStatus(running(1800), t0)
        assertNotNull(d.onStatus(running(1800), t0 + 10 * 60_000L))
        assertNull(d.onStatus(running(1500), t0 + 11 * 60_000L))
        assertNull(d.onStatus(running(1500), t0 + 15 * 60_000L))
        assertNotNull(d.onStatus(running(1500), t0 + 21 * 60_000L))
    }

    @Test
    fun overrunAlertsWhenCycleExceedsExpectedPlusMargin() {
        val d = AnomalyDetector()
        val t0 = 1_000_000L
        val total = 60 * 60 // 1 h prévue
        d.onStatus(running(total), t0)
        // À 1 h 10, encore dans la marge de 15 min.
        assertNull(d.onStatus(running(60), t0 + 70 * 60_000L))
        // À 1 h 16, dépassement.
        val a = d.onStatus(running(60), t0 + 76 * 60_000L)
        assertNotNull(a)
        assertEquals(AnomalyDetector.KIND_OVERRUN, a!!.kind)
        assertEquals("Cycle plus long que prévu", a.title)
        assertTrue(a.message.contains("1:16"))
        assertTrue(a.message.contains("1:00"))
        // Une seule alerte.
        assertNull(d.onStatus(running(30), t0 + 80 * 60_000L))
    }

    @Test
    fun leavingRunningResetsCycleTracking() {
        val d = AnomalyDetector()
        val t0 = 1_000_000L
        d.onStatus(running(1800), t0)
        assertNotNull(d.onStatus(running(1800), t0 + 10 * 60_000L)) // alerte figée
        assertNull(d.onStatus(state("paused", "Pause"), t0 + 11 * 60_000L))
        assertNull(d.onStatus(running(1800), t0 + 12 * 60_000L)) // nouveau départ de suivi
        assertNull(d.onStatus(running(1800), t0 + 15 * 60_000L))
        assertNotNull(d.onStatus(running(1800), t0 + 22 * 60_000L))
    }

    @Test
    fun cycleNotStartedAfterLaunch() {
        val d = AnomalyDetector()
        val launch = 5_000_000L
        // 1 min après : délai de grâce encore en cours.
        assertNull(d.onStatus(state("ready", "Prête"), launch + 60_000L, pendingStartAt = launch))
        // 2 min après, toujours pas démarré.
        val a = d.onStatus(state("ready", "Prête"), launch + 120_000L, pendingStartAt = launch)
        assertNotNull(a)
        assertEquals(AnomalyDetector.KIND_START, a!!.kind)
        assertEquals("Le cycle n'a pas démarré", a.title)
        assertTrue(a.message.contains("2 min"))
        assertTrue(a.message.contains("Prête"))
        // Une seule alerte pour ce lancement.
        assertNull(d.onStatus(state("ready", "Prête"), launch + 180_000L, pendingStartAt = launch))
    }

    @Test
    fun cycleStartedBeforeGraceGivesNoStartAlert() {
        val d = AnomalyDetector()
        val launch = 5_000_000L
        assertNull(d.onStatus(state("running", "En cours"), launch + 30_000L, pendingStartAt = launch))
        assertNull(d.onStatus(state("ready", "Prête"), launch + 180_000L, pendingStartAt = launch))
        // Pause ou départ différé comptent comme un cycle lancé : pas d'alerte de démarrage.
        assertNull(d.onStatus(state("paused", "Pause"), launch + 180_000L, pendingStartAt = launch))
    }

    @Test
    fun startFailureShowsMachineError() {
        val d = AnomalyDetector()
        val launch = 5_000_000L
        val st = MachineStatus(
            online = true,
            state = "error",
            stateLabel = "Erreur",
            errorCode = "4",
            errorLabel = "Défaut de remplissage",
        )
        val a = d.onStatus(st, launch + 120_000L, pendingStartAt = launch)
        assertNotNull(a)
        assertEquals(AnomalyDetector.KIND_START, a!!.kind)
        assertTrue(a.message.contains("erreur 4"))
        assertTrue(a.message.contains("Défaut de remplissage"))
    }

    @Test
    fun noPendingStartMeansNoStartAlert() {
        val d = AnomalyDetector()
        assertNull(d.onStatus(state("ready", "Prête"), 5_000_000L, pendingStartAt = 0L))
        assertFalse(AnomalyDetector.isAnomaly("finished"))
    }
}
