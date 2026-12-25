package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorGuideTest {

    @Test
    fun everyMachineErrorCodeHasAGuide() {
        for (code in Protocol.ERROR_CODES.keys) {
            val h = ErrorGuide.help(code)
            assertNotNull("Code $code sans fiche", h)
            assertEquals(code, h!!.code)
            assertTrue(h.cause.isNotBlank())
            assertTrue(h.actions.size >= 2)
        }
    }

    @Test
    fun codesAreNormalizedLikeErrorLabels() {
        assertEquals("4", ErrorGuide.normalize("E04"))
        assertEquals("4", ErrorGuide.normalize("e4"))
        assertEquals("12", ErrorGuide.normalize(" E12 "))
        assertNull(ErrorGuide.normalize(null))
        assertNull(ErrorGuide.normalize("  "))
        assertEquals("4", ErrorGuide.help("E04")!!.code)
        assertEquals("Défaut de remplissage (arrivée d'eau)", ErrorGuide.help("E04")!!.title)
    }

    @Test
    fun unknownCodeGivesNoGuide() {
        assertNull(ErrorGuide.help("99"))
        assertNull(ErrorGuide.help(null))
    }

    @Test
    fun formattedHelpHasCauseAndActions() {
        val text = ErrorGuide.format(ErrorGuide.help("2")!!)
        assertTrue(text.startsWith("E2 — Défaut de vidange (pompe)"))
        assertTrue(text.contains("Cause probable :"))
        assertTrue(text.contains("À faire :"))
        assertTrue(text.contains("• "))
        assertTrue(text.contains("filtre"))
    }
}

class MaintenanceTest {

    @Test
    fun counterIncrementsAndReaches30() {
        assertEquals(1, Maintenance.nextCount(0))
        assertEquals(30, Maintenance.nextCount(29))
        assertFalse(Maintenance.shouldRemind(29, false))
        assertTrue(Maintenance.shouldRemind(30, false))
        assertTrue(Maintenance.shouldRemind(31, false))
    }

    @Test
    fun reminderOnlyOncePerPeriod() {
        assertFalse(Maintenance.shouldRemind(30, true))
        assertFalse(Maintenance.shouldRemind(45, true))
    }

    @Test
    fun remainingCycles() {
        assertEquals(30, Maintenance.remaining(0))
        assertEquals(1, Maintenance.remaining(29))
        assertEquals(0, Maintenance.remaining(30))
        assertEquals(0, Maintenance.remaining(35))
    }

    @Test
    fun summaryMentionsCountAndDueState() {
        assertTrue(Maintenance.summary(12).contains("12 sur 30"))
        assertTrue(Maintenance.summary(12).contains("18 cycle(s)"))
        assertTrue(Maintenance.summary(30).contains("dû"))
    }

    @Test
    fun alertMentionsFilterAutoCleanAndDoneAction() {
        val a = Maintenance.alert(30)
        assertEquals(Maintenance.KIND_REMINDER, a.kind)
        assertEquals("Entretien de la machine", a.title)
        assertTrue(a.message.contains("30 cycles"))
        assertTrue(a.message.contains("filtre"))
        assertTrue(a.message.contains("auto-nettoyage"))
        assertTrue(a.message.contains("C'est fait"))
    }

    @Test
    fun guideExplainsFilterAndRemoteLimit() {
        assertTrue(Maintenance.GUIDE.contains("filtre"))
        assertTrue(Maintenance.GUIDE.contains("Auto-nettoyage"))
        assertTrue(Maintenance.GUIDE.contains("pas lançable à distance"))
    }
}
