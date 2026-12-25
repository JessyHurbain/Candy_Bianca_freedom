package com.candybianca.app

import org.json.JSONArray
import org.json.JSONObject

class BackupException(message: String) : Exception(message)

/**
 * Sauvegarde et restauration des réglages et de l'historique dans un fichier JSON.
 * Le verrou de l'application (activation et code haché) n'est jamais sauvegardé.
 */
object Backup {
    const val VERSION = 1
    const val FILE_PREFIX = "candy-bianca-sauvegarde"

    data class Settings(
        val ip: String = "",
        val port: Int = 80,
        /** Clé machine ; null = non incluse dans le fichier (la clé actuelle est conservée à la restauration). */
        val key: String? = null,
        val remtimeUnit: String = "seconds",
        val monitorEnabled: Boolean = true,
        val quietEnabled: Boolean = true,
        val quietStartMinutes: Int = QuietHours.DEFAULT_START_MINUTES,
        val quietEndMinutes: Int = QuietHours.DEFAULT_END_MINUTES,
        val cyclesSinceMaintenance: Int = 0,
        val lastLaunch: String? = null,
        val lastFinishedFields: String? = null,
        /** Favoris personnalisés (JSON) ; null = non inclus, les favoris actuels sont conservés. */
        val favoritesJson: String? = null,
    )

    data class Data(
        val settings: Settings,
        val cycles: List<CycleRecord>,
    )

    fun encode(settings: Settings, cycles: List<CycleRecord>, createdAt: Long = System.currentTimeMillis()): String {
        val s = JSONObject().apply {
            put("ip", settings.ip)
            put("port", settings.port)
            settings.key?.takeIf { it.isNotBlank() }?.let { put("key", it) }
            put("remtimeUnit", settings.remtimeUnit)
            put("monitorEnabled", settings.monitorEnabled)
            put("quietEnabled", settings.quietEnabled)
            put("quietStartMinutes", settings.quietStartMinutes)
            put("quietEndMinutes", settings.quietEndMinutes)
            put("cyclesSinceMaintenance", settings.cyclesSinceMaintenance)
            settings.lastLaunch?.let { put("lastLaunch", it) }
            settings.lastFinishedFields?.let { put("lastFinishedFields", it) }
            settings.favoritesJson?.let { put("favorites", it) }
        }
        val arr = JSONArray()
        for (c in cycles) {
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("program", c.program)
                if (c.temperatureC != null) put("temp", c.temperatureC)
                if (c.spinRpm != null) put("spin", c.spinRpm)
                put("started", c.startedAt)
                c.endedAt?.let { put("ended", it) }
                put("state", c.endState)
                c.errorCode?.let { put("err", it) }
                c.errorLabel?.let { put("errLabel", it) }
            })
        }
        return JSONObject().apply {
            put("app", "Candy Bianca")
            put("version", VERSION)
            put("createdAt", createdAt)
            put("settings", s)
            put("cycles", arr)
        }.toString(2)
    }

    fun decode(json: String): Data {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            throw BackupException("Fichier illisible : ce n'est pas une sauvegarde Candy Bianca.")
        }
        val version = root.optInt("version", -1)
        if (version != VERSION) throw BackupException("Version de sauvegarde non reconnue (version $version).")
        val s = root.optJSONObject("settings")
            ?: throw BackupException("Sauvegarde incomplète : réglages absents.")
        val port = s.optInt("port", 80).let { if (it in 1..65535) it else 80 }
        val unit = if (s.optString("remtimeUnit", "seconds") == "minutes") "minutes" else "seconds"
        val settings = Settings(
            ip = s.optString("ip", "").trim(),
            port = port,
            key = optStringOrNull(s, "key")?.trim()?.takeIf { it.length == 16 },
            remtimeUnit = unit,
            monitorEnabled = s.optBoolean("monitorEnabled", true),
            quietEnabled = s.optBoolean("quietEnabled", true),
            quietStartMinutes = s.optInt("quietStartMinutes", QuietHours.DEFAULT_START_MINUTES).coerceIn(0, 1439),
            quietEndMinutes = s.optInt("quietEndMinutes", QuietHours.DEFAULT_END_MINUTES).coerceIn(0, 1439),
            cyclesSinceMaintenance = s.optInt("cyclesSinceMaintenance", 0).coerceAtLeast(0),
            lastLaunch = optStringOrNull(s, "lastLaunch"),
            lastFinishedFields = optStringOrNull(s, "lastFinishedFields"),
            favoritesJson = optStringOrNull(s, "favorites"),
        )
        val cycles = ArrayList<CycleRecord>()
        val arr = root.optJSONArray("cycles") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val program = o.optString("program", "").trim()
            val started = o.optLong("started", 0L)
            if (program.isEmpty() || started <= 0L) continue
            val ended = if (o.has("ended") && !o.isNull("ended")) o.optLong("ended") else null
            var endState = o.optString("state", "finished")
            // Un cycle encore ouvert dans la sauvegarde n'est pas repris : il est importé comme interrompu.
            if (ended == null) endState = "interrupted"
            val id = o.optLong("id", 0L).let { if (it > 0L) it else (i + 1).toLong() }
            cycles.add(
                CycleRecord(
                    id = id,
                    program = program,
                    temperatureC = if (o.has("temp") && !o.isNull("temp")) o.optInt("temp") else null,
                    spinRpm = if (o.has("spin") && !o.isNull("spin")) o.optInt("spin") else null,
                    startedAt = started,
                    endedAt = ended ?: started,
                    endState = endState,
                    errorCode = optStringOrNull(o, "err"),
                    errorLabel = optStringOrNull(o, "errLabel"),
                )
            )
        }
        return Data(settings, cycles)
    }

    private fun optStringOrNull(o: JSONObject, key: String): String? =
        if (o.has(key) && !o.isNull(key)) o.optString(key, "").takeIf { it.isNotEmpty() } else null
}
