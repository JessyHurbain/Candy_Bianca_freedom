package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class CycleOfflineTest {

    @Test
    fun noAlertBeforeThreeMinutes() {
        val start = 1_000_000L
        assertFalse(CycleOffline.shouldAlert(0L, start, false))
        assertFalse(CycleOffline.shouldAlert(start, start, false))
        assertFalse(CycleOffline.shouldAlert(start, start + 2 * 60_000L, false))
    }

    @Test
    fun alertAtThreeMinutesOnlyOnce() {
        val start = 1_000_000L
        assertTrue(CycleOffline.shouldAlert(start, start + CycleOffline.DELAY_MS, false))
        assertTrue(CycleOffline.shouldAlert(start, start + 10 * 60_000L, false))
        assertFalse(CycleOffline.shouldAlert(start, start + 10 * 60_000L, true))
    }

    @Test
    fun messageGivesMinutesAndProgram() {
        assertEquals("Machine injoignable pendant le cycle", CycleOffline.title())
        val m = CycleOffline.message("Coton", 4 * 60_000L + 30_000L)
        assertTrue(m.contains("4 min"))
        assertTrue(m.contains("Coton"))
        assertTrue(m.contains("Wi-Fi"))
        val noProg = CycleOffline.message(null, 1_000L)
        assertTrue(noProg.contains("1 min"))
        assertFalse(noProg.contains("("))
    }
}

class OngoingEndTimeTest {

    @Test
    fun runningShowsEstimatedEndClock() {
        val polledAt = Instant.parse("2026-12-25T19:00:00Z").toEpochMilli()
        val st = MachineStatus(
            online = true,
            state = "running",
            programLabel = "Coton",
            phaseLabel = "Lavage",
            remainingSeconds = 45 * 60,
            polledAt = polledAt,
        )
        val expectedClock = Instant.ofEpochMilli(polledAt + 45 * 60_000L)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        val (title, text) = OngoingStatus.text(st, 0, "30 s")
        assertEquals("Lavage en cours", title)
        assertEquals("Coton · Lavage · fin vers $expectedClock (reste 0:45)", text)
    }

    @Test
    fun delayedShowsEstimatedStartClock() {
        val polledAt = Instant.parse("2026-12-25T19:00:00Z").toEpochMilli()
        val st = MachineStatus(
            online = true,
            state = "delayed",
            programLabel = "Coton",
            remainingSeconds = 30 * 60,
            polledAt = polledAt,
        )
        val expectedClock = Instant.ofEpochMilli(polledAt + 30 * 60_000L)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        val (title, text) = OngoingStatus.text(st, 0, "30 s")
        assertEquals("Départ différé", title)
        assertEquals("Coton · départ vers $expectedClock (reste 0:30)", text)
    }
}
