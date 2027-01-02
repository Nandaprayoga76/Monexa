/**
 * Unit test ekspansi aturan pengulangan agenda, clamping tanggal, batas berhenti, dan label Indonesia.
 */
package com.cashflow.app.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatRuleExpanderTest {
    private fun expand(
        startDate: LocalDate,
        rule: RepeatRuleModel,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        realizedDates: Set<String> = emptySet()
    ): List<AgendaOccurrenceItem> = RepeatRuleExpander.expandOccurrences(
        eventId = "ev-1",
        title = "Tagihan",
        kind = "bill",
        amountRp = 150_000L,
        priority = 5,
        startDate = startDate,
        repeatRule = rule,
        realizedDates = realizedDates,
        rangeStart = rangeStart,
        rangeEnd = rangeEnd
    )

    @Test
    fun nonePreset_emitsSingleOccurrenceOnlyInsideRange() {
        val start = LocalDate.of(2027, 1, 15)
        val inRange = expand(start, RepeatRuleModel(preset = "none"), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31))
        assertEquals(listOf(start), inRange.map { it.occurrenceDate })

        val outOfRange = expand(start, RepeatRuleModel(preset = "none"), LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28))
        assertTrue(outOfRange.isEmpty())
    }

    @Test
    fun dailyPreset_expandsEveryDayWithinBounds() {
        val start = LocalDate.of(2027, 1, 10)
        val result = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "daily"),
            rangeStart = LocalDate.of(2027, 1, 10),
            rangeEnd = LocalDate.of(2027, 1, 14)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 10),
                LocalDate.of(2027, 1, 11),
                LocalDate.of(2027, 1, 12),
                LocalDate.of(2027, 1, 13),
                LocalDate.of(2027, 1, 14)
            ),
            result.map { it.occurrenceDate }
        )
    }

    @Test
    fun weekdaysPreset_skipsSaturdayAndSunday() {
        // 2027-01-08 adalah Jumat.
        val start = LocalDate.of(2027, 1, 8)
        val result = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "weekdays"),
            rangeStart = LocalDate.of(2027, 1, 8),
            rangeEnd = LocalDate.of(2027, 1, 13)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 8),
                LocalDate.of(2027, 1, 11),
                LocalDate.of(2027, 1, 12),
                LocalDate.of(2027, 1, 13)
            ),
            result.map { it.occurrenceDate }
        )
    }

    @Test
    fun weeklyAndBiweeklyPresets_stepByCorrectWeekInterval() {
        // 2027-01-07 adalah Kamis.
        val start = LocalDate.of(2027, 1, 7)
        val weekly = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "weekly"),
            rangeStart = LocalDate.of(2027, 1, 1),
            rangeEnd = LocalDate.of(2027, 1, 31)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 7),
                LocalDate.of(2027, 1, 14),
                LocalDate.of(2027, 1, 21),
                LocalDate.of(2027, 1, 28)
            ),
            weekly.map { it.occurrenceDate }
        )

        val biweekly = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "biweekly"),
            rangeStart = LocalDate.of(2027, 1, 1),
            rangeEnd = LocalDate.of(2027, 2, 15)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 7),
                LocalDate.of(2027, 1, 21),
                LocalDate.of(2027, 2, 4)
            ),
            biweekly.map { it.occurrenceDate }
        )
    }

    @Test
    fun monthlyPreset_clampsMonthEndWithoutDrifting() {
        val start = LocalDate.of(2027, 1, 31)
        val result = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "monthly"),
            rangeStart = LocalDate.of(2027, 1, 1),
            rangeEnd = LocalDate.of(2027, 5, 31)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 31),
                LocalDate.of(2027, 2, 28),
                LocalDate.of(2027, 3, 31),
                LocalDate.of(2027, 4, 30),
                LocalDate.of(2027, 5, 31)
            ),
            result.map { it.occurrenceDate }
        )
    }

    @Test
    fun yearlyPreset_clampsLeapDayAndRestoresOnNextLeapYear() {
        val start = LocalDate.of(2024, 2, 29)
        val result = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "yearly"),
            rangeStart = LocalDate.of(2024, 1, 1),
            rangeEnd = LocalDate.of(2028, 12, 31)
        )
        assertEquals(
            listOf(
                LocalDate.of(2024, 2, 29),
                LocalDate.of(2025, 2, 28),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2027, 2, 28),
                LocalDate.of(2028, 2, 29)
            ),
            result.map { it.occurrenceDate }
        )
    }

    @Test
    fun customWeeklyByDay_expandsMultipleDaysWithInterval() {
        // Mulai Senin 2027-01-04; pilih Senin (1) dan Kamis (4) tiap 2 minggu.
        val start = LocalDate.of(2027, 1, 4)
        val rule = RepeatRuleModel(
            preset = "custom",
            freq = "weekly",
            interval = 2,
            byDay = listOf(4, 1)
        )
        val result = expand(
            startDate = start,
            rule = rule,
            rangeStart = LocalDate.of(2027, 1, 1),
            rangeEnd = LocalDate.of(2027, 1, 31)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 4),
                LocalDate.of(2027, 1, 7),
                LocalDate.of(2027, 1, 18),
                LocalDate.of(2027, 1, 21)
            ),
            result.map { it.occurrenceDate }
        )
    }

    @Test
    fun untilAndCountBounds_areStrictlyEnforced() {
        val start = LocalDate.of(2027, 1, 1)
        val untilResult = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "weekly", endType = "until", until = "2027-01-15"),
            rangeStart = LocalDate.of(2027, 1, 1),
            rangeEnd = LocalDate.of(2027, 2, 28)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 8),
                LocalDate.of(2027, 1, 15)
            ),
            untilResult.map { it.occurrenceDate }
        )

        val invalidUntil = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "weekly", endType = "until", until = "2026-12-31"),
            rangeStart = LocalDate.of(2026, 12, 1),
            rangeEnd = LocalDate.of(2027, 1, 31)
        )
        assertTrue(invalidUntil.isEmpty())

        // count=4 dimulai dari 1 Jan; rentang tampilan mulai 10 Jan sehingga hanya 2 kejadian tersisa.
        val countResult = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "weekly", endType = "count", count = 4),
            rangeStart = LocalDate.of(2027, 1, 10),
            rangeEnd = LocalDate.of(2027, 3, 1)
        )
        assertEquals(
            listOf(
                LocalDate.of(2027, 1, 15),
                LocalDate.of(2027, 1, 22)
            ),
            countResult.map { it.occurrenceDate }
        )
    }

    @Test
    fun realizedDates_marksOnlyMatchingCycle() {
        val start = LocalDate.of(2027, 1, 7)
        val result = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "weekly"),
            rangeStart = LocalDate.of(2027, 1, 1),
            rangeEnd = LocalDate.of(2027, 1, 21),
            realizedDates = setOf("2027-01-14")
        )
        assertEquals(3, result.size)
        assertFalse(result[0].isRealized)
        assertTrue(result[1].isRealized)
        assertFalse(result[2].isRealized)
    }

    @Test
    fun dailyExpansion_capsAt500Steps() {
        val start = LocalDate.of(2027, 1, 1)
        val result = expand(
            startDate = start,
            rule = RepeatRuleModel(preset = "daily"),
            rangeStart = start,
            rangeEnd = start.plusDays(800)
        )
        assertEquals(500, result.size)
    }

    @Test
    fun oldRecurringRules_fastForwardBeyond500Days() {
        val today = LocalDate.of(2027, 1, 15)
        val oldStart = today.minusDays(700L)

        val daily = expand(
            startDate = oldStart,
            rule = RepeatRuleModel(preset = "daily"),
            rangeStart = today,
            rangeEnd = today.plusDays(6L)
        )
        assertEquals(7, daily.size)
        assertEquals(today, daily.first().occurrenceDate)

        val weekdays = expand(
            startDate = oldStart,
            rule = RepeatRuleModel(preset = "weekdays"),
            rangeStart = today,
            rangeEnd = today.plusDays(6L)
        )
        assertEquals(5, weekdays.size)
        assertTrue(weekdays.all { it.occurrenceDate.dayOfWeek.value in 1..5 })

        val customWeekly = expand(
            startDate = LocalDate.of(2025, 1, 6), // Senin
            rule = RepeatRuleModel(preset = "custom", freq = "weekly", interval = 1, byDay = listOf(1, 4)),
            rangeStart = today,
            rangeEnd = today.plusDays(13L)
        )
        assertEquals(4, customWeekly.size)
        assertTrue(customWeekly.all { !it.occurrenceDate.isBefore(today) })
    }

    @Test
    fun nextRelevantOccurrence_picksUnpaidOverdueOrNextUpcoming() {
        val today = LocalDate.of(2027, 1, 15)
        val monthly = RepeatRuleExpander.nextRelevantOccurrence(
            eventId = "ev-m",
            title = "Sewa",
            kind = "bill",
            amountRp = 500_000L,
            priority = 5,
            startDate = LocalDate.of(2026, 11, 10),
            repeatRule = RepeatRuleModel(preset = "monthly"),
            realizedDates = setOf("2026-11-10"),
            today = today
        )
        assertEquals(LocalDate.of(2026, 12, 10), monthly?.occurrenceDate)
        assertFalse(monthly?.isRealized ?: true)
    }

    @Test
    fun formatRepeatLabel_producesCanonicalIndonesianCopy() {
        val thuJan15 = LocalDate.of(2026, 1, 15) // Kamis
        assertEquals("Tidak berulang", RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "none")))
        assertEquals("Setiap hari", RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "daily")))
        assertEquals(
            "Setiap hari kerja (Sen–Jum)",
            RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "weekdays"))
        )
        assertEquals(
            "Setiap minggu (Kam)",
            RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "weekly"))
        )
        assertEquals(
            "Setiap 2 minggu (Kam)",
            RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "biweekly"))
        )
        assertEquals(
            "Setiap bulan (tgl 15)",
            RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "monthly"))
        )
        assertEquals(
            "Setiap tahun (15 Jan)",
            RepeatRuleExpander.formatRepeatLabel(thuJan15, RepeatRuleModel(preset = "yearly"))
        )
        assertEquals(
            "Setiap 2 minggu (Sen, Kam) • sampai 31 Mar 2027",
            RepeatRuleExpander.formatRepeatLabel(
                thuJan15,
                RepeatRuleModel(
                    preset = "custom",
                    freq = "weekly",
                    interval = 2,
                    byDay = listOf(1, 4),
                    endType = "until",
                    until = "2027-03-31"
                )
            )
        )
        assertEquals(
            "Setiap bulan (tgl 5) • 6 kali",
            RepeatRuleExpander.formatRepeatLabel(
                LocalDate.of(2027, 1, 5),
                RepeatRuleModel(preset = "monthly", endType = "count", count = 6)
            )
        )
    }
}
