package com.candybianca.app

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.Random
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class ConfigAttemptResult(
    val ok: Boolean,
    val accepted: Boolean,
    val mode: String? = null,
    val keyIndex: Int? = null,
    val attempts: List<String> = emptyList(),
    val message: String,
)

/** Protocole d'appairage Wi-Fi Simply-Fi (identique à app/provisioning.py de la version web). */
object Pairing {
    const val MACHINE_AP_PREFIX = "WIFIWASHMACHINE"
    val AP_HOSTS = listOf("192.168.0.1", "192.168.4.1")
    private const val CONFIG_PATH = "/http-config.json"
    private const val PROBE_PATH = "/http-read.json"
    private const val KEY_ALPHABET = "abcdefghijklmn"
    private const val DEFAULT_SECURITY_MODE = "3"

    /** Nouvelle clé machine de 16 caractères (lettres a à n, comme l'application Simply-Fi). */
    fun generateDeviceKey(random: Random = SecureRandom()): String {
        val sb = StringBuilder(16)
        repeat(16) { sb.append(KEY_ALPHABET[random.nextInt(KEY_ALPHABET.length)]) }
        return sb.toString()
    }

    fun isMachineAp(ssid: String?): Boolean =
        (ssid ?: "").trim().uppercase(Locale.ROOT).startsWith(MACHINE_AP_PREFIX)

    /** Clés d'amorçage candidates déduites du SSID de la machine (16 caractères chacune). */
    fun bootstrapKeys(ssid: String): List<String> {
        val clean = ssid.trim()
        val cleaned = clean.replace(Regex("[^A-Za-z0-9]"), "")
        val keys = ArrayList<String>()
        for (part in listOf(clean.takeLast(8), clean.take(8), cleaned.takeLast(8), cleaned.take(8))) {
            val key = part + part
            if (part.length == 8 && key !in keys) keys.add(key)
        }
        return keys
    }

    /** Charge utile texte attendue par http-config.json. */
    fun buildConfigPayload(
        homeSsid: String,
        homePassword: String,
        encryptKey: String,
        securityMode: String = DEFAULT_SECURITY_MODE,
    ): String = "NTW_MODE=$securityMode&SSID=$homeSsid&PASSWORD=$homePassword&ENCRYPT_KEY=$encryptKey"

    private fun encodeValue(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun plainQuery(payload: String): String {
        val sb = StringBuilder("encrypted=0")
        for (part in payload.split("&")) {
            val i = part.indexOf('=')
            if (i >= 0) sb.append('&').append(part.substring(0, i)).append('=').append(encodeValue(part.substring(i + 1)))
        }
        return sb.toString()
    }

    // Certificat auto-signé possible sur le point d'accès de la machine : confiance limitée aux
    // connexions d'appairage (on ne touche pas aux réglages globaux du processus).
    private val trustAllContext: SSLContext by lazy {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        SSLContext.getInstance("TLS").apply { init(null, trustAll, SecureRandom()) }
    }

    private fun httpGet(url: String, timeoutMs: Int): Pair<Int, String>? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                instanceFollowRedirects = false
                if (this is HttpsURLConnection) {
                    sslSocketFactory = trustAllContext.socketFactory
                    hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.trim() ?: ""
            code to body
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Envoie la configuration Wi-Fi à la machine connectée en mode appairage.
     * Essaie chaque hôte (http puis https), chiffré avec chaque clé d'amorçage, puis en clair.
     */
    fun sendConfig(
        hosts: List<String>,
        payload: String,
        keys: List<String>,
        timeoutMs: Int = 4000,
        log: (String) -> Unit = {},
    ): ConfigAttemptResult {
        val attempts = ArrayList<String>()
        val probeTimeout = minOf(1500, timeoutMs)
        log("Envoi : hôtes testés ${hosts.joinToString(", ")}, ${keys.size} clé(s) d'amorçage, délai ${timeoutMs} ms")

        val transports = ArrayList<String>()
        for (host in hosts) {
            val raw = host.trim().trimEnd('/')
            if (raw.isEmpty()) continue
            val bases = if (raw.startsWith("http://") || raw.startsWith("https://")) {
                listOf(raw)
            } else {
                listOf("http://$raw", "https://$raw")
            }
            for (base in bases) {
                val started = System.currentTimeMillis()
                if (httpGet(base + PROBE_PATH, probeTimeout) != null) {
                    transports.add(base)
                    log("Test $base$PROBE_PATH : réponse OK (${System.currentTimeMillis() - started} ms)")
                } else {
                    attempts.add("$base : aucune réponse")
                    log("Test $base$PROBE_PATH : aucune réponse (${System.currentTimeMillis() - started} ms)")
                }
            }
        }
        if (transports.isEmpty()) {
            return ConfigAttemptResult(
                ok = false, accepted = false, attempts = attempts,
                message = "Aucune réponse de la machine. Vérifiez que le mode appairage est actif (un réseau WIFIWASHMACHINE-xxxx doit apparaître).",
            )
        }

        var refusedOnly = false
        for (base in transports) {
            // 1) Requête chiffrée avec chaque clé d'amorçage candidate
            for ((index, key) in keys.withIndex()) {
                val url = "$base$CONFIG_PATH?encrypted=1&data=" + Protocol.encodeHexXor(payload, key)
                val started = System.currentTimeMillis()
                val out = httpGet(url, timeoutMs)
                val elapsed = System.currentTimeMillis() - started
                val label = "$base chiffré (clé n°${index + 1})"
                if (out == null) {
                    attempts.add("$label : pas de réponse")
                    log("Envoi $label : pas de réponse ($elapsed ms)")
                    continue
                }
                val (status, body) = out
                attempts.add("$label : HTTP $status ${body.take(100)}")
                log("Envoi $label : HTTP $status, réponse « ${body.take(160)} » ($elapsed ms)")
                val upper = body.uppercase(Locale.ROOT)
                if (upper.contains("BAD REQUEST")) {
                    refusedOnly = true
                    continue
                }
                return configResult(true, upper.contains("SUCCESS"), "hex+xor", index, attempts)
            }

            // 2) Requête en clair
            val started = System.currentTimeMillis()
            val out = httpGet("$base$CONFIG_PATH?" + plainQuery(payload), timeoutMs)
            if (out == null) {
                attempts.add("$base en clair : pas de réponse")
                log("Envoi $base en clair : pas de réponse (${System.currentTimeMillis() - started} ms)")
                continue
            }
            val (status, body) = out
            attempts.add("$base en clair : HTTP $status ${body.take(100)}")
            log("Envoi $base en clair : HTTP $status, réponse « ${body.take(160)} » (${System.currentTimeMillis() - started} ms)")
            val upper = body.uppercase(Locale.ROOT)
            if (upper.contains("BAD REQUEST")) {
                refusedOnly = true
                continue
            }
            return configResult(true, upper.contains("SUCCESS"), "plain", null, attempts)
        }
        log("Aucun hôte n'a accepté la configuration")

        return ConfigAttemptResult(
            ok = false, accepted = false, attempts = attempts,
            message = if (refusedOnly) {
                "La machine a refusé la configuration (« BAD REQUEST »). Vérifiez le nom du réseau maison (2,4 GHz) et le mot de passe."
            } else {
                "La machine n'a pas répondu à la configuration."
            },
        )
    }

    private fun configResult(
        ok: Boolean,
        accepted: Boolean,
        mode: String?,
        keyIndex: Int?,
        attempts: List<String>,
    ): ConfigAttemptResult = ConfigAttemptResult(
        ok = ok,
        accepted = accepted,
        mode = mode,
        keyIndex = keyIndex,
        attempts = attempts,
        message = if (accepted) "Configuration acceptée par la machine."
        else "La machine a répondu ; vérifiez la connexion après reconnexion.",
    )
}
