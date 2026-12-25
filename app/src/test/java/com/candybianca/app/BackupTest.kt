package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {

    private val cycleFinished = CycleRecord(
        id = 1,
        program = "Coton",
        temperatureC = 40,
        spinRpm = 12,
        startedAt = 1_700_000_000_000,
        endedAt = 1_700_000_600_000,
        endState = "finished",
    )
    private val cycleError = CycleRecord(
        id = 2,
        program = "Rapide 30",
        temperatureC = null,
        spinRpm = 0,
        startedAt = 1_700_001_000_000,
        endedAt = 1_700_001_100_000,
        endState = "error",
        errorCode = "E3",
        errorLabel = "Filtre bouché",
    )

    @Test
    fun roundTripKeepsSettingsAndCycles() {
        val settings = Backup.Settings(
            ip = "192.168.10.20",
            port = 8080,
            key = "abcdefghijklmnop",
            remtimeUnit = "minutes",
            monitorEnabled = false,
            quietEnabled = false,
            quietStartMinutes = 1380,
            quietEndMinutes = 390,
            cyclesSinceMaintenance = 7,
            lastLaunch = "{\"program\":\"coton\"}",
            lastFinishedFields = "{\"PrNm\":\"1\"}",
            favoritesJson = "[{\"program\":\"cottons\",\"temp\":40,\"spin\":1000}]",
        )
        val json = Backup.encode(settings, listOf(cycleFinished, cycleError), createdAt = 1_700_002_000_000)
        val data = Backup.decode(json)
        assertEquals(settings, data.settings)
        assertEquals(listOf(cycleFinished, cycleError), data.cycles)
    }

    @Test
    fun keyIsOmittedByDefault() {
        val json = Backup.encode(Backup.Settings(ip = "10.0.0.2"), emptyList())
        assertTrue(!json.contains("\"key\""))
        assertNull(Backup.decode(json).settings.key)
    }

    @Test
    fun openCycleIsImportedAsInterrupted() {
        val open = CycleRecord(
            id = 5,
            program = "Coton",
            temperatureC = 30,
            spinRpm = 10,
            startedAt = 1_700_000_000_000,
            endedAt = null,
            endState = "running",
        )
        val json = Backup.encode(Backup.Settings(), listOf(open))
        val restored = Backup.decode(json).cycles.single()
        assertEquals("interrupted", restored.endState)
        assertEquals(open.startedAt, restored.endedAt)
        assertEquals("Coton", restored.program)
    }

    @Test
    fun invalidFileGivesClearError() {
        val ex = assertThrows(BackupException::class.java) { Backup.decode("pas du json") }
        assertTrue(ex.message!!.contains("illisible"))
        assertThrows(BackupException::class.java) { Backup.decode("{ \"cycles\": [] }") }
    }

    @Test
    fun unknownVersionIsRejected() {
        val json = """{"version": 99, "settings": {}, "cycles": []}"""
        val ex = assertThrows(BackupException::class.java) { Backup.decode(json) }
        assertTrue(ex.message!!.contains("Version"))
    }

    @Test
    fun badValuesUseSafeDefaults() {
        val json = """{
            "version": 1,
            "settings": {"ip": " 10.0.0.5 ", "port": 99999, "key": "trop court", "remtimeUnit": "heures",
                         "quietStartMinutes": -5, "quietEndMinutes": 5000, "cyclesSinceMaintenance": -3},
            "cycles": [ {"program": "", "started": 100}, {"program": "Laine", "started": 0}, {"program": "Laine", "started": 200, "ended": 300, "state": "error", "err": "E1"} ]
        }"""
        val data = Backup.decode(json)
        assertEquals("10.0.0.5", data.settings.ip)
        assertEquals(80, data.settings.port)
        assertNull(data.settings.key)
        assertEquals("seconds", data.settings.remtimeUnit)
        assertEquals(0, data.settings.quietStartMinutes)
        assertEquals(1439, data.settings.quietEndMinutes)
        assertEquals(0, data.settings.cyclesSinceMaintenance)
        assertEquals(1, data.cycles.size)
        assertEquals("Laine", data.cycles[0].program)
        assertEquals("error", data.cycles[0].endState)
        assertEquals("E1", data.cycles[0].errorCode)
    }
}
