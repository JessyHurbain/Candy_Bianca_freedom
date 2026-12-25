package com.candybianca.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * Configuration partagée par QR code entre téléphones : réglages de la machine, de la surveillance
 * et favoris. L'historique et le verrou de l'application ne sont jamais inclus.
 * Format compact, préfixé, pour rester lisible et limité en taille.
 */
object QrConfig {
    const val PREFIX = "CANDYBIANCA1:"
    const val VERSION = 1

    fun encode(settings: Backup.Settings, favorites: List<Favorite>): String {
        val o = JSONObject().apply {
            put("v", VERSION)
            put("ip", settings.ip.trim())
            put("port", settings.port)
            settings.key?.trim()?.takeIf { it.length == 16 }?.let { put("k", it) }
            if (settings.remtimeUnit == "minutes") put("u", "m")
            put("mon", if (settings.monitorEnabled) 1 else 0)
            put("q", if (settings.quietEnabled) 1 else 0)
            put("qs", settings.quietStartMinutes)
            put("qe", settings.quietEndMinutes)
            put("m", settings.cyclesSinceMaintenance)
            val fav = JSONArray()
            for (f in favorites.take(Favorites.MAX)) {
                val a = JSONArray()
                a.put(f.programKey)
                a.put(f.temperatureC ?: JSONObject.NULL)
                a.put(f.spinRpm ?: JSONObject.NULL)
                fav.put(a)
            }
            put("fav", fav)
        }
        return PREFIX + o.toString()
    }

    /** Lit un contenu de QR code ; null si ce n'est pas une configuration Candy Bianca valide. */
    fun decode(text: String): Backup.Settings? {
        val raw = text.trim()
        if (!raw.startsWith(PREFIX)) return null
        val o = try {
            JSONObject(raw.substring(PREFIX.length))
        } catch (_: Exception) {
            return null
        }
        if (o.optInt("v", -1) != VERSION) return null
        val ip = o.optString("ip", "").trim()
        // Refusé : une IP vide effacerait les réglages actuels du téléphone.
        if (ip.isEmpty()) return null
        val port = o.optInt("port", 80).let { if (it in 1..65535) it else 80 }
        val key = if (o.has("k") && !o.isNull("k")) {
            o.optString("k", "").trim().takeIf { it.length == 16 }
        } else null

        val favorites = ArrayList<Favorite>()
        val favArray = o.optJSONArray("fav")
        if (favArray != null) {
            for (i in 0 until favArray.length()) {
                val a = favArray.optJSONArray(i) ?: continue
                val program = Programs.byKey(a.optString(0, "")) ?: continue
                val temp = if (!a.isNull(1)) a.optInt(1).takeIf { it in program.temperatures } else null
                val spin = if (!a.isNull(2)) {
                    val v = a.optInt(2)
                    if (v == 0 || v in program.spins) v else null
                } else null
                val fav = Favorites.make(program, temp, spin)
                if (favorites.none { Favorites.sameSettings(it, fav) } && favorites.size < Favorites.MAX) {
                    favorites.add(fav)
                }
            }
        }

        return Backup.Settings(
            ip = ip,
            port = port,
            key = key,
            remtimeUnit = if (o.optString("u", "s") == "m") "minutes" else "seconds",
            monitorEnabled = o.optInt("mon", 1) != 0,
            quietEnabled = o.optInt("q", 1) != 0,
            quietStartMinutes = o.optInt("qs", QuietHours.DEFAULT_START_MINUTES).coerceIn(0, 1439),
            quietEndMinutes = o.optInt("qe", QuietHours.DEFAULT_END_MINUTES).coerceIn(0, 1439),
            cyclesSinceMaintenance = o.optInt("m", 0).coerceAtLeast(0),
            lastLaunch = null,
            lastFinishedFields = null,
            favoritesJson = Favorites.encode(favorites),
        )
    }
}
