package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStateTest {

    private fun model(
        online: Boolean = true,
        state: String? = "running",
        monitorEnabled: Boolean = true,
        hasReplay: Boolean = false,
        title: String = "Lavage en cours",
        text: String = "Coton · reste 0:01",
        remainingSeconds: Int? = 65,
        favoriteLabel: String? = null,
    ) = WidgetState.model(online, state, monitorEnabled, hasReplay, title, text, remainingSeconds, favoriteLabel)

    @Test
    fun runningShowsRemainingPauseAndStop() {
        val m = model()
        assertEquals("Lavage en cours", m.title)
        assertEquals("0:01", m.remaining)
        assertEquals(WidgetState.DOT_ACTIVE, m.dot)
        assertTrue(m.pause)
        assertTrue(m.stop)
        assertFalse(m.replay)
    }

    @Test
    fun pausedShowsStopOnlyAndKeepsRemaining() {
        val m = model(state = "paused", remainingSeconds = 125)
        assertEquals("0:02", m.remaining)
        assertEquals(WidgetState.DOT_PAUSED, m.dot)
        assertFalse(m.pause)
        assertTrue(m.stop)
    }

    @Test
    fun finishedOffersReplayWhenSavedCycleExists() {
        val m = model(state = "finished", remainingSeconds = null, hasReplay = true, title = "Cycle terminé", text = "Vous pouvez retirer le linge")
        assertEquals("", m.remaining)
        assertEquals(WidgetState.DOT_FINISHED, m.dot)
        assertFalse(m.pause)
        assertFalse(m.stop)
        assertTrue(m.replay)
    }

    @Test
    fun finishedWithoutSavedCycleHidesReplay() {
        val m = model(state = "finished", remainingSeconds = null, hasReplay = false)
        assertFalse(m.replay)
    }

    @Test
    fun runningNeverOffersReplay() {
        val m = model(hasReplay = true)
        assertFalse(m.replay)
    }

    @Test
    fun offlineShowsNoCommandAndNoRemaining() {
        val m = model(online = false, title = "Machine injoignable", text = "3 relevé(s) sans réponse · nouvel essai dans 30 s")
        assertEquals("", m.remaining)
        assertEquals(WidgetState.DOT_OFFLINE, m.dot)
        assertFalse(m.pause)
        assertFalse(m.stop)
        assertFalse(m.replay)
    }

    @Test
    fun errorUsesErrorDot() {
        val m = model(state = "error", remainingSeconds = null, title = "Erreur machine E3", text = "Filtre bouché")
        assertEquals(WidgetState.DOT_ERROR, m.dot)
        assertFalse(m.pause)
        assertFalse(m.stop)
    }

    @Test
    fun noRelevantRemainingTimeIsHidden() {
        assertEquals("", model(state = "ready", remainingSeconds = 0).remaining)
        assertEquals("", model(state = "running", remainingSeconds = null).remaining)
        assertEquals("", model(state = "finished", remainingSeconds = 300).remaining)
    }

    @Test
    fun monitorDisabledShowsHintWithoutButtons() {
        val m = model(monitorEnabled = false)
        assertEquals("Surveillance désactivée", m.title)
        assertFalse(m.pause)
        assertFalse(m.stop)
        assertFalse(m.replay)
        assertEquals(WidgetState.DOT_OFFLINE, m.dot)
    }

    @Test
    fun noStateYetShowsWaitingIdle() {
        val m = model(state = null, remainingSeconds = null)
        assertEquals("Surveillance active", m.title)
        assertEquals(WidgetState.DOT_IDLE, m.dot)
        assertFalse(m.pause)
        assertFalse(m.stop)
        assertFalse(m.replay)
    }

    @Test
    fun favoriteButtonShownOnlyWhenIdleAndOnline() {
        assertEquals("Coton 40°", model(state = "ready", favoriteLabel = "Coton 40°").favoriteLabel)
        assertEquals("Coton 40°", model(state = "finished", hasReplay = true, favoriteLabel = "Coton 40°").favoriteLabel)
        assertEquals(null, model(state = "running", favoriteLabel = "Coton 40°").favoriteLabel)
        assertEquals(null, model(state = "paused", favoriteLabel = "Coton 40°").favoriteLabel)
        assertEquals(null, model(state = "ready", online = false, favoriteLabel = "Coton 40°").favoriteLabel)
        assertEquals(null, model(state = "ready", favoriteLabel = null).favoriteLabel)
        assertEquals(null, model(state = null, favoriteLabel = "Coton 40°").favoriteLabel)
        assertEquals(null, model(state = "ready", monitorEnabled = false, favoriteLabel = "Coton 40°").favoriteLabel)
    }

    @Test
    fun ongoingTextMatchesNotificationWording() {
        val running = MachineStatus(online = true, state = "running", programLabel = "Coton", phaseLabel = "Lavage", remainingSeconds = 90, polledAt = 0L)
        assertEquals("Lavage en cours" to "Coton · Lavage · reste 0:01", OngoingStatus.text(running, 0, "30 s"))

        val ready = MachineStatus(online = true, state = "ready")
        assertEquals("Surveillance active" to "En attente d'un cycle · relevé toutes les 5 min", OngoingStatus.text(ready, 0, "5 min"))

        val offline = MachineStatus(online = false)
        assertEquals("Machine injoignable" to "3 relevé(s) sans réponse · nouvel essai dans 30 s", OngoingStatus.text(offline, 3, "30 s"))

        val finished = MachineStatus(online = true, state = "finished")
        assertEquals("Cycle terminé" to "Vous pouvez retirer le linge", OngoingStatus.text(finished, 0, "5 min"))

        val error = MachineStatus(online = true, state = "error", errorCode = "E3", errorLabel = "Filtre bouché")
        assertEquals("Erreur machine E3" to "Filtre bouché", OngoingStatus.text(error, 0, "5 min"))
    }
}
