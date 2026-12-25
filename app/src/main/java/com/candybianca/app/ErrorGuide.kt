package com.candybianca.app

data class ErrorHelp(
    val code: String,
    val title: String,
    val cause: String,
    val actions: List<String>,
)

/** Guide des codes d'erreur de la machine : cause probable et gestes à faire. */
object ErrorGuide {
    val ALL: List<ErrorHelp> = listOf(
        ErrorHelp(
            code = "1",
            title = "Défaut moteur / tachymètre",
            cause = "Le moteur ne tourne pas à la vitesse prévue, ou le capteur de vitesse ne répond pas (linge trop lourd, surcharge, moteur bloqué).",
            actions = listOf(
                "Arrêtez la machine, débranchez-la 1 min, puis rebranchez-la et rallumez-la.",
                "Répartissez le linge et retirez une éventuelle charge trop lourde.",
                "Si le code revient : contactez le service après-vente (moteur ou courroie).",
            ),
        ),
        ErrorHelp(
            code = "2",
            title = "Défaut de vidange (pompe)",
            cause = "L'eau ne s'évacue pas : filtre de la pompe bouché, tuyau de vidange plié ou bouché, pompe bloquée.",
            actions = listOf(
                "Videz la machine par le tuyau de vidange, puis nettoyez le filtre de la pompe (pièces de monnaie, peluches).",
                "Vérifiez que le tuyau de vidange n'est ni plié ni bouché.",
                "Relancez un essorage. Si le code revient : faites vérifier la pompe.",
            ),
        ),
        ErrorHelp(
            code = "3",
            title = "Défaut de chauffage",
            cause = "L'eau ne chauffe pas : résistance ou sonde de température défectueuse, ou cycle demandé à l'eau froide.",
            actions = listOf(
                "Vérifiez que la température choisie n'est pas « eau froide ».",
                "Relancez un cycle à 40 °C. Si l'eau reste froide : faites vérifier la résistance ou la sonde.",
            ),
        ),
        ErrorHelp(
            code = "4",
            title = "Défaut de remplissage (arrivée d'eau)",
            cause = "La machine ne se remplit pas : robinet fermé, pas d'eau, tuyau d'arrivée plié ou filtre du robinet bouché.",
            actions = listOf(
                "Ouvrez le robinet et vérifiez qu'il y a bien de l'eau au robinet.",
                "Redressez le tuyau d'arrivée et nettoyez le petit filtre côté robinet.",
                "Relancez le cycle. Si le code revient : faites vérifier l'électrovanne.",
            ),
        ),
        ErrorHelp(
            code = "5",
            title = "Défaut aquastop / fuite d'eau",
            cause = "De l'eau a été détectée dans le bac de sécurité (fuite d'un tuyau, du joint de porte ou de la cuve).",
            actions = listOf(
                "Fermez le robinet et débranchez la machine.",
                "Épongez et vérifiez les tuyaux et le joint de porte.",
                "Ne relancez pas avant réparation : contactez le service après-vente.",
            ),
        ),
        ErrorHelp(
            code = "6",
            title = "Défaut de communication",
            cause = "Défaut de communication interne entre les cartes de la machine, ou coupure pendant une commande.",
            actions = listOf(
                "Arrêtez la machine, attendez 1 min, puis rallumez-la.",
                "Vérifiez que la prise est bien branchée.",
                "Si le code persiste : faites vérifier la carte électronique.",
            ),
        ),
        ErrorHelp(
            code = "7",
            title = "Défaut de moteur",
            cause = "Blocage du tambour ou défaut moteur (linge coincé, charge trop lourde).",
            actions = listOf(
                "Arrêtez la machine, attendez le déverrouillage de la porte, puis ouvrez-la.",
                "Répartissez le linge et retirez la charge trop lourde.",
                "Relancez. Si le code revient : contactez le service après-vente.",
            ),
        ),
        ErrorHelp(
            code = "8",
            title = "Défaut de niveau d'eau",
            cause = "Le niveau d'eau mesuré est anormal : tuyau de vidange trop bas (l'eau part par gravité), filtre bouché ou capteur de niveau défectueux.",
            actions = listOf(
                "Vérifiez que le tuyau de vidange n'est pas trop bas (l'eau ne doit pas s'écouler en continu).",
                "Nettoyez le filtre de la pompe.",
                "Relancez. Si le code revient : faites vérifier le capteur de niveau.",
            ),
        ),
        ErrorHelp(
            code = "9",
            title = "Défaut de verrouillage de porte",
            cause = "La porte n'est pas bien fermée ou le verrou ne s'enclenche pas (linge coincé dans le joint, loquet cassé).",
            actions = listOf(
                "Fermez la porte franchement, sans linge coincé dans le joint.",
                "Vérifiez que le loquet n'est pas cassé et nettoyez le joint.",
                "Attendez 1 min et relancez. Si le code revient : faites vérifier le verrou.",
            ),
        ),
    )

    /** Normalise un code comme pour [Protocol.errorLabel] : « E04 » → « 4 ». */
    fun normalize(code: String?): String? {
        val c = code?.trim() ?: return null
        if (c.isEmpty()) return null
        return c.replace(Regex("^[Ee]"), "").trimStart('0').ifEmpty { "0" }
    }

    fun help(code: String?): ErrorHelp? {
        val n = normalize(code) ?: return null
        return ALL.firstOrNull { it.code == n }
    }

    /** Fiche complète d'une erreur, prête à afficher. */
    fun format(h: ErrorHelp): String {
        val sb = StringBuilder()
        sb.append("E${h.code} — ${h.title}\n")
        sb.append("Cause probable : ${h.cause}\n")
        sb.append("À faire :\n")
        for (a in h.actions) sb.append("• $a\n")
        return sb.toString().trimEnd()
    }
}
