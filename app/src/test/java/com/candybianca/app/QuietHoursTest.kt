package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietHoursTest {

    private fun hm(h: Int, m: Int = 0) = h * 60 + m

    @Test
    fun nightRangeCrossesMidnight() {
        val start = hm(22)
        val end = hm(7)
        assertTrue(QuietHours.inRange(hm(22), start, end))
        assertTrue(QuietHours.inRange(hm(23, 59), start, end))
        assertTrue(QuietHours.inRange(hm(0), start, end))
        assertTrue(QuietHours.inRange(hm(3, 30), start, end))
        assertTrue(QuietHours.inRange(hm(6, 59), start, end))
        assertFalse(QuietHours.inRange(hm(7), start, end))
        assertFalse(QuietHours.inRange(hm(12), start, end))
        assertFalse(QuietHours.inRange(hm(21, 59), start, end))
    }

    @Test
    fun dayRangeStaysInsideBounds() {
        val start = hm(13)
        val end = hm(15)
        assertFalse(QuietHours.inRange(hm(12, 59), start, end))
        assertTrue(QuietHours.inRange(hm(13), start, end))
        assertTrue(QuietHours.inRange(hm(14, 59), start, end))
        assertFalse(QuietHours.inRange(hm(15), start, end))
    }

    @Test
    fun sameStartAndEndDisablesQuietRange() {
        val t = hm(23)
        assertFalse(QuietHours.inRange(t, hm(8), hm(8)))
    }

    @Test
    fun doNotDisturbSilencesEvenOutsideQuietHours() {
        assertTrue(QuietHours.shouldSilence(hm(12), enabled = false, hm(22), hm(7), dndActive = true))
        assertTrue(QuietHours.shouldSilence(hm(12), enabled = true, hm(22), hm(7), dndActive = true))
    }

    @Test
    fun quietRangeRespectsEnabledFlag() {
        assertTrue(QuietHours.shouldSilence(hm(23), enabled = true, hm(22), hm(7), dndActive = false))
        assertFalse(QuietHours.shouldSilence(hm(23), enabled = false, hm(22), hm(7), dndActive = false))
        assertFalse(QuietHours.shouldSilence(hm(12), enabled = true, hm(22), hm(7), dndActive = false))
    }

    @Test
    fun formatDefaults() {
        assertEquals("22:00", QuietHours.format(QuietHours.DEFAULT_START_MINUTES))
        assertEquals("07:00", QuietHours.format(QuietHours.DEFAULT_END_MINUTES))
    }
}

class ForgottenLaundryTest {

    @Test
    fun noReminderBefore20Min() {
        val end = 1_000_000L
        assertFalse(ForgottenLaundry.shouldRemind("finished", end, end, false))
        assertFalse(ForgottenLaundry.shouldRemind("finished", end, end + 19 * 60_000L, false))
    }

    @Test
    fun reminderAt20MinIfStillFinished() {
        val end = 1_000_000L
        assertTrue(ForgottenLaundry.shouldRemind("finished", end, end + 20 * 60_000L, false))
        assertTrue(ForgottenLaundry.shouldRemind("finished", end, end + 25 * 60_000L, false))
    }

    @Test
    fun reminderOnlyOncePerFinishedCycle() {
        val end = 1_000_000L
        assertFalse(ForgottenLaundry.shouldRemind("finished", end, end + 25 * 60_000L, true))
    }

    @Test
    fun noReminderWhenMachineNotFinished() {
        assertFalse(ForgottenLaundry.shouldRemind("ready", 1_000_000L, 9_000_000L, false))
        assertFalse(ForgottenLaundry.shouldRemind("running", 1_000_000L, 9_000_000L, false))
        assertFalse(ForgottenLaundry.shouldRemind("finished", 0L, 9_000_000L, false))
    }

    @Test
    fun alertExplainsLaundryIsStillInside() {
        val a = ForgottenLaundry.alert("Coton (1)")
        assertEquals(ForgottenLaundry.KIND, a.kind)
        assertEquals("Linge oublié", a.title)
        assertTrue(a.message.contains("20 min"))
        assertTrue(a.message.contains("Terminé"))
        assertTrue(a.message.contains("Coton (1)"))
        assertTrue(a.message.contains("filtre"))
    }
}
