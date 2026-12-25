package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingAssistantTest {

    @Test
    fun homeOn24GhzIsOk() {
        val a = PairingAssistant.bandAdvice("Maison", setOf("Maison", "Voisin"), setOf("Voisin-5G"))
        assertNotNull(a)
        assertEquals(PairingAssistant.BandLevel.OK_24, a!!.level)
        assertFalse(a.isWarning)
        assertTrue(a.message.contains("2,4 GHz"))
    }

    @Test
    fun homeOnlyOn5GhzWarns() {
        val a = PairingAssistant.bandAdvice("Maison", setOf("Voisin"), setOf("Maison", "Voisin-5G"))
        assertEquals(PairingAssistant.BandLevel.ONLY_5, a!!.level)
        assertTrue(a.isWarning)
        assertTrue(a.message.contains("5 GHz"))
        assertTrue(a.message.contains("2,4 GHz"))
    }

    @Test
    fun sameNameOnBothBandsIsDualBand() {
        val a = PairingAssistant.bandAdvice("Maison", setOf("Maison"), setOf("Maison"))
        assertEquals(PairingAssistant.BandLevel.DUAL_BAND, a!!.level)
        assertFalse(a.isWarning)
    }

    @Test
    fun connectedOn5GhzWarnsEvenWithoutScanEntry() {
        val a = PairingAssistant.bandAdvice(
            homeSsid = "Maison",
            ssids24 = emptySet(),
            ssids5 = emptySet(),
            connectedSsid = "Maison",
            connectedFreqMhz = 5180,
        )
        assertEquals(PairingAssistant.BandLevel.ONLY_5, a!!.level)
    }

    @Test
    fun connectedOn24GhzIsOkEvenIfScanMissedIt() {
        val a = PairingAssistant.bandAdvice(
            homeSsid = "Maison",
            ssids24 = emptySet(),
            ssids5 = emptySet(),
            connectedSsid = "Maison",
            connectedFreqMhz = 2437,
        )
        assertEquals(PairingAssistant.BandLevel.OK_24, a!!.level)
    }

    @Test
    fun unseenNetworkIsNotSeen24() {
        val a = PairingAssistant.bandAdvice("Maison", setOf("Voisin"), setOf("Autre"))
        assertEquals(PairingAssistant.BandLevel.NOT_SEEN_24, a!!.level)
        assertFalse(a.isWarning)
    }

    @Test
    fun emptyHomeGivesNoAdvice() {
        assertNull(PairingAssistant.bandAdvice("  ", setOf("Maison"), setOf("Maison")))
    }

    @Test
    fun gatewayPrefix() {
        assertEquals("192.168.1", PairingAssistant.prefixOf("192.168.1.1"))
        assertEquals("10.0.0", PairingAssistant.prefixOf("10.0.0.254"))
        assertNull(PairingAssistant.prefixOf("192.168.1"))
        assertNull(PairingAssistant.prefixOf("192.168.1.300"))
        assertNull(PairingAssistant.prefixOf("abc.def.1.1"))
        assertNull(PairingAssistant.prefixOf(null))
    }

    @Test
    fun missingApHelpGivesChecklist() {
        val help = PairingAssistant.missingApHelp()
        assertTrue(help.contains("WIFIWASHMACHINE-xxxx"))
        assertTrue(help.contains("mode appairage"))
        assertTrue(help.contains("Réessayer"))
    }
}
