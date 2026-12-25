package com.candybianca.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Client HTTP local Simply-Fi (aucun serveur : le téléphone parle directement à la machine). */
class MachineClient(
    private val ip: String,
    private val port: Int,
    private val key: String,
    private val timeoutMs: Int = 4000,
) {
    data class ReadResult(
        val rawJson: String,
        val encoding: String,
        val fields: Map<String, String>,
        val latencyMs: Long,
        val rawWire: String,
    )

    private fun hostPart(): String {
        val clean = ip.trim()
        return if (clean.contains(":") && !clean.startsWith("[")) "[$clean]" else clean
    }

    private fun baseUrl(): String {
        val host = hostPart()
        return if (port == 80) "http://$host" else "http://$host:$port"
    }

    fun readUrl(): String {
        val suffix = if (key.isNotEmpty()) "?encrypted=1" else ""
        return baseUrl() + "/http-read.json" + suffix
    }

    private fun httpGet(url: String): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                instanceFollowRedirects = false
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to body
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("Délai dépassé (${timeoutMs / 1000} s) : la machine $ip ne répond pas.")
        } catch (e: IOException) {
            throw IOException("Machine injoignable à l'adresse $ip : ${e.message ?: "erreur réseau"}")
        } finally {
            conn?.disconnect()
        }
    }

    fun read(): ReadResult {
        val started = System.currentTimeMillis()
        val (code, text) = httpGet(readUrl())
        val latency = System.currentTimeMillis() - started
        if (code != 200) throw IOException("Réponse HTTP $code de la machine (http-read.json).")
        val (json, encoding) = Protocol.decodeReadPayload(text, key.ifEmpty { null })
        val fields = Protocol.extractFields(json)
        return ReadResult(json, encoding, fields, latency, text)
    }

    /** Envoie une trame de commande. Lève IOException / ProtocolException si la machine refuse. */
    fun write(payload: String) {
        val url = if (key.isNotEmpty()) {
            val hex = Protocol.encodeHexXor(payload, key)
            baseUrl() + "/http-write.json?encrypted=1&data=" + URLEncoder.encode(hex, "UTF-8")
        } else {
            val encoded = payload.split("&").joinToString("&") { part ->
                val i = part.indexOf('=')
                if (i < 0) part
                else part.substring(0, i) + "=" + URLEncoder.encode(part.substring(i + 1), "UTF-8")
            }
            baseUrl() + "/http-write.json?encrypted=0&" + encoded
        }
        val (code, text) = httpGet(url)
        if (code != 200) throw IOException("Commande refusée : réponse HTTP $code (http-write.json).")
        checkWriteAck(text)
    }

    private fun checkWriteAck(text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        val json = try {
            Protocol.decodeReadPayload(body, key.ifEmpty { null }).first
        } catch (_: Exception) {
            return
        }
        val ack = try {
            JSONObject(json).opt("response")
        } catch (_: Exception) {
            null
        }
        if (ack != null) {
            val ackText = ack.toString().trim()
            if (ackText.lowercase(Locale.ROOT) != "success") {
                throw ProtocolException("Commande refusée par la machine : $ackText.")
            }
        }
    }
}
