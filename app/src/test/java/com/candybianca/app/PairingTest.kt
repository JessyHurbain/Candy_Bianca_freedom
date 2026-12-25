package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.Random
import kotlin.concurrent.thread

class PairingTest {

    /** Mini serveur HTTP local (java.net uniquement) pour tester l'appairage sans machine. */
    private class MiniHttpServer(private val handler: (String) -> String) {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        private val worker = thread(isDaemon = true) {
            try {
                while (!server.isClosed) {
                    val socket = server.accept()
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                        }
                        val path = requestLine.split(" ").getOrNull(1) ?: "/"
                        val body = handler(path).toByteArray(Charsets.UTF_8)
                        val out = s.getOutputStream()
                        out.write(
                            ("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n" +
                                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
                        )
                        out.write(body)
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }

        fun close() {
            try {
                server.close()
            } catch (_: Exception) {
            }
        }
    }

    @Test
    fun deviceKeyIs16LettersAToN() {
        val key = Pairing.generateDeviceKey(Random(42))
        assertEquals(16, key.length)
        assertTrue(key.all { it in 'a'..'n' })
        assertEquals(Pairing.generateDeviceKey(Random(7)), Pairing.generateDeviceKey(Random(7)))
    }

    @Test
    fun machineApDetection() {
        assertTrue(Pairing.isMachineAp("WIFIWASHMACHINE-abcd"))
        assertTrue(Pairing.isMachineAp("  wifiwashmachine-1234"))
        assertFalse(Pairing.isMachineAp("MonWifi"))
        assertFalse(Pairing.isMachineAp(null))
    }

    @Test
    fun bootstrapKeysMatchPythonLogic() {
        // ssid[-8:] + ssid[:8] + cleaned[-8:] + cleaned[:8], répétés deux fois
        val keys = Pairing.bootstrapKeys("WIFIWASHMACHINE-abcd")
        assertEquals(
            listOf(
                "INE-abcdINE-abcd",
                "WIFIWASHWIFIWASH",
                "HINEabcdHINEabcd",
            ),
            keys
        )
    }

    @Test
    fun configPayload() {
        assertEquals(
            "NTW_MODE=3&SSID=MonWifi&PASSWORD=secret&ENCRYPT_KEY=abcdefghijklmnop",
            Pairing.buildConfigPayload("MonWifi", "secret", "abcdefghijklmnop"),
        )
        assertEquals(
            "NTW_MODE=0&SSID=MonWifi&PASSWORD=&ENCRYPT_KEY=abcdefghijklmnop",
            Pairing.buildConfigPayload("MonWifi", "", "abcdefghijklmnop", "0"),
        )
    }

    @Test
    fun sendConfigTriesNextBootstrapKeyAfterBadRequest() {
        val calls = ArrayList<String>()
        var configCalls = 0
        val server = MiniHttpServer { path ->
            when {
                path.startsWith("/http-read.json") -> "{}"
                path.startsWith("/http-config.json") -> {
                    calls.add(path.substringAfter("?"))
                    configCalls++
                    if (configCalls == 1) "BAD REQUEST" else "SUCCESS"
                }
                else -> "?"
            }
        }
        try {
            val base = "http://127.0.0.1:${server.port}"
            val payload = Pairing.buildConfigPayload("MonWifi", "secret", "abcdefghijklmnop")
            val keys = Pairing.bootstrapKeys("WIFIWASHMACHINE-abcd")
            val res = Pairing.sendConfig(listOf(base), payload, keys, timeoutMs = 2000)
            assertTrue(res.ok)
            assertTrue(res.accepted)
            assertEquals("hex+xor", res.mode)
            assertEquals(1, res.keyIndex)
            assertEquals(2, configCalls)
            assertTrue(res.attempts.any { it.contains("clé n°1") && it.contains("BAD REQUEST") })
            // Le 2e appel est chiffré avec la 2e clé d'amorçage et contient la bonne charge utile
            val dataParam = calls[1].substringAfter("data=").substringBefore("&")
            val decoded = Protocol.decodeHexXor(dataParam, keys[1])
            assertEquals(payload, decoded)
        } finally {
            server.close()
        }
    }

    @Test
    fun sendConfigFallsBackToPlainRequest() {
        var plainPayload: String? = null
        val server = MiniHttpServer { path ->
            when {
                path.startsWith("/http-read.json") -> "{}"
                path.startsWith("/http-config.json") -> {
                    val q = path.substringAfter("?")
                    if (q.startsWith("encrypted=1")) {
                        "BAD REQUEST"
                    } else {
                        val parts = q.split("&").associate { p ->
                            val i = p.indexOf('=')
                            p.substring(0, i) to URLDecoder.decode(p.substring(i + 1), "UTF-8")
                        }
                        plainPayload = "${parts["NTW_MODE"]}|${parts["SSID"]}|${parts["PASSWORD"]}|${parts["ENCRYPT_KEY"]}"
                        "SUCCESS"
                    }
                }
                else -> "?"
            }
        }
        try {
            val base = "http://127.0.0.1:${server.port}"
            val payload = Pairing.buildConfigPayload("Mon Wifi", "mot de passe", "abcdefghijklmnop")
            val res = Pairing.sendConfig(listOf(base), payload, Pairing.bootstrapKeys("WIFIWASHMACHINE-abcd"), timeoutMs = 2000)
            assertTrue(res.ok)
            assertTrue(res.accepted)
            assertEquals("plain", res.mode)
            assertEquals("3|Mon Wifi|mot de passe|abcdefghijklmnop", plainPayload)
        } finally {
            server.close()
        }
    }

    @Test
    fun sendConfigLogsEachStep() {
        val logs = ArrayList<String>()
        val server = MiniHttpServer { path ->
            when {
                path.startsWith("/http-read.json") -> "{}"
                path.startsWith("/http-config.json") -> "BAD REQUEST"
                else -> "?"
            }
        }
        try {
            val base = "http://127.0.0.1:${server.port}"
            val res = Pairing.sendConfig(listOf(base), "NTW_MODE=3&SSID=M", listOf("aaaaaaaaaaaaaaaa"), timeoutMs = 2000, log = { logs.add(it) })
            assertFalse(res.ok)
            assertTrue(logs.any { it.contains("http-read.json") && it.contains("réponse OK") })
            assertTrue(logs.any { it.contains("chiffré (clé n°1)") && it.contains("BAD REQUEST") })
            assertTrue(logs.any { it.contains("en clair") && it.contains("BAD REQUEST") })
        } finally {
            server.close()
        }
    }

    @Test
    fun sendConfigReportsNoResponseWhenHostSilent() {
        val res = Pairing.sendConfig(listOf("http://127.0.0.1:1"), "x", listOf("abc"), timeoutMs = 300)
        assertFalse(res.ok)
        assertTrue(res.message.contains("Aucune réponse"))
    }

    @Test
    fun lanScannerProbeFindsFakeMachine() {
        val key = "testkey123456789"
        val json = "{\"statusLavatrice\":{\"MachMd\":\"1\",\"Pr\":\"1\",\"PrCode\":\"65\",\"PrStr\":\"Cottons\"}}"
        val encrypted = PairingTestSupport.encrypt(json, key)
        val server = MiniHttpServer { path ->
            if (path.startsWith("/http-read.json")) encrypted else "?"
        }
        try {
            val found = LanScanner.probeHost("127.0.0.1", server.port, key, 1500)
            assertTrue(found != null)
            assertEquals("ready", found!!.status.state)
            assertEquals("Coton (1)", found.status.programLabel)
            // Mauvaise clé : la machine n'est pas reconnue
            val notFound = LanScanner.probeHost("127.0.0.1", server.port, "zzzzzzzzzzzzzzzz", 800)
            assertEquals(null, notFound)
        } finally {
            server.close()
        }
    }
}

object PairingTestSupport {
    fun encrypt(plain: String, key: String): String {
        val data = plain.toByteArray(Charsets.UTF_8)
        val kb = key.toByteArray(Charsets.UTF_8)
        val out = ByteArray(data.size) { i -> (data[i].toInt() xor kb[i % kb.size].toInt()).toByte() }
        return out.joinToString("") { String.format("%02X", it.toInt() and 0xFF) }
    }
}
