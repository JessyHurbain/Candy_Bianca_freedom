package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HistoryStatsTest {

    private val zone: ZoneId = ZoneId.of("UTC")

    private fun at(date: LocalDate, hour: Int = 10): Long =
        date.atStartOfDay(zone).plusHours(hour.toLong()).toInstant().toEpochMilli()

    private fun cycle(
        id: Long,
        program: String,
        start: LocalDate,
        durationMinutes: Long? = 60,
        state: String = "finished",
    ) = CycleRecord(
        id = id,
        program = program,
        temperatureC = 40,
        spinRpm = 12,
        startedAt = at(start),
        endedAt = durationMinutes?.let { at(start) + it * 60_000 },
        endState = if (durationMinutes == null) "running" else state,
    )

    private val now = LocalDate.of(2026, 12, 25) // vendredi ; semaine en cours : lundi 21/12

    @Test
    fun emptyHistoryGivesZeros() {
        val s = HistoryStats.summary(emptyList(), now, zone)
        assertEquals(0, s.totalCycles)
        assertEquals(8, s.weeks.size)
        assertEquals(0.0, s.averagePerWeek, 0.0001)
        assertNull(s.averageDurationSeconds)
        assertEquals(emptyList<HistoryStats.ProgramCount>(), s.topPrograms)
        assertEquals(0, s.errorCount)
    }

    @Test
    fun weeksAreLastEightMondaysEndingWithCurrentWeek() {
        val cycles = listOf(
            cycle(1, "Coton", LocalDate.of(2026, 12, 22)),
            cycle(2, "Coton", LocalDate.of(2026, 12, 27)), // dimanche de la même semaine
            cycle(3, "Coton", LocalDate.of(2026, 12, 28)), // semaine suivante (future)
            cycle(4, "Coton", LocalDate.of(2026, 11, 2)),  // semaine du 02/11, la plus ancienne montrée (7 semaines avant)
            cycle(5, "Coton", LocalDate.of(2026, 11, 1)),  // semaine du 26/10, hors fenêtre
        )
        val s = HistoryStats.summary(cycles, now, zone)
        assertEquals(8, s.weeks.size)
        assertEquals(LocalDate.of(2026, 11, 2), s.weeks.first().start)
        assertEquals(LocalDate.of(2026, 12, 21), s.weeks.last().start)
        assertEquals(1, s.weeks.first().count)
        assertEquals(2, s.weeks.last().count)
        assertEquals(0, s.weeks[1].count)
        // Les cycles hors fenêtre de 8 semaines n'apparaissent dans aucune barre.
        assertEquals(3, s.weeks.sumOf { it.count })
    }

    @Test
    fun averagePerWeekUsesFirstCycleWeek() {
        // Premier cycle il y a 3 semaines : semaines 30/11, 07/12, 14/12, 21/12 = 4 semaines.
        val cycles = listOf(
            cycle(1, "Coton", LocalDate.of(2026, 12, 1)),
            cycle(2, "Coton", LocalDate.of(2026, 12, 8)),
            cycle(3, "Coton", LocalDate.of(2026, 12, 15)),
            cycle(4, "Coton", LocalDate.of(2026, 12, 22)),
            cycle(5, "Coton", LocalDate.of(2026, 12, 23)),
            cycle(6, "Coton", LocalDate.of(2026, 12, 24)),
        )
        val s = HistoryStats.summary(cycles, now, zone)
        assertEquals(1.5, s.averagePerWeek, 0.0001)
    }

    @Test
    fun averageDurationIgnoresOpenAndZeroCycles() {
        val cycles = listOf(
            cycle(1, "Coton", LocalDate.of(2026, 12, 1), durationMinutes = 30),
            cycle(2, "Coton", LocalDate.of(2026, 12, 2), durationMinutes = 60),
            cycle(3, "Coton", LocalDate.of(2026, 12, 3), durationMinutes = 0),
            cycle(4, "Coton", LocalDate.of(2026, 12, 4), durationMinutes = null),
        )
        val s = HistoryStats.summary(cycles, now, zone)
        assertEquals(2700L, s.averageDurationSeconds) // 45 minutes
    }

    @Test
    fun topProgramsAreSortedAndLimitedToFive() {
        val cycles = listOf(
            cycle(1, "Coton", LocalDate.of(2026, 12, 1)),
            cycle(2, "Coton", LocalDate.of(2026, 12, 2)),
            cycle(3, "Coton", LocalDate.of(2026, 12, 3)),
            cycle(4, "Laine", LocalDate.of(2026, 12, 4)),
            cycle(5, "Laine", LocalDate.of(2026, 12, 5)),
            cycle(6, "Rapide 30", LocalDate.of(2026, 12, 6)),
            cycle(7, "Rincage", LocalDate.of(2026, 12, 7)),
            cycle(8, "Synthetique", LocalDate.of(2026, 12, 8)),
            cycle(9, "Delicat", LocalDate.of(2026, 12, 9)),
        )
        val s = HistoryStats.summary(cycles, now, zone)
        assertEquals(5, s.topPrograms.size)
        assertEquals(HistoryStats.ProgramCount("Coton", 3), s.topPrograms[0])
        assertEquals(HistoryStats.ProgramCount("Laine", 2), s.topPrograms[1])
        // Égalité à 1 : ordre alphabétique.
        assertEquals(listOf("Delicat", "Rapide 30", "Rincage"), s.topPrograms.drop(2).map { it.program })
    }

    @Test
    fun errorCountCountsOnlyErrorState() {
        val cycles = listOf(
            cycle(1, "Coton", LocalDate.of(2026, 12, 1), state = "finished"),
            cycle(2, "Coton", LocalDate.of(2026, 12, 2), state = "error"),
            cycle(3, "Coton", LocalDate.of(2026, 12, 3), state = "interrupted"),
            cycle(4, "Coton", LocalDate.of(2026, 12, 4), state = "error"),
        )
        val s = HistoryStats.summary(cycles, now, zone)
        assertEquals(2, s.errorCount)
        assertEquals(4, s.totalCycles)
    }
}
