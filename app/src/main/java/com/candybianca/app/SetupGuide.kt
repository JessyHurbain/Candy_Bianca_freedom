package com.candybianca.app

/**
 * Vérifications du guide d'installation et d'appairage.
 * Calculées sans dépendance Android pour être testées.
 */
object SetupGuide {

    enum class Action {
        NONE,
        WIFI_SETTINGS,
        LOCATION_SETTINGS,
        APP_SETTINGS,
        NOTIFICATION_SETTINGS,
        BATTERY_SETTINGS,
        OPEN_SETTINGS,
        PAIRING,
    }

    data class Input(
        val wifiEnabled: Boolean,
        val connectedSsid: String?,
        val locationEnabled: Boolean,
        val permissionsGranted: Boolean,
        val notificationsEnabled: Boolean,
        val monitorEnabled: Boolean,
        val batteryUnrestricted: Boolean,
        val machineIp: String,
        val keyConfigured: Boolean,
        /** null = aucun relevé encore. */
        val machineOnline: Boolean?,
    )

    data class Check(
        val id: String,
        val title: String,
        val ok: Boolean,
        val optional: Boolean = false,
        val detail: String,
        val action: Action = Action.NONE,
        val actionLabel: String = "",
    )

    fun checks(i: Input): List<Check> = listOf(
        Check(
            id = "wifi_on",
            title = "Wi-Fi du téléphone",
            ok = i.wifiEnabled,
            detail = if (i.wifiEnabled) "Wi-Fi activé." else "Wi-Fi désactivé : activez-le pour piloter la machine.",
            action = Action.WIFI_SETTINGS,
            actionLabel = "Ouvrir Wi-Fi",
        ),
        Check(
            id = "wifi_connected",
            title = "Wi-Fi maison connecté",
            ok = i.connectedSsid != null,
            detail = i.connectedSsid?.let { "Connecté à « $it »." }
                ?: "Non connecté, ou nom illisible : activez la localisation puis rouvrez ce guide.",
            action = Action.WIFI_SETTINGS,
            actionLabel = "Ouvrir Wi-Fi",
        ),
        Check(
            id = "location",
            title = "Localisation Android activée",
            ok = i.locationEnabled,
            detail = if (i.locationEnabled) "Localisation activée."
            else "Android cache les réseaux Wi-Fi sans localisation : l'appairage ne verrait aucun réseau.",
            action = Action.LOCATION_SETTINGS,
            actionLabel = "Ouvrir la localisation",
        ),
        Check(
            id = "permissions",
            title = "Autorisations de l'application",
            ok = i.permissionsGranted,
            detail = if (i.permissionsGranted) "Accès Wi-Fi et localisation accordés."
            else "Autorisez « Appareils à proximité » et « Localisation » pour Candy Bianca.",
            action = Action.APP_SETTINGS,
            actionLabel = "Ouvrir les autorisations",
        ),
        Check(
            id = "notifications",
            title = "Notifications autorisées",
            ok = i.notificationsEnabled,
            detail = if (i.notificationsEnabled) "Notifications autorisées : la notification permanente et les alertes peuvent s'afficher."
            else "Autorisez les notifications pour voir la notification permanente et les alertes de fin de cycle.",
            action = Action.NOTIFICATION_SETTINGS,
            actionLabel = "Ouvrir les notifications",
        ),
        Check(
            id = "battery",
            title = "Surveillance en arrière-plan",
            ok = i.batteryUnrestricted,
            detail = if (i.batteryUnrestricted) "La batterie n'arrête pas la surveillance."
            else "Android peut arrêter la surveillance pour économiser la batterie : autorisez Candy Bianca à tourner en arrière-plan.",
            action = Action.BATTERY_SETTINGS,
            actionLabel = "Ouvrir la batterie",
        ),
        Check(
            id = "monitor",
            title = "Notification de fin de cycle activée",
            ok = i.monitorEnabled,
            detail = if (i.monitorEnabled) "Surveillance en arrière-plan activée."
            else "Cochez « Notification de fin de cycle » dans ⚙.",
        ),
        Check(
            id = "machine_ip",
            title = "Adresse de la machine",
            ok = i.machineIp.isNotEmpty(),
            detail = if (i.machineIp.isNotEmpty()) "Adresse enregistrée : ${i.machineIp}."
            else "Adresse non réglée : appairez la machine ou scannez le réseau dans ⚙.",
            action = Action.OPEN_SETTINGS,
            actionLabel = "Ouvrir ⚙",
        ),
        Check(
            id = "key",
            title = "Clé machine",
            ok = i.keyConfigured,
            optional = true,
            detail = if (i.keyConfigured) "Clé enregistrée (masquée)."
            else "Aucune clé enregistrée : nécessaire si la machine chiffre ses réponses. L'appairage en crée une.",
        ),
        Check(
            id = "machine_online",
            title = "Réponse de la machine",
            ok = i.machineOnline == true,
            detail = when (i.machineOnline) {
                true -> "La machine répond sur le réseau local."
                false -> "Pas de réponse : vérifiez l'adresse, le Wi-Fi et que la machine est allumée."
                null -> "Pas encore de relevé : l'application interroge la machine au démarrage."
            },
        ),
    )

    /** Phrase de synthèse affichée en tête du guide ; seuls les points obligatoires comptent. */
    fun summary(checks: List<Check>): String {
        val missing = checks.count { !it.ok && !it.optional }
        return if (missing == 0) {
            "Tout est prêt pour piloter la machine."
        } else {
            "$missing point${if (missing > 1) "s" else ""} à corriger avant de piloter la machine."
        }
    }

    const val STEPS =
        "Pour un nouveau téléphone :\n" +
            "1. Installez l'APK Candy Bianca.\n" +
            "2. Ouvrez l'app et acceptez les notifications, puis activez la localisation.\n" +
            "3. Dans ⚙, touchez « Appairer ma machine au Wi-Fi » et suivez les 5 étapes (restez près de la machine).\n" +
            "4. Vérifiez l'adresse et la clé dans ⚙ si vous ne passez pas par l'appairage.\n" +
            "5. Autorisez la batterie en arrière-plan, puis ajoutez le widget sur l'écran d'accueil.\n" +
            "6. Pour retrouver réglages et historique : ⚙ → « Restaurer une sauvegarde »."
}
