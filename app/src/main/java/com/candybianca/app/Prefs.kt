package com.candybianca.app

import android.content.Context

/** Réglages locaux de l'application (adresse de la machine, clé, unité, dernier lancement). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("candy_prefs", Context.MODE_PRIVATE)

    /** Adresse IP de la machine (vide par défaut : à saisir dans ⚙ ou à trouver par le scan réseau). */
    var ip: String
        get() = sp.getString("ip", "") ?: ""
        set(value) = sp.edit().putString("ip", value.trim()).apply()

    var port: Int
        get() = sp.getInt("port", 80)
        set(value) = sp.edit().putInt("port", value).apply()

    /**
     * Clé CANDY_KEY de la machine (vide par défaut : à saisir dans ⚙ si la réponse est chiffrée).
     * Stockée chiffrée (AES-GCM, Android Keystore) ; une ancienne valeur en clair est migrée à la lecture.
     */
    // Garde en mémoire la dernière clé déchiffrée pour éviter un appel Android Keystore à chaque lecture.
    private var keyEncCache: String? = null
    private var keyPlainCache: String = ""

    var key: String
        get() {
            val enc = sp.getString("key_enc", null)
            if (enc != null) {
                if (enc == keyEncCache) return keyPlainCache
                val plain = SecretCipher.decrypt(enc) ?: return ""
                keyEncCache = enc
                keyPlainCache = plain
                return plain
            }
            val legacy = sp.getString("key", "") ?: ""
            if (legacy.isNotEmpty()) {
                val e = SecretCipher.encrypt(legacy)
                if (e != null) {
                    sp.edit().putString("key_enc", e).remove("key").apply()
                    keyEncCache = e
                    keyPlainCache = legacy
                }
            }
            return legacy
        }
        set(value) {
            val t = value.trim()
            keyEncCache = null
            keyPlainCache = ""
            if (t.isEmpty()) {
                sp.edit().remove("key_enc").remove("key").apply()
            } else {
                val e = SecretCipher.encrypt(t)
                if (e != null) sp.edit().putString("key_enc", e).remove("key").apply()
                else sp.edit().putString("key", t).apply()
            }
        }

    /** Verrouillage de l'application à l'ouverture (écran de verrouillage du téléphone ou code de l'application). */
    var appLockEnabled: Boolean
        get() = sp.getBoolean("app_lock_enabled", false)
        set(value) = sp.edit().putBoolean("app_lock_enabled", value).apply()

    /** Code de l'application, stocké sous la forme « sel:empreinte » (jamais en clair). */
    var appLockPinHash: String?
        get() = sp.getString("app_lock_pin", null)
        set(value) = sp.edit().apply {
            if (value == null) remove("app_lock_pin") else putString("app_lock_pin", value)
        }.apply()

    var remtimeUnit: String
        get() = sp.getString("remtime_unit", "seconds") ?: "seconds"
        set(value) = sp.edit().putString("remtime_unit", value).apply()

    var lastLaunch: String?
        get() = sp.getString("last_launch", null)
        set(value) = sp.edit().putString("last_launch", value).apply()

    /** Favoris personnalisés (JSON) ; null = favoris par défaut de Programs.FAVORITES. */
    var favoritesJson: String?
        get() = sp.getString("favorites", null)
        set(value) = sp.edit().apply {
            if (value == null) remove("favorites") else putString("favorites", value)
        }.apply()

    var lastRawJson: String?
        get() = sp.getString("last_raw_json", null)
        set(value) = sp.edit().putString("last_raw_json", value).apply()

    var pairingLog: String?
        get() = sp.getString("pairing_log", null)
        set(value) = sp.edit().putString("pairing_log", value).apply()

    /** Surveillance en arrière-plan (notification de fin de cycle). */
    var monitorEnabled: Boolean
        get() = sp.getBoolean("monitor_enabled", true)
        set(value) = sp.edit().putBoolean("monitor_enabled", value).apply()

    /** Dernier état machine vu par la surveillance (pour repérer la fin de cycle). Écrit uniquement par le service. */
    var monitorLastState: String?
        get() = sp.getString("monitor_last_state", null)
        set(value) = sp.edit().putString("monitor_last_state", value).apply()

    /** Heure (ms) de la dernière interrogation de la machine (application ou service). */
    var lastPollAt: Long
        get() = sp.getLong("last_poll_at", 0L)
        set(value) = sp.edit().putLong("last_poll_at", value).apply()

    /** La permission de notification a déjà été demandée. */
    var notifAsked: Boolean
        get() = sp.getBoolean("notif_asked", false)
        set(value) = sp.edit().putBoolean("notif_asked", value).apply()

    /** Relevés en arrière-plan consécutifs sans réponse de la machine. */
    var offlineFailures: Int
        get() = sp.getInt("offline_failures", 0)
        set(value) = sp.edit().putInt("offline_failures", value).apply()

    /** Heure (ms) du dernier signe de vie du service de surveillance ; 0 si jamais démarré. */
    var monitorHeartbeatAt: Long
        get() = sp.getLong("monitor_heartbeat_at", 0L)
        set(value) = sp.edit().putLong("monitor_heartbeat_at", value).apply()

    /** Heure (ms) de la dernière proposition d'autoriser la batterie en arrière-plan. */
    var batteryHintAt: Long
        get() = sp.getLong("battery_hint_at", 0L)
        set(value) = sp.edit().putLong("battery_hint_at", value).apply()

    /** Heure (ms) du début de la coupure en cours pendant un cycle ; 0 si la machine répond. */
    var offlineSince: Long
        get() = sp.getLong("offline_since", 0L)
        set(value) = sp.edit().putLong("offline_since", value).apply()

    /** L'alerte « machine injoignable » a déjà été affichée pour cette coupure. */
    var offlineAlerted: Boolean
        get() = sp.getBoolean("offline_alerted", false)
        set(value) = sp.edit().putBoolean("offline_alerted", value).apply()

    /** Champs bruts de la machine au dernier cycle terminé (pour « Relancer le même cycle »). */
    var lastFinishedFields: String?
        get() = sp.getString("last_finished_fields", null)
        set(value) = sp.edit().putString("last_finished_fields", value).apply()

    /** Heure (ms) du dernier lancement envoyé ; 0 si aucun lancement en attente de démarrage. */
    var pendingStartAt: Long
        get() = sp.getLong("pending_start_at", 0L)
        set(value) = sp.edit().putLong("pending_start_at", value).apply()

    /** Plage silencieuse : coupe le son des alertes la nuit. */
    var quietEnabled: Boolean
        get() = sp.getBoolean("quiet_enabled", true)
        set(value) = sp.edit().putBoolean("quiet_enabled", value).apply()

    /** Début de la plage silencieuse, en minutes depuis minuit (22:00 par défaut). */
    var quietStartMinutes: Int
        get() = sp.getInt("quiet_start", QuietHours.DEFAULT_START_MINUTES)
        set(value) = sp.edit().putInt("quiet_start", value).apply()

    /** Fin de la plage silencieuse, en minutes depuis minuit (07:00 par défaut). */
    var quietEndMinutes: Int
        get() = sp.getInt("quiet_end", QuietHours.DEFAULT_END_MINUTES)
        set(value) = sp.edit().putInt("quiet_end", value).apply()

    /** Heure (ms) d'entrée dans l'état « Terminé » ; 0 si la machine n'est pas terminée. */
    var finishedSince: Long
        get() = sp.getLong("finished_since", 0L)
        set(value) = sp.edit().putLong("finished_since", value).apply()

    /** Le rappel « linge oublié » a déjà été affiché pour cette fin de cycle. */
    var forgottenReminded: Boolean
        get() = sp.getBoolean("forgotten_reminded", false)
        set(value) = sp.edit().putBoolean("forgotten_reminded", value).apply()

    /** Cycles terminés depuis le dernier entretien (nettoyage du filtre, auto-nettoyage). */
    var cyclesSinceMaintenance: Int
        get() = sp.getInt("cycles_since_maintenance", 0)
        set(value) = sp.edit().putInt("cycles_since_maintenance", value).apply()

    /** Le rappel d'entretien a déjà été affiché pour la période en cours. */
    var maintenanceReminded: Boolean
        get() = sp.getBoolean("maintenance_reminded", false)
        set(value) = sp.edit().putBoolean("maintenance_reminded", value).apply()

    /** Dernier état affiché par le widget d'écran d'accueil (même relevé que la notification permanente). */
    var widgetState: String?
        get() = sp.getString("widget_state", null)
        set(value) = sp.edit().putString("widget_state", value).apply()

    var widgetOnline: Boolean
        get() = sp.getBoolean("widget_online", false)
        set(value) = sp.edit().putBoolean("widget_online", value).apply()

    var widgetTitle: String
        get() = sp.getString("widget_title", "Surveillance active") ?: "Surveillance active"
        set(value) = sp.edit().putString("widget_title", value).apply()

    var widgetText: String
        get() = sp.getString("widget_text", "En attente d'un cycle") ?: "En attente d'un cycle"
        set(value) = sp.edit().putString("widget_text", value).apply()

    /** Temps restant en secondes pour le widget ; -1 ou moins si aucun. */
    var widgetRemainingSeconds: Int
        get() = sp.getInt("widget_remaining", -1)
        set(value) = sp.edit().putInt("widget_remaining", value).apply()

    /** Enregistre le relevé du widget en une seule écriture (au lieu de cinq). */
    fun setWidgetSnapshot(state: String, online: Boolean, title: String, text: String, remainingSeconds: Int) {
        sp.edit()
            .putString("widget_state", state)
            .putBoolean("widget_online", online)
            .putString("widget_title", title)
            .putString("widget_text", text)
            .putInt("widget_remaining", remainingSeconds)
            .apply()
    }

    companion object
}
