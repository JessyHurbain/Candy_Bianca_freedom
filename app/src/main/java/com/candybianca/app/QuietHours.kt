package com.candybianca.app

import java.util.Calendar
import java.util.Locale

/** Plage silencieuse : les alertes restent visibles, mais sans son ni vibration. */
object QuietHours {
    const val DEFAULT_START_MINUTES = 22 * 60
    const val DEFAULT_END_MINUTES = 7 * 60

    /** Vrai si l'heure (en minutes depuis minuit) est dans la plage [start, end[. Gère le passage de minuit. */
    fun inRange(nowMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
        val now = normalize(nowMinutes)
        val start = normalize(startMinutes)
        val end = normalize(endMinutes)
        if (start == end) return false
        return if (start < end) now in start until end else now >= start || now < end
    }

    /**
     * Faut-il couper le son à cette heure ?
     * @param dndActive vrai si le téléphone est en mode Ne pas déranger
     */
    fun shouldSilence(
        nowMinutes: Int,
        enabled: Boolean,
        startMinutes: Int,
        endMinutes: Int,
        dndActive: Boolean,
    ): Boolean = dndActive || (enabled && inRange(nowMinutes, startMinutes, endMinutes))

    /** Minutes depuis minuit pour une heure donnée (ms). */
    fun minutesOfDay(epochMs: Long): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = epochMs
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /** Texte « HH:mm » de minutes depuis minuit. */
    fun format(minutes: Int): String {
        val m = normalize(minutes)
        return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)
    }

    private fun normalize(minutes: Int): Int = ((minutes % 1440) + 1440) % 1440
}
