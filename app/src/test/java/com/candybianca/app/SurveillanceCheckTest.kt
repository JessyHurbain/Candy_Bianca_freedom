package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurveillanceCheckTest {

    private val now = 10_000_000_000L

    @Test
    fun noAlertWhenMonitoringDisabledOrAddressEmpty() {
        assertFalse(SurveillanceCheck.isStale(false, "10.0.0.5", 0L, now))
        assertFalse(SurveillanceCheck.isStale(false, "10.0.0.5", now - 60 * 60_000L, now))
        assertFalse(SurveillanceCheck.isStale(true, "", 0L, now))
        assertFalse(SurveillanceCheck.isStale(true, "  ", 0L, now))
    }

    @Test
    fun alertWhenHeartbeatMissingOrStale() {
        assertTrue(SurveillanceCheck.isStale(true, "10.0.0.5", 0L, now))
        assertFalse(SurveillanceCheck.isStale(true, "10.0.0.5", now - 5 * 60_000L, now))
        assertFalse(SurveillanceCheck.isStale(true, "10.0.0.5", now - SurveillanceCheck.STALE_MS, now))
        assertTrue(SurveillanceCheck.isStale(true, "10.0.0.5", now - SurveillanceCheck.STALE_MS - 1, now))
    }

    @Test
    fun batteryHintShownOncePerInterval() {
        assertTrue(SurveillanceCheck.shouldShowBatteryHint(0L, now))
        assertTrue(SurveillanceCheck.shouldShowBatteryHint(now - SurveillanceCheck.BATTERY_HINT_INTERVAL_MS, now))
        assertFalse(SurveillanceCheck.shouldShowBatteryHint(now - 24 * 60 * 60_000L, now))
    }

    @Test
    fun textsExplainWhatToDo() {
        assertEquals("Surveillance arrêtée", SurveillanceCheck.TITLE)
        assertTrue(SurveillanceCheck.MESSAGE.contains("relancer"))
        assertTrue(SurveillanceCheck.MESSAGE.contains("alertes"))
    }
}
