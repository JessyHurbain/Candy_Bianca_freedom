package com.candybianca.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Statistiques calculées à partir de l'historique des cycles déjà enregistré. */
object HistoryStats {
    const val WEEKS_SHOWN = 8
    const val TOP_PROGRAMS = 5

    data class Week(val start: LocalDate, val count: Int)

    data class ProgramCount(val program: String, val count: Int)

    data class Summary(
        val totalCycles: Int,
        /** Nombre de cycles pour chacune des dernières semaines (lundi → dimanche), de la plus ancienne à la plus récente. */
        val weeks: List<Week>,
        /** Moyenne de cycles par semaine depuis le premier cycle enregistré (semaine du premier cycle incluse). */
        val averagePerWeek: Double,
        /** Durée moyenne des cycles terminés (secondes, arrondie) ; null si aucun cycle avec une durée positive. */
        val averageDurationSeconds: Long?,
        val topPrograms: List<ProgramCount>,
        val errorCount: Int,
    )

    fun summary(
        cycles: List<CycleRecord>,
        now: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        weeksShown: Int = WEEKS_SHOWN,
    ): Summary {
        fun dateOf(c: CycleRecord): LocalDate = Instant.ofEpochMilli(c.startedAt).atZone(zone).toLocalDate()
        fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        val currentWeek = weekStart(now)
        val weeks = (weeksShown - 1 downTo 0).map { back ->
            val start = currentWeek.minusWeeks(back.toLong())
            Week(start, cycles.count { weekStart(dateOf(it)) == start })
        }

        val averagePerWeek = if (cycles.isEmpty()) 0.0 else {
            val firstWeek = weekStart(cycles.map(::dateOf).min())
            val span = ChronoUnit.WEEKS.between(firstWeek, currentWeek) + 1
            cycles.size / span.coerceAtLeast(1).toDouble()
        }

        val durations = cycles.mapNotNull { c ->
            c.endedAt?.let { end -> if (end > c.startedAt) (end - c.startedAt) / 1000L else null }
        }
        val averageDurationSeconds = if (durations.isEmpty()) null else Math.round(durations.average())

        val topPrograms = cycles.groupingBy { it.program }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(TOP_PROGRAMS)
            .map { ProgramCount(it.key, it.value) }

        val errorCount = cycles.count { it.endState == "error" }

        return Summary(
            totalCycles = cycles.size,
            weeks = weeks,
            averagePerWeek = averagePerWeek,
            averageDurationSeconds = averageDurationSeconds,
            topPrograms = topPrograms,
            errorCount = errorCount,
        )
    }
}
