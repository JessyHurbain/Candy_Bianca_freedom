package com.candybianca.app

/** Règles de l'assistant d'appairage (sans dépendance Android, testables). */
object PairingAssistant {

    enum class BandLevel { OK_24, DUAL_BAND, ONLY_5, NOT_SEEN_24 }

    data class BandAdvice(val level: BandLevel, val message: String) {
        val isWarning: Boolean get() = level == BandLevel.ONLY_5
    }

    private fun same(a: String?, b: String?): Boolean =
        a != null && b != null && a.trim() == b.trim()

    /**
     * Conseil sur la bande du Wi-Fi maison d'après le dernier scan du téléphone.
     * @param connectedSsid réseau Wi-Fi actuellement utilisé par le téléphone (null si inconnu)
     * @param connectedFreqMhz fréquence de ce réseau en MHz (0 si inconnue)
     */
    fun bandAdvice(
        homeSsid: String,
        ssids24: Set<String>,
        ssids5: Set<String>,
        connectedSsid: String? = null,
        connectedFreqMhz: Int = 0,
    ): BandAdvice? {
        val home = homeSsid.trim()
        if (home.isEmpty()) return null
        val in24 = ssids24.any { same(it, home) }
        val in5 = ssids5.any { same(it, home) }
        val connected = same(connectedSsid, home)
        val connected24 = connected && connectedFreqMhz in 2400..2500
        val connected5 = connected && connectedFreqMhz in 4900..5900
        return when {
            in24 && in5 -> BandAdvice(
                BandLevel.DUAL_BAND,
                "« $home » est visible en 2,4 GHz et en 5 GHz : la machine utilisera la bande 2,4 GHz. OK.",
            )
            in24 || connected24 -> BandAdvice(
                BandLevel.OK_24,
                "« $home » est en 2,4 GHz : compatible avec la machine.",
            )
            in5 || connected5 -> BandAdvice(
                BandLevel.ONLY_5,
                "Attention : « $home » est un Wi-Fi 5 GHz. La machine ne fonctionne qu'en 2,4 GHz. " +
                    "Choisissez un réseau 2,4 GHz (souvent marqué « 2.4G ») ou activez le 2,4 GHz dans votre box.",
            )
            else -> BandAdvice(
                BandLevel.NOT_SEEN_24,
                "« $home » n'a pas été vu en 2,4 GHz lors du dernier scan. Vérifiez que votre box diffuse bien le 2,4 GHz.",
            )
        }
    }

    /** Préfixe /24 d'une adresse IPv4 (« 192.168.1.1 » → « 192.168.1 »), null si invalide. */
    fun prefixOf(ip: String?): String? {
        val parts = (ip ?: "").trim().split('.')
        if (parts.size != 4) return null
        val nums = parts.map { it.toIntOrNull() }
        if (nums.any { it == null || it !in 0..255 }) return null
        return "${nums[0]}.${nums[1]}.${nums[2]}"
    }

    /** Aide affichée quand le réseau WIFIWASHMACHINE-xxxx n'apparaît pas. */
    fun missingApHelp(): String =
        "Le réseau WIFIWASHMACHINE-xxxx n'apparaît pas ?\n" +
            "• Vérifiez que la machine est en mode appairage : le voyant Wi-Fi clignote (appui long sur le bouton Wi-Fi ou « Réinitialiser le Wi-Fi » selon le modèle).\n" +
            "• Éteignez puis rallumez la machine, puis relancez le mode appairage.\n" +
            "• Rapprochez le téléphone de la machine (moins de 2 m).\n" +
            "• Activez le Wi-Fi et la localisation du téléphone, puis touchez « Réessayer la recherche ».\n" +
            "• Éloignez les autres machines en appairage à proximité.\n" +
            "• Le mode appairage s'arrête au bout de quelques minutes : relancez-le si besoin."
}
