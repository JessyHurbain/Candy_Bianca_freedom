package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleAlertTest {

    @Test
    fun runningToFinishedAlerts() {
        val a = CycleAlert.detect("running", "finished", program = "Coton (1)")
        assertNotNull(a)
        assertEquals("finished", a!!.kind)
        assertEquals("Cycle terminé", a.title)
        assertTrue(a.message.contains("Coton (1)"))
    }

    @Test
    fun pausedAndDelayedAreActiveStates() {
        assertNotNull(CycleAlert.detect("paused", "finished", program = "Laine"))
        assertNotNull(CycleAlert.detect("delayed", "error", program = "Coton"))
        assertNotNull(CycleAlert.detect("delay_selection", "error", program = "Coton"))
    }

    @Test
    fun runningToErrorAlertsWithCodeAndLabel() {
        val a = CycleAlert.detect("running", "error", program = "Coton (1)", errorCode = "4", errorLabel = "Défaut de remplissage")
        assertNotNull(a)
        assertEquals("error", a!!.kind)
        assertEquals("Erreur machine 4", a.title)
        assertTrue(a.message.contains("Coton (1)"))
        assertTrue(a.message.contains("Défaut de remplissage"))
    }

    @Test
    fun errorWithoutLabelFallsBack() {
        val a = CycleAlert.detect("running", "error", program = null, errorCode = null, errorLabel = null)
        assertEquals("Erreur machine", a!!.title)
        assertTrue(a.message.contains("consultez la machine"))
    }

    @Test
    fun noAlertWithoutActivePreviousState() {
        assertNull(CycleAlert.detect(null, "finished", program = "Coton"))
        assertNull(CycleAlert.detect("ready", "error", errorCode = "4"))
        assertNull(CycleAlert.detect("off", "finished"))
        assertNull(CycleAlert.detect("finished", "finished"))
        assertNull(CycleAlert.detect("error", "error", errorCode = "4"))
    }

    @Test
    fun noAlertWhileStillRunningOrPaused() {
        assertNull(CycleAlert.detect("running", "running", program = "Coton"))
        assertNull(CycleAlert.detect("running", "paused", program = "Coton"))
        assertNull(CycleAlert.detect("paused", "running", program = "Coton"))
    }
}

class OfflineAlertTest {

    @Test
    fun noAlertBeforeThreshold() {
        assertTrue(!OfflineAlert.shouldAlert(0, false))
        assertTrue(!OfflineAlert.shouldAlert(1, false))
        assertTrue(!OfflineAlert.shouldAlert(2, false))
    }

    @Test
    fun alertAtThreshold() {
        assertTrue(OfflineAlert.shouldAlert(3, false))
        assertTrue(OfflineAlert.shouldAlert(4, false))
    }

    @Test
    fun alertOnlyOncePerOutage() {
        assertTrue(!OfflineAlert.shouldAlert(3, true))
        assertTrue(!OfflineAlert.shouldAlert(5, true))
    }

    @Test
    fun messageMentionsPollsAndAdvice() {
        assertEquals("Machine injoignable", OfflineAlert.title())
        val m = OfflineAlert.message(3)
        assertTrue(m.contains("3 relevés"))
        assertTrue(m.contains("1 min"))
        assertTrue(m.contains("Wi-Fi"))
    }
}

class MonitorScheduleTest {

    @Test
    fun firstPollIsImmediate() {
        assertEquals(0L, MonitorSchedule.waitMs(0L, 1_000_000L))
    }

    @Test
    fun waitsRemainingTimeUpTo30s() {
        val now = 1_000_000L
        assertEquals(30_000L, MonitorSchedule.waitMs(now, now))
        assertEquals(20_000L, MonitorSchedule.waitMs(now - 10_000L, now))
        assertEquals(1L, MonitorSchedule.waitMs(now - 29_999L, now))
    }

    @Test
    fun noWaitAfter30sElapsed() {
        val now = 1_000_000L
        assertEquals(0L, MonitorSchedule.waitMs(now - 30_000L, now))
        assertEquals(0L, MonitorSchedule.waitMs(now - 45_000L, now))
    }

    @Test
    fun clockGoingBackwardsNeverExceeds30s() {
        val now = 1_000_000L
        assertEquals(30_000L, MonitorSchedule.waitMs(now + 5_000L, now))
    }
}
