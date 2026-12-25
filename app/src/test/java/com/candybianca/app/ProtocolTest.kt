package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    private val key = "testkey123456789"

    @Test
    fun encodeHexXorMatchesPythonVector() {
        // Valeur de référence : encode_hex_xor("Write=1&StSt=1", "testkey123456789")
        val hex = Protocol.encodeHexXor("Write=1&StSt=1", "testkey123456789")
        assertEquals(
            "23171A000E584817614767410B06",
            hex
        )
        assertEquals("Write=1&StSt=1", Protocol.decodeHexXor(hex, "testkey123456789"))
    }

    @Test
    fun decodeReadPayloadPlainHexAndXor() {
        val json = "{\"statusLavatrice\":{\"MachMd\":\"2\",\"Temp\":\"40\"}}"
        assertEquals("plain", Protocol.decodeReadPayload(json, null).second)
        val hex = json.toByteArray(Charsets.UTF_8).joinToString("") { String.format("%02X", it.toInt() and 0xFF) }
        assertEquals("hex", Protocol.decodeReadPayload(hex, null).second)
        val xored = Protocol.encodeHexXor(json, key)
        val (decoded, enc) = Protocol.decodeReadPayload(xored, key)
        assertEquals("hex+xor", enc)
        assertEquals(json, decoded)
    }

    @Test
    fun normalizeStatusRunning() {
        val fields = Protocol.extractFields(
            """
            {"statusLavatrice":{"MachMd":"2","PrPh":"2","Pr":"1","PrCode":"65","PrStr":"Cottons",
            "Temp":"40","SpinSp":"14","RemTime":"2517","RemoteCtrValid":"1","Err":"0","SLevTgt":"2"}}
            """.trimIndent()
        )
        val st = Protocol.normalizeStatus(fields, "seconds")
        assertTrue(st.online)
        assertEquals("running", st.state)
        assertEquals("En cours", st.stateLabel)
        assertEquals("Lavage", st.phaseLabel)
        assertEquals("Coton (1)", st.programLabel)
        assertEquals(40, st.temperatureC)
        assertEquals(1400, st.spinRpm)
        assertEquals(2517, st.remainingSeconds)
        assertEquals(true, st.remoteControlActive)
        assertNull(st.errorCode)
        assertEquals(2, st.soilLevel)
    }

    @Test
    fun normalizeStatusReadyWithSentinels() {
        val fields = Protocol.extractFields(
            """{"MachMd":"1","Pr":"1","PrCode":"65","Temp":"255","SpinSp":"255","RemTime":"60000","WiFiStatus":"1","Err":"255"}"""
        )
        val st = Protocol.normalizeStatus(fields)
        assertEquals("ready", st.state)
        assertNull(st.temperatureC)
        assertNull(st.spinRpm)
        assertNull(st.remainingSeconds)
        assertEquals(true, st.remoteControlActive)
        assertNull(st.errorCode)
    }

    @Test
    fun normalizeStatusErrorAndMinutes() {
        val fields = mapOf("MachMd" to "6", "Err" to "E04", "RemTime" to "30", "WiFiStatus" to "0")
        val st = Protocol.normalizeStatus(fields, "minutes")
        assertEquals("error", st.state)
        assertEquals("E04", st.errorCode)
        assertEquals("Défaut de remplissage (arrivée d'eau)", st.errorLabel)
        assertEquals(1800, st.remainingSeconds)
        assertEquals(false, st.remoteControlActive)
    }

    @Test
    fun buildProgramStartMatchesPythonFrame() {
        val cottons = Programs.byKey("cottons")!!
        val frame = Protocol.buildProgramStart(cottons, temperatureC = 40, spinRpm = 1000, soilLevel = 2, delayMinutes = 90)
        assertEquals(
            "Write=1&StSt=1&DelVl=3&PrNm=1&PrCode=65&PrStr=Cottons&TmpTgt=40&SLevTgt=2&SpdTgt=10" +
                "&OptMsk1=0&OptMsk2=0&Lang=1&Stm=0&Dry=0&ED=0&RecipeId=0&StartCheckUp=0&DispTestOn=1",
            frame
        )
        val plain = Protocol.buildProgramStart(cottons, temperatureC = 40)
        assertTrue(plain.startsWith("Write=1&StSt=1&DelVl=0&PrNm=1&PrCode=65&PrStr=Cottons&TmpTgt=40&SLevTgt=3&"))
    }

    @Test
    fun buildProgramStartRejectsBadDelay() {
        val cottons = Programs.byKey("cottons")!!
        for (bad in listOf(45, 1440, -30)) {
            var threw = false
            try {
                Protocol.buildProgramStart(cottons, delayMinutes = bad)
            } catch (e: ProtocolException) {
                threw = true
            }
            assertTrue("delay $bad doit être refusé", threw)
        }
    }

    @Test
    fun buildCommands() {
        val raw = mapOf("MachMd" to "5", "PrNm" to "1", "PrCode" to "65", "PrStr" to "Cottons", "Temp" to "40", "SpinSp" to "10")
        assertEquals("Write=1&StSt=0&PrNm=1&DelVl=0", Protocol.buildCommand("stop", raw))
        assertEquals("Write=1&StSt=2&PrNm=1", Protocol.buildCommand("pause", raw))
        val start = Protocol.buildCommand("start", raw)
        assertTrue(start.startsWith("Write=1&StSt=1&DelVl=0&PrNm=1&PrCode=65&PrStr=Cottons&TmpTgt=40&SLevTgt=3&SpdTgt=10&"))
        assertFalse(Protocol.buildCommand("stop", mapOf("MachMd" to "2", "PrNm" to "1")).contains("DelVl"))
    }

    @Test
    fun programRecognition() {
        assertEquals("cottons", Programs.findByPrStr("Cottons")?.key)
        assertEquals("rapid", Programs.findByPrStr("Rapid 14'/30'/44'")?.key)
        assertEquals("mixed", Programs.findByPrCode("5")?.key)
        assertEquals("rinse", Programs.findBySelector("8")?.key)
        assertNull(Programs.findByPrStr("Unknown program"))
    }
}
