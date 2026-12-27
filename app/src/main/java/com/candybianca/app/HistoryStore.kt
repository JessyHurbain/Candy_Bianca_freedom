package com.candybianca.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CycleRecord(
    val id: Long,
    val program: String,
    val temperatureC: Int?,
    val spinRpm: Int?,
    val startedAt: Long,
    val endedAt: Long?,
    val endState: String,
    val errorCode: String? = null,
    val errorLabel: String? = null,
) {
    val endStateLabel: String
        get() = when (endState) {
            "finished" -> "Terminé"
            "error" -> "Erreur"
            "interrupted" -> "Interrompu"
            else -> "En cours"
        }

    val durationSeconds: Long?
        get() = endedAt?.let { maxOf(0L, (it - startedAt) / 1000L) }
}

/** Historique local des cycles (stocké en JSON dans les préférences). */
class HistoryStore(context: Context) {
    private val sp = context.getSharedPreferences("candy_history", Context.MODE_PRIVATE)
    private val appContext = context.applicationContext
    private val cycles = ArrayList<CycleRecord>()
    private var loadedRaw: String? = null
    private var sortedCache: List<CycleRecord>? = null

    init {
        load()
    }

    private fun load() {
        val raw = sp.getString("cycles", "[]") ?: "[]"
        // Le JSON n'est relu que s'il a changé (application et service partagent le même fichier).
        if (raw == loadedRaw) return
        loadedRaw = raw
        sortedCache = null
        cycles.clear()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                cycles.add(
                    CycleRecord(
                        id = o.optLong("id"),
                        program = o.optString("program"),
                        temperatureC = if (o.has("temp") && !o.isNull("temp")) o.optInt("temp") else null,
                        spinRpm = if (o.has("spin") && !o.isNull("spin")) o.optInt("spin") else null,
                        startedAt = o.optLong("started"),
                        endedAt = if (o.has("ended") && !o.isNull("ended")) o.optLong("ended") else null,
                        endState = o.optString("state", "running"),
                        errorCode = if (o.has("err") && !o.isNull("err")) o.optString("err") else null,
                        errorLabel = if (o.has("errLabel") && !o.isNull("errLabel")) o.optString("errLabel") else null,
                    )
                )
            }
        } catch (_: Exception) {
            cycles.clear()
        }
    }

    private fun save() {
        val arr = JSONArray()
        for (c in cycles) {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("program", c.program)
            if (c.temperatureC != null) o.put("temp", c.temperatureC)
            if (c.spinRpm != null) o.put("spin", c.spinRpm)
            o.put("started", c.startedAt)
            if (c.endedAt != null) o.put("ended", c.endedAt)
            o.put("state", c.endState)
            if (c.errorCode != null) o.put("err", c.errorCode)
            if (c.errorLabel != null) o.put("errLabel", c.errorLabel)
            arr.put(o)
        }
        val raw = arr.toString()
        sp.edit().putString("cycles", raw).apply()
        loadedRaw = raw
        sortedCache = null
    }

    private fun activeIndex(): Int = cycles.indexOfFirst { it.endedAt == null }

    /**
     * Met à jour le cycle en cours selon l'état de la machine (même logique que la version web).
     * Relit le fichier partagé sous verrou : l'application et le service de surveillance
     * enregistrent dans le même historique.
     */
    fun update(status: MachineStatus, now: Long = System.currentTimeMillis()) {
        if (!status.online) return
        synchronized(LOCK) {
            load()
            val idx = activeIndex()
            if (idx < 0) {
                if (status.state == "running") {
                    val id = (cycles.maxOfOrNull { it.id } ?: 0L) + 1L
                    cycles.add(
                        CycleRecord(
                            id = id,
                            program = status.programLabel ?: "—",
                            temperatureC = status.temperatureC,
                            spinRpm = status.spinRpm,
                            startedAt = now,
                            endedAt = null,
                            endState = "running",
                        )
                    )
                    save()
                }
                return
            }
            val active = cycles[idx]
            var updated = active
            if (status.errorCode != null && active.errorCode != status.errorCode) {
                updated = updated.copy(errorCode = status.errorCode, errorLabel = status.errorLabel)
            }
            when (status.state) {
                "finished" -> updated = updated.copy(endedAt = now, endState = "finished")
                "error" -> updated = updated.copy(endedAt = now, endState = "error")
                "ready", "off" -> updated = updated.copy(endedAt = now, endState = "interrupted")
            }
            if (updated != active) {
                cycles[idx] = updated
                save()
                if (status.state == "finished" && active.endedAt == null) {
                    // Un cycle terminé de plus pour le compteur d'entretien (filtre, auto-nettoyage).
                    val prefs = Prefs(appContext)
                    prefs.cyclesSinceMaintenance = Maintenance.nextCount(prefs.cyclesSinceMaintenance)
                }
            }
        }
    }

    /** Cycles du plus récent au plus ancien. */
    fun all(): List<CycleRecord> = synchronized(LOCK) {
        load()
        sortedCache ?: cycles.sortedByDescending { it.startedAt }.also { sortedCache = it }
    }

    fun latest(): CycleRecord? = all().firstOrNull()

    fun clear() {
        synchronized(LOCK) {
            cycles.clear()
            save()
        }
    }

    /** Remplace tout l'historique (restauration d'une sauvegarde). */
    fun replaceAll(newCycles: List<CycleRecord>) {
        synchronized(LOCK) {
            load()
            cycles.clear()
            cycles.addAll(newCycles)
            save()
        }
    }

    companion object {
        /** Verrou commun à toutes les instances (activité et service). */
        private val LOCK = Any()
    }
}
