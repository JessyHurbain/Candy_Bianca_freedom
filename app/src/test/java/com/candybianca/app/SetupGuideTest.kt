package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupGuideTest {

    private fun input(
        wifiEnabled: Boolean = true,
        connectedSsid: String? = "Maison-WiFi",
        locationEnabled: Boolean = true,
        permissionsGranted: Boolean = true,
        notificationsEnabled: Boolean = true,
        monitorEnabled: Boolean = true,
        batteryUnrestricted: Boolean = true,
        machineIp: String = "192.168.10.20",
        keyConfigured: Boolean = true,
        machineOnline: Boolean? = true,
    ) = SetupGuide.Input(
        wifiEnabled, connectedSsid, locationEnabled, permissionsGranted,
        notificationsEnabled, monitorEnabled, batteryUnrestricted,
        machineIp, keyConfigured, machineOnline,
    )

    @Test
    fun everythingOkGivesReadySummary() {
        val checks = SetupGuide.checks(input())
        assertTrue(checks.all { it.ok })
        assertEquals("Tout est prêt pour piloter la machine.", SetupGuide.summary(checks))
    }

    @Test
    fun missingLocationAndPermissionAreReportedWithActions() {
        val checks = SetupGuide.checks(input(locationEnabled = false, permissionsGranted = false))
        val location = checks.first { it.id == "location" }
        assertFalse(location.ok)
        assertEquals(SetupGuide.Action.LOCATION_SETTINGS, location.action)
        val perms = checks.first { it.id == "permissions" }
        assertFalse(perms.ok)
        assertEquals(SetupGuide.Action.APP_SETTINGS, perms.action)
        assertEquals("2 points à corriger avant de piloter la machine.", SetupGuide.summary(checks))
    }

    @Test
    fun optionalKeyDoesNotBlockReadySummary() {
        val checks = SetupGuide.checks(input(keyConfigured = false))
        val key = checks.first { it.id == "key" }
        assertFalse(key.ok)
        assertTrue(key.optional)
        assertEquals("Tout est prêt pour piloter la machine.", SetupGuide.summary(checks))
    }

    @Test
    fun unknownOrOfflineMachineIsNotOk() {
        val unknown = SetupGuide.checks(input(machineOnline = null)).first { it.id == "machine_online" }
        assertFalse(unknown.ok)
        assertTrue(unknown.detail.contains("Pas encore de relevé"))
        val offline = SetupGuide.checks(input(machineOnline = false)).first { it.id == "machine_online" }
        assertFalse(offline.ok)
        assertEquals("1 point à corriger avant de piloter la machine.", SetupGuide.summary(SetupGuide.checks(input(machineOnline = false))))
    }

    @Test
    fun wifiOffOrNoSsidShowsWifiActions() {
        val checks = SetupGuide.checks(input(wifiEnabled = false, connectedSsid = null))
        for (id in listOf("wifi_on", "wifi_connected")) {
            val c = checks.first { it.id == id }
            assertFalse(c.ok)
            assertEquals(SetupGuide.Action.WIFI_SETTINGS, c.action)
        }
    }

    @Test
    fun batteryNotificationsAndAddressHaveActions() {
        val checks = SetupGuide.checks(
            input(
                batteryUnrestricted = false,
                notificationsEnabled = false,
                machineIp = "",
                monitorEnabled = false,
            )
        )
        assertEquals(SetupGuide.Action.BATTERY_SETTINGS, checks.first { it.id == "battery" }.action)
        assertEquals(SetupGuide.Action.NOTIFICATION_SETTINGS, checks.first { it.id == "notifications" }.action)
        val ip = checks.first { it.id == "machine_ip" }
        assertFalse(ip.ok)
        assertEquals(SetupGuide.Action.OPEN_SETTINGS, ip.action)
        assertFalse(checks.first { it.id == "monitor" }.ok)
        assertEquals(SetupGuide.Action.NONE, checks.first { it.id == "monitor" }.action)
    }

    @Test
    fun stepsMentionPairingAndRestore() {
        assertTrue(SetupGuide.STEPS.contains("Appairer"))
        assertTrue(SetupGuide.STEPS.contains("Restaurer une sauvegarde"))
    }
}
