package com.candybianca.app

import java.util.Locale

data class Program(
    val key: String,
    val name: String,
    val appName: String,
    val aliases: List<String> = emptyList(),
    val code: String,
    val selector: String,
    val defaultTemp: Int? = null,
    val category: String,
    val description: String,
    val temperatures: List<Int>,
    val spins: List<Int>,
)

data class Favorite(
    val programKey: String,
    val label: String,
    val temperatureC: Int?,
    val spinRpm: Int?,
)

/** Catalogue des 8 programmes lançables sur cette Bianca (sélecteur + PrCode relevés). */
object Programs {
    val ALL: List<Program> = listOf(
        Program(
            key = "cottons", name = "Coton", appName = "Cottons",
            aliases = listOf("Whites", "Blanc", "Blancs"),
            code = "65", selector = "1", defaultTemp = 60, category = "coton",
            description = "Coton normalement sale. Programme le plus économe en eau et en énergie.",
            temperatures = listOf(0, 20, 30, 40, 60, 90),
            spins = listOf(400, 600, 800, 1000, 1200, 1400),
        ),
        Program(
            key = "eco_cottons", name = "Coton éco", appName = "Eco Cottons",
            aliases = listOf("Eco Cotton", "EcoCottons", "Coton Eco", "Éco coton", "Eco 40-60"),
            code = "2", selector = "2", defaultTemp = null, category = "coton",
            description = "Coton éco (programme standard, cycle long à température modérée).",
            temperatures = listOf(0, 20, 30, 40, 60, 90),
            spins = listOf(400, 600, 800, 1000, 1200, 1400),
        ),
        Program(
            key = "synthetic_coloured", name = "Synthétiques et couleurs", appName = "Synthetic and Coloured",
            aliases = listOf("Synthetic and Colored", "Synthétiques", "Synthétique"),
            code = "3", selector = "3", defaultTemp = 40, category = "synthetique",
            description = "Différentes matières et couleurs ensemble, essorage adapté pour limiter les plis.",
            temperatures = listOf(0, 20, 30, 40, 60),
            spins = listOf(400, 600, 800, 1000, 1200),
        ),
        Program(
            key = "mixed", name = "Mixte", appName = "Mixed",
            aliases = listOf("Mix", "Mixed Load"),
            code = "5", selector = "4", defaultTemp = 60, category = "synthetique",
            description = "Coton et synthétiques mélangés.",
            temperatures = listOf(0, 20, 30, 40, 60),
            spins = listOf(400, 600, 800, 1000, 1200),
        ),
        Program(
            key = "delicate", name = "Délicat", appName = "Delicate",
            aliases = listOf("Delicates", "Délicats"),
            code = "4", selector = "5", defaultTemp = 40, category = "delicat",
            description = "Tissus délicats : rotations réduites et niveau d'eau élevé.",
            temperatures = listOf(0, 20, 30, 40),
            spins = listOf(400, 600, 800),
        ),
        Program(
            key = "wool", name = "Laine", appName = "Wool",
            aliases = listOf("Woolens", "Laine lavable"),
            code = "11", selector = "6", defaultTemp = 40, category = "laine",
            description = "Laine lavable en machine ou articles lavables à la main.",
            temperatures = listOf(0, 20, 30, 40),
            spins = listOf(400, 600),
        ),
        Program(
            key = "rapid", name = "Rapide 14 / 30 / 44 min", appName = "Rapid 14'/30'/44'",
            aliases = listOf("Rapid", "Rapide", "Rapid 30", "Rapide 30"),
            code = "35", selector = "7", defaultTemp = 30, category = "rapide",
            description = "Cycle court pour un linge très peu sale (14, 30 ou 44 minutes selon le modèle).",
            temperatures = listOf(20, 30, 40, 60),
            spins = listOf(400, 600, 800, 1000, 1200),
        ),
        Program(
            key = "rinse", name = "Rinçage", appName = "Rinse",
            aliases = listOf("Rinse and Spin", "Rinçage et essorage"),
            code = "129", selector = "8", defaultTemp = null, category = "rincage",
            description = "Rinçage seul (avec essorage selon le modèle).",
            temperatures = emptyList(),
            spins = listOf(400, 600, 800, 1000, 1200, 1400),
        ),
    )

    val FAVORITES: List<Favorite> = listOf(
        Favorite("cottons", "Coton 40°", 40, 1400),
        Favorite("mixed", "Mixte 30°", 30, 1000),
        Favorite("rapid", "Rapide 30'", 30, 1000),
        Favorite("delicate", "Délicat 20°", 20, 600),
    )

    private val accentsRegex = Regex("\\p{M}+")
    private val spacesRegex = Regex("\\s+")

    private fun norm(s: String?): String {
        if (s == null) return ""
        val lower = s.lowercase(Locale.ROOT).trim()
        val noAccents = java.text.Normalizer.normalize(lower, java.text.Normalizer.Form.NFD)
            .replace(accentsRegex, "")
        return noAccents.replace(spacesRegex, " ")
    }

    fun byKey(key: String): Program? = ALL.firstOrNull { it.key == key }

    fun findByPrStr(prStr: String?): Program? {
        val n = norm(prStr)
        if (n.isEmpty()) return null
        return ALL.firstOrNull { p ->
            norm(p.appName) == n || norm(p.name) == n || p.aliases.any { norm(it) == n }
        }
    }

    fun findByPrCode(prCode: String?): Program? {
        val code = prCode?.trim() ?: return null
        if (code.isEmpty()) return null
        return ALL.firstOrNull { it.code == code }
    }

    fun findBySelector(selector: String?): Program? {
        val sel = selector?.trim() ?: return null
        if (sel.isEmpty()) return null
        return ALL.firstOrNull { it.selector == sel }
    }

    /** Nom d'application (PrStr) attendu par la machine pour un code / sélecteur / nom donné. */
    fun appNameFor(prStr: String? = null, prCode: String? = null, selector: String? = null): String? {
        val p = findByPrStr(prStr) ?: findByPrCode(prCode) ?: findBySelector(selector) ?: return null
        return p.appName
    }
}
