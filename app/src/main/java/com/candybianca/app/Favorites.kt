package com.candybianca.app

import org.json.JSONArray
import org.json.JSONObject

/** Favoris personnalisables : programme + température + essorage, stockés en JSON dans les préférences. */
object Favorites {
    const val MAX = 6

    fun defaults(): List<Favorite> = Programs.FAVORITES

    /** Favoris enregistrés ; les favoris par défaut servent si rien n'est personnalisé ou si le JSON est illisible. */
    fun load(raw: String?): List<Favorite> {
        if (raw.isNullOrBlank()) return defaults()
        return parse(raw) ?: defaults()
    }

    /** Lit une liste de favoris ; ignore les entrées invalides, les doublons et le surplus au-delà de [MAX]. */
    fun parse(raw: String): List<Favorite>? {
        val arr = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return null
        }
        val out = ArrayList<Favorite>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val program = Programs.byKey(o.optString("program", "")) ?: continue
            val temp = if (o.has("temp") && !o.isNull("temp")) {
                o.optInt("temp").takeIf { it in program.temperatures }
            } else null
            val spin = if (o.has("spin") && !o.isNull("spin")) {
                val v = o.optInt("spin")
                if (v == 0 || v in program.spins) v else null
            } else null
            val fav = make(program, temp, spin)
            if (out.none { sameSettings(it, fav) } && out.size < MAX) out.add(fav)
        }
        return out
    }

    fun encode(list: List<Favorite>): String {
        val arr = JSONArray()
        for (f in list) {
            arr.put(JSONObject().apply {
                put("program", f.programKey)
                if (f.temperatureC != null) put("temp", f.temperatureC)
                if (f.spinRpm != null) put("spin", f.spinRpm)
            })
        }
        return arr.toString()
    }

    fun label(program: Program, temperatureC: Int?, spinRpm: Int?): String {
        val sb = StringBuilder(program.name)
        if (temperatureC != null) sb.append(" ").append(temperatureC).append("°")
        if (spinRpm == 0) sb.append(" sans essorage")
        return sb.toString()
    }

    fun make(program: Program, temperatureC: Int?, spinRpm: Int?): Favorite =
        Favorite(program.key, label(program, temperatureC, spinRpm), temperatureC, spinRpm)

    fun sameSettings(a: Favorite, b: Favorite): Boolean =
        a.programKey == b.programKey && a.temperatureC == b.temperatureC && a.spinRpm == b.spinRpm

    /** Ajoute un favori (6 maximum, pas de doublon de réglages). Renvoie null si refusé. */
    fun add(list: List<Favorite>, fav: Favorite): List<Favorite>? = when {
        list.size >= MAX -> null
        list.any { sameSettings(it, fav) } -> null
        else -> list + fav
    }

    /** Remplace un favori (refuse un doublon avec un autre favori). Renvoie null si refusé. */
    fun replaceAt(list: List<Favorite>, index: Int, fav: Favorite): List<Favorite>? {
        if (index !in list.indices) return null
        if (list.indices.any { it != index && sameSettings(list[it], fav) }) return null
        return list.toMutableList().also { it[index] = fav }
    }

    fun removeAt(list: List<Favorite>, index: Int): List<Favorite> =
        if (index in list.indices) list.toMutableList().also { it.removeAt(index) } else list
}
