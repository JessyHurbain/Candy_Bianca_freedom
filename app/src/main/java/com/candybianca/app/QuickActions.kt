package com.candybianca.app

import org.json.JSONObject
import java.util.Locale

/** Actions directes des notifications : Pause, Arrêter, Relancer le même cycle. */
object QuickActions {
    const val PAUSE = "pause"
    const val STOP = "stop"
    const val REPLAY = "replay"

    /** Actions de la notification permanente selon l'état de la machine. */
    fun ongoingCommands(online: Boolean, state: String): List<String> = when {
        !online -> emptyList()
        state == "running" -> listOf(PAUSE, STOP)
        state == "paused" || state == "delayed" -> listOf(STOP)
        else -> emptyList()
    }

    /** La notification de fin de cycle propose « Relancer le même cycle ». */
    fun replayOffered(alertKind: String): Boolean = alertKind == "finished"

    /**
     * Reconstruit la trame de démarrage du cycle terminé à partir des champs bruts enregistrés
     * à la fin du cycle (même programme, même température, même essorage).
     */
    fun replayPayload(finishedFieldsJson: String?): String? {
        if (finishedFieldsJson.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(finishedFieldsJson)
            val fields = HashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.opt(k)
                if (v != null && !obj.isNull(k)) fields[k] = v.toString()
            }
            // Sans identifiant de programme, impossible de relancer le même cycle.
            val programKeys = setOf("prnm", "pr", "prcode", "prstr")
            val hasProgram = fields.any { (k, v) -> k.lowercase(Locale.ROOT) in programKeys && v.isNotBlank() }
            if (!hasProgram) return null
            Protocol.buildCommand("start", fields)
        } catch (_: Exception) {
            null
        }
    }
}
