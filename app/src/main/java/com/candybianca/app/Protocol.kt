package com.candybianca.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

class ProtocolException(message: String) : Exception(message)

data class MachineStatus(
    val online: Boolean = false,
    val state: String = "unknown",
    val stateLabel: String = "Inconnu",
    val machMd: String? = null,
    val phaseCode: String? = null,
    val phaseLabel: String? = null,
    val programLabel: String? = null,
    val temperatureC: Int? = null,
    val spinRpm: Int? = null,
    val remainingSeconds: Int? = null,
    val progressPercent: Float? = null,
    val remoteControlActive: Boolean? = null,
    val errorCode: String? = null,
    val errorLabel: String? = null,
    val soilLevel: Int? = null,
    val delayMinutesHint: Int? = null,
    val latencyMs: Long? = null,
    val rawJson: String? = null,
    val encoding: String? = null,
    val rawFields: Map<String, String> = emptyMap(),
    val commError: String? = null,
    val polledAt: Long = System.currentTimeMillis(),
) {
    val isActiveState: Boolean
        get() = state in Protocol.ACTIVE_STATES
}

/** Protocole local Candy Simply-Fi (Bianca) : décodage, mapping et trames. */
object Protocol {

    val ACTIVE_STATES = setOf("running", "paused", "delayed", "delay_selection")

    val STATE_LABELS = mapOf(
        "unknown" to "Inconnu",
        "off" to "Arrêtée",
        "ready" to "Prête",
        "running" to "En cours",
        "paused" to "Pause",
        "delay_selection" to "Départ différé (réglage)",
        "delayed" to "Départ différé",
        "error" to "Erreur",
        "finished" to "Terminé",
    )

    private val MACH_MD_STATES = mapOf(
        "0" to "off",
        "1" to "ready",
        "2" to "running",
        "3" to "paused",
        "4" to "delay_selection",
        "5" to "delayed",
        "6" to "error",
        "7" to "finished",
    )

    val PHASE_LABELS = mapOf(
        "0" to "Aucune",
        "1" to "Prélavage",
        "2" to "Lavage",
        "3" to "Rinçage",
        "4" to "Rinçage final",
        "5" to "Fin",
        "6" to "Séchage",
        "7" to "Erreur",
        "9" to "Pause nuit",
        "255" to "Sans objet",
    )

    val ERROR_CODES = mapOf(
        "1" to "Défaut moteur / tachymètre",
        "2" to "Défaut de vidange (pompe)",
        "3" to "Défaut de chauffage",
        "4" to "Défaut de remplissage (arrivée d'eau)",
        "5" to "Défaut aquastop / fuite d'eau",
        "6" to "Défaut de communication",
        "7" to "Défaut de moteur",
        "8" to "Défaut de niveau d'eau",
        "9" to "Défaut de verrouillage de porte",
    )

    const val COMMAND_MESSAGES_START = "Commande de démarrage envoyée."
    const val COMMAND_MESSAGES_PAUSE = "Commande de pause envoyée."
    const val COMMAND_MESSAGES_STOP = "Commande d'arrêt envoyée."

    private val WRAPPER_KEYS = listOf("statuslavatrice", "statusread", "status")
    private val REMOTE_FIELDS = listOf("remotectrvalid", "wifistatus")
    private val WHITESPACE = Regex("\\s+")
    private val HEX_ONLY = Regex("[0-9A-Fa-f]+")
    private val SAFE_VALUE = Regex("^[A-Za-z0-9_.\\-]+$")
    private val SAFE_PROGRAM_NAME = Regex("^[A-Za-z0-9 _'()./-]{1,96}$")
    private const val MAX_WIRE_CHARS = 65536
    private const val REMTIME_SENTINEL = 60000
    private const val TEMP_UNKNOWN = 255
    private const val SPIN_UNKNOWN = 255

    // ------------------------------------------------------------ encodage

    fun xorBytes(data: ByteArray, key: String): ByteArray {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        if (keyBytes.isEmpty()) throw ProtocolException("Clé XOR vide.")
        return ByteArray(data.size) { i -> (data[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte() }
    }

    fun encodeHexXor(plaintext: String, key: String): String {
        val out = xorBytes(plaintext.toByteArray(Charsets.UTF_8), key)
        val sb = StringBuilder(out.size * 2)
        for (b in out) sb.append(String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF))
        return sb.toString()
    }

    fun decodeHexXor(hexText: String, key: String): String {
        val cleaned = WHITESPACE.replace(hexText, "")
        if (cleaned.isEmpty() || cleaned.length % 2 != 0 || !HEX_ONLY.matches(cleaned)) {
            throw ProtocolException("Réponse non hexadécimale.")
        }
        val data = xorBytes(hexToBytes(cleaned), key)
        return String(data, Charsets.UTF_8)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    /** Décode http-read.json : renvoie (texte JSON, mode parmi plain / hex / hex+xor). */
    fun decodeReadPayload(wireText: String?, key: String?): Pair<String, String> {
        if (wireText == null) throw ProtocolException("Réponse vide.")
        val text = wireText.trim()
        if (text.isEmpty()) throw ProtocolException("Réponse vide.")
        if (text.length > MAX_WIRE_CHARS) throw ProtocolException("Réponse trop volumineuse.")

        if (text.startsWith("{")) return text to "plain"

        val cleaned = WHITESPACE.replace(text, "")
        if (cleaned.isEmpty() || cleaned.length % 2 != 0 || !HEX_ONLY.matches(cleaned)) {
            throw ProtocolException("Réponse ni JSON ni hexadécimale.")
        }

        // Hexadécimal sans XOR
        val raw = hexToBytes(cleaned)
        val plain = String(raw, Charsets.UTF_8).trimStart()
        if (plain.startsWith("{")) return plain to "hex"

        // Hexadécimal + XOR
        if (key.isNullOrEmpty()) throw ProtocolException("Réponse chiffrée (hex + XOR) : renseignez la clé CANDY_KEY.")
        val decrypted = decodeHexXor(cleaned, key).trim()
        if (!decrypted.startsWith("{")) throw ProtocolException("Décodage impossible : clé CANDY_KEY incorrecte ?")
        return decrypted to "hex+xor"
    }

    // ------------------------------------------------------------- mapping

    private fun asInt(value: Any?): Int? {
        if (value == null) return null
        val text = value.toString().trim()
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { return it }
        text.toDoubleOrNull()?.let { d -> return if (d == Math.floor(d)) d.toInt() else null }
        return null
    }

    private fun asBool(value: String?): Boolean? {
        if (value == null) return null
        return when (value.trim().lowercase(Locale.ROOT)) {
            "1", "true", "yes", "on" -> true
            "0", "false", "no", "off" -> false
            else -> null
        }
    }

    /** Aplatit la réponse Simply-Fi : enlève le conteneur et garde les scalaires en texte. */
    fun extractFields(jsonText: String): Map<String, String> {
        var current: JSONObject = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw ProtocolException("Réponse JSON invalide.")
        }
        for (step in 0 until 3) {
            val keys = current.keys()
            val lowered = HashMap<String, String>()
            while (keys.hasNext()) {
                val k = keys.next()
                lowered[k.lowercase(Locale.ROOT)] = k
            }
            var nested: JSONObject? = null
            for (wrapper in WRAPPER_KEYS) {
                val real = lowered[wrapper] ?: continue
                val v = current.opt(real)
                if (v is JSONObject) {
                    nested = v
                    break
                }
            }
            if (nested == null) break
            current = nested
        }
        val fields = LinkedHashMap<String, String>()
        val keys = current.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = current.opt(k) ?: continue
            when (v) {
                is JSONObject, is JSONArray -> continue
                else -> fields[k] = v.toString().trim()
            }
        }
        return fields
    }

    private fun pick(fields: Map<String, String>, vararg names: String): String? {
        val lowered = HashMap<String, String>()
        for ((k, v) in fields) lowered[k.lowercase(Locale.ROOT)] = v
        for (name in names) {
            val v = lowered[name.lowercase(Locale.ROOT)]
            if (!v.isNullOrEmpty()) return v
        }
        return null
    }

    fun errorLabel(code: String): String {
        val key = code.replace(Regex("^[Ee]"), "").trimStart('0').ifEmpty { "0" }
        return ERROR_CODES[key] ?: "Erreur $code"
    }

    fun normalizeError(value: String?): String? {
        if (value == null) return null
        val code = value.trim()
        if (code.isEmpty()) return null
        if (code.lowercase(Locale.ROOT) in setOf("0", "255", "none", "noerror", "no_error", "ok")) return null
        return code
    }

    /** Transforme les champs bruts Simply-Fi en statut normalisé. */
    fun normalizeStatus(fields: Map<String, String>, remtimeUnit: String = "seconds"): MachineStatus {
        val machMdRaw = pick(fields, "MachMd")
        val machMd = asInt(machMdRaw)?.toString()
        val state = if (machMd != null) MACH_MD_STATES[machMd] ?: "unknown" else "unknown"

        val prPhRaw = asInt(pick(fields, "PrPh"))
        val phaseCode = prPhRaw?.toString()
        val phaseLabel = phaseCode?.let { PHASE_LABELS[it] }

        val pr = pick(fields, "Pr")
        val prNm = pick(fields, "PrNm")
        val prCode = pick(fields, "PrCode")
        val prStr = pick(fields, "PrStr")
        val selector = prNm ?: pr
        val programCode = selector ?: prCode

        var program: Program? = Programs.findByPrStr(prStr) ?: Programs.findByPrCode(prCode)
        if (program == null && prStr.isNullOrEmpty()) program = Programs.findBySelector(selector)

        val programName: String? = when {
            program != null -> program.name
            !prStr.isNullOrEmpty() -> prStr
            else -> null
        }
        val programLabel: String? = when {
            programName != null && programCode != null && programCode != programName -> "$programName ($programCode)"
            programName != null -> programName
            programCode != null -> "Programme $programCode"
            else -> null
        }

        val tempRaw = asInt(pick(fields, "Temp"))
        val temperatureC = if (tempRaw != null && tempRaw in 0 until TEMP_UNKNOWN) tempRaw else null

        val spinRaw = asInt(pick(fields, "SpinSp"))
        val spinRpm = when {
            spinRaw == null || spinRaw < 0 || spinRaw == SPIN_UNKNOWN -> null
            spinRaw < 100 -> spinRaw * 100
            else -> spinRaw
        }

        val remRaw = asInt(pick(fields, "RemTime"))
        val remainingSeconds = when {
            remRaw == null || remRaw < 0 || remRaw == REMTIME_SENTINEL -> null
            remtimeUnit == "minutes" -> remRaw * 60
            else -> remRaw
        }

        val remoteRaw = pick(fields, "RemoteCtrValid") ?: pick(fields, "WiFiStatus")
        val remoteControlActive = asBool(remoteRaw)

        val errorCode = normalizeError(pick(fields, "Err"))
        val errorLabel = errorCode?.let { errorLabel(it) }

        val soil = asInt(pick(fields, "SLevTgt", "SLevel"))
            ?.takeIf { it in 1..3 }

        val delayRaw = asInt(pick(fields, "DelVal"))
        val delayHint = if (delayRaw != null && delayRaw > 0) delayRaw * 30 else null

        return MachineStatus(
            online = true,
            state = state,
            stateLabel = STATE_LABELS[state] ?: "Inconnu",
            machMd = machMd,
            phaseCode = phaseCode,
            phaseLabel = phaseLabel,
            programLabel = programLabel,
            temperatureC = temperatureC,
            spinRpm = spinRpm,
            remainingSeconds = remainingSeconds,
            remoteControlActive = remoteControlActive,
            errorCode = errorCode,
            errorLabel = errorLabel,
            soilLevel = soil,
            delayMinutesHint = delayHint,
            rawFields = fields,
        )
    }

    // ------------------------------------------------------------- trames

    private fun safeValue(value: String?): String? {
        val t = value?.trim() ?: return null
        return if (SAFE_VALUE.matches(t)) t else null
    }

    private fun safeProgramName(value: String?): String? {
        val t = value?.trim() ?: return null
        if (t.isEmpty() || !SAFE_PROGRAM_NAME.matches(t)) return null
        val upper = t.uppercase(Locale.ROOT)
        if (upper.contains("MAINTENANCE") || upper.contains("AUTOCLEAN") || upper.contains("TUMBLING")) return null
        return t
    }

    private const val START_TAIL =
        "OptMsk1=0&OptMsk2=0&Lang=1&Stm=0&Dry=0&ED=0&RecipeId=0&StartCheckUp=0&DispTestOn=1"

    private fun startFrame(
        prNm: String?,
        prCode: String?,
        prStr: String?,
        temperatureC: Int?,
        spinHundreds: Int?,
        soilLevel: Int?,
        delaySteps: Int?,
    ): String {
        val parts = ArrayList<String>()
        parts.add("Write=1")
        parts.add("StSt=1")
        parts.add("DelVl=${delaySteps ?: 0}")
        if (prNm != null) parts.add("PrNm=$prNm")
        if (prCode != null) parts.add("PrCode=$prCode")
        if (prStr != null) parts.add("PrStr=$prStr")
        if (temperatureC != null) parts.add("TmpTgt=$temperatureC")
        parts.add("SLevTgt=${soilLevel ?: 3}")
        if (spinHundreds != null) parts.add("SpdTgt=$spinHundreds")
        return parts.joinToString("&") + "&" + START_TAIL
    }

    /** Trame de démarrage complète pour un programme du catalogue (même format que l'appli Simply-Fi). */
    fun buildProgramStart(
        program: Program,
        temperatureC: Int? = null,
        spinRpm: Int? = null,
        soilLevel: Int? = null,
        delayMinutes: Int? = null,
    ): String {
        val selector = safeValue(program.selector)
            ?: throw ProtocolException("Ce programme n'a pas de sélecteur connu.")
        val code = safeValue(program.code)
            ?: throw ProtocolException("Ce programme n'a pas de code PrCode connu.")
        val appName = safeProgramName(program.appName)
            ?: throw ProtocolException("Le nom d'application du programme contient des caractères interdits.")
        if (temperatureC != null && temperatureC !in 0..90) throw ProtocolException("Température hors plage (0 à 90 °C).")
        var spinHundreds: Int? = null
        if (spinRpm != null) {
            if (spinRpm < 0 || spinRpm > 2000 || spinRpm % 100 != 0) {
                throw ProtocolException("Essorage invalide (multiple de 100 tr/min, entre 0 et 2000).")
            }
            spinHundreds = spinRpm / 100
        }
        if (soilLevel != null && soilLevel !in 1..3) throw ProtocolException("Niveau de salissure invalide (1 à 3).")
        var delaySteps: Int? = null
        if (delayMinutes != null) {
            if (delayMinutes < 0 || delayMinutes > 1410 || delayMinutes % 30 != 0) {
                throw ProtocolException("Départ différé invalide (multiple de 30 min, entre 0 et 23 h 30).")
            }
            delaySteps = delayMinutes / 30
        }
        return startFrame(selector, code, appName, temperatureC, spinHundreds, soilLevel, delaySteps)
    }

    /** Commandes start / pause / stop (format `Cle=valeur&Cle=valeur`). */
    fun buildCommand(action: String, raw: Map<String, String>): String {
        val fields = HashMap<String, String>()
        for ((k, v) in raw) fields[k.lowercase(Locale.ROOT)] = v.trim()
        fun get(name: String): String? = safeValue(fields[name.lowercase(Locale.ROOT)])
        fun getRaw(name: String): String? = fields[name.lowercase(Locale.ROOT)]

        val machMd = get("MachMd")
        val prNm = get("PrNm") ?: get("Pr")
        val prCode = get("PrCode")

        when (action) {
            "stop" -> {
                val parts = arrayListOf("Write=1", "StSt=0")
                if (prNm != null) parts.add("PrNm=$prNm")
                if (machMd == "5") parts.add("DelVl=0")
                return parts.joinToString("&")
            }
            "pause" -> {
                val parts = arrayListOf("Write=1", "StSt=2")
                if (prNm != null) parts.add("PrNm=$prNm")
                return parts.joinToString("&")
            }
            "start" -> {
                val selectorValue = prNm ?: get("Pr")
                val rawPrStr = getRaw("prstr")
                val byRaw = safeProgramName(rawPrStr)
                val byLookup = safeProgramName(
                    Programs.appNameFor(prStr = rawPrStr, prCode = prCode, selector = selectorValue)
                )
                val byCode = safeProgramName(Programs.appNameFor(prCode = prCode, selector = selectorValue))
                val prStr = byRaw ?: byLookup ?: byCode
                val tempRaw = asInt(getRaw("temp"))
                val temperatureC = if (tempRaw != null && tempRaw in 0 until TEMP_UNKNOWN) tempRaw else null
                val spin = asInt(getRaw("spinsp"))
                val spinHundreds: Int? = when {
                    spin == null || spin < 0 || spin == SPIN_UNKNOWN -> null
                    spin < 100 -> spin
                    else -> (spin / 100.0).roundToInt()
                }
                return startFrame(prNm, prCode, prStr, temperatureC, spinHundreds, null, null)
            }
            else -> throw ProtocolException("Action inconnue : $action")
        }
    }
}

// -------------------------------------------------------------- formats

fun formatHmMin(seconds: Number?): String {
    if (seconds == null || seconds.toLong() < 0) return "—"
    val sec = seconds.toLong()
    val totalMinutes = sec / 60
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (totalMinutes == 0L && sec > 0) "0:01" else String.format(Locale.ROOT, "%d:%02d", h, m)
}

fun formatDurationSpoken(seconds: Long?): String {
    if (seconds == null || seconds < 0) return "—"
    val s = seconds.toInt()
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return when {
        h > 0 -> "$h h ${String.format(Locale.ROOT, "%02d", m)}"
        m > 0 -> "$m min"
        else -> "$sec s"
    }
}

fun formatDelay(minutes: Int): String {
    if (minutes <= 0) return "Immédiat"
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0) "$h h" else "$h h ${String.format(Locale.ROOT, "%02d", m)}"
}

fun formatClock(epochMs: Long): String {
    val dt = java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault())
    return dt.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
}
