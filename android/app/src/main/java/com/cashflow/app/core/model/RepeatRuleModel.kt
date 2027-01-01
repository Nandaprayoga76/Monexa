/**
 * Model aturan pengulangan agenda bergaya Google Calendar dan ekspander deterministik selaras backend.
 */
package com.cashflow.app.core.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val MAX_EXPANSION_STEPS = 500
private const val MIN_INTERVAL = 1
private const val MAX_INTERVAL = 99
private const val MIN_COUNT = 1
private const val MAX_COUNT = 365
private const val DEFAULT_COUNT = 5

private val API_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

// Indeks 0=Minggu .. 6=Sabtu agar konsisten dengan kontrak backend engine.py dan JS getUTCDay().
val DOW_SHORT_LABELS: List<String> = listOf("Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab")
val DOW_INITIAL_LABELS: List<String> = listOf("M", "S", "S", "R", "K", "J", "S")
val DOW_FULL_LABELS: List<String> = listOf("Minggu", "Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu")
val MONTH_SHORT_LABELS: List<String> = listOf(
    "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
    "Jul", "Agu", "Sep", "Okt", "Nov", "Des"
)
val MONTH_FULL_LABELS: List<String> = listOf(
    "Januari", "Februari", "Maret", "April", "Mei", "Juni",
    "Juli", "Agustus", "September", "Oktober", "November", "Desember"
)

private val VALID_FREQS: Set<String> = setOf("daily", "weekly", "monthly", "yearly")
private val VALID_END_TYPES: Set<String> = setOf("never", "until", "count")
private val FREQ_UNIT_LABELS: Map<String, String> = mapOf(
    "daily" to "hari",
    "weekly" to "minggu",
    "monthly" to "bulan",
    "yearly" to "tahun"
)

data class RepeatRuleModel(
    val preset: String = "none",
    val freq: String = "weekly",
    val interval: Int = 1,
    val byDay: List<Int> = emptyList(),
    val endType: String = "never",
    val until: String? = null,
    val count: Int? = null
)

data class AgendaOccurrenceItem(
    val eventId: String,
    val title: String,
    val kind: String,
    val amountRp: Long,
    val priority: Int,
    val occurrenceDate: LocalDate,
    val isRealized: Boolean,
    val repeatRule: RepeatRuleModel
)

object RepeatRuleExpander {
    fun dayOfWeekIndex(date: LocalDate): Int = date.dayOfWeek.value % 7

    fun formatMonthYear(year: Int, monthValue: Int): String {
        val monthName = MONTH_FULL_LABELS[(monthValue - 1).coerceIn(0, 11)]
        return "$monthName $year"
    }

    fun formatShortDate(date: LocalDate): String {
        val monthName = MONTH_SHORT_LABELS[date.monthValue - 1]
        return "${date.dayOfMonth} $monthName ${date.year}"
    }

    fun formatFullDate(date: LocalDate): String {
        val monthName = MONTH_FULL_LABELS[date.monthValue - 1]
        return "${date.dayOfMonth} $monthName ${date.year}"
    }

    fun normalize(startDate: LocalDate, rule: RepeatRuleModel): RepeatRuleModel {
        val startDow = dayOfWeekIndex(startDate)
        val preset = rule.preset.ifBlank { "none" }
        val normalizedFreq = when {
            preset == "daily" -> "daily"
            preset == "monthly" -> "monthly"
            preset == "yearly" -> "yearly"
            preset == "biweekly" || preset == "weekly" || preset == "weekdays" -> "weekly"
            rule.freq in VALID_FREQS -> rule.freq
            else -> "weekly"
        }
        val normalizedInterval = rule.interval.coerceIn(MIN_INTERVAL, MAX_INTERVAL)
        val normalizedByDay = rule.byDay
            .filter { it in 0..6 }
            .distinct()
            .sorted()
            .ifEmpty { listOf(startDow) }
        val normalizedEndType = if (preset == "none" || rule.endType !in VALID_END_TYPES) {
            "never"
        } else {
            rule.endType
        }
        val normalizedUntil = if (normalizedEndType == "until") {
            rule.until?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val normalizedCount = if (normalizedEndType == "count") {
            (rule.count ?: DEFAULT_COUNT).coerceIn(MIN_COUNT, MAX_COUNT)
        } else {
            null
        }
        return RepeatRuleModel(
            preset = preset,
            freq = normalizedFreq,
            interval = if (preset == "biweekly") 2 else normalizedInterval,
            byDay = normalizedByDay,
            endType = normalizedEndType,
            until = normalizedUntil,
            count = normalizedCount
        )
    }

    fun expandOccurrences(
        eventId: String,
        title: String,
        kind: String,
        amountRp: Long,
        priority: Int,
        startDate: LocalDate,
        repeatRule: RepeatRuleModel,
        realizedDates: Set<String>,
        rangeStart: LocalDate,
        rangeEnd: LocalDate
    ): List<AgendaOccurrenceItem> {
        if (rangeEnd.isBefore(rangeStart)) return emptyList()
        val rule = normalize(startDate, repeatRule)

        if (rule.preset == "none") {
            return if (!startDate.isBefore(rangeStart) && !startDate.isAfter(rangeEnd)) {
                listOf(
                    AgendaOccurrenceItem(
                        eventId = eventId,
                        title = title,
                        kind = kind,
                        amountRp = amountRp,
                        priority = priority,
                        occurrenceDate = startDate,
                        isRealized = realizedDates.contains(startDate.format(API_DATE_FORMATTER)),
                        repeatRule = rule
                    )
                )
            } else {
                emptyList()
            }
        }

        val untilDate = if (rule.endType == "until") {
            parseIsoDateOrNull(rule.until) ?: return emptyList()
        } else {
            null
        }
        if (untilDate != null && untilDate.isBefore(startDate)) return emptyList()

        val hardEnd = if (untilDate != null && untilDate.isBefore(rangeEnd)) untilDate else rangeEnd
        val maxCount = if (rule.endType == "count") rule.count ?: DEFAULT_COUNT else Int.MAX_VALUE
        val results = mutableListOf<AgendaOccurrenceItem>()
        var totalCount = 0

        fun visit(occDate: LocalDate): Boolean {
            if (occDate.isBefore(startDate)) return true
            if (untilDate != null && occDate.isAfter(untilDate)) return false
            totalCount += 1
            if (!occDate.isBefore(rangeStart) && !occDate.isAfter(hardEnd)) {
                val iso = occDate.format(API_DATE_FORMATTER)
                results.add(
                    AgendaOccurrenceItem(
                        eventId = eventId,
                        title = title,
                        kind = kind,
                        amountRp = amountRp,
                        priority = priority,
                        occurrenceDate = occDate,
                        isRealized = realizedDates.contains(iso),
                        repeatRule = rule
                    )
                )
            }
            return totalCount < maxCount && !occDate.isAfter(hardEnd)
        }

        when {
            rule.preset == "daily" || (rule.preset == "custom" && rule.freq == "daily") -> {
                val stepDays = (if (rule.preset == "daily") 1 else rule.interval).toLong()
                var current = startDate
                for (step in 0 until MAX_EXPANSION_STEPS) {
                    if (current.isAfter(hardEnd) || !visit(current)) break
                    current = current.plusDays(stepDays)
                }
            }

            rule.preset == "weekdays" -> {
                var current = startDate
                for (step in 0 until MAX_EXPANSION_STEPS) {
                    if (current.isAfter(hardEnd)) break
                    val dow = dayOfWeekIndex(current)
                    if (dow in 1..5 && !visit(current)) break
                    current = current.plusDays(1L)
                }
            }

            rule.preset == "weekly" || rule.preset == "biweekly" || (rule.preset == "custom" && rule.freq == "weekly") -> {
                val weekInterval = when (rule.preset) {
                    "weekly" -> 1L
                    "biweekly" -> 2L
                    else -> rule.interval.toLong()
                }
                val startDow = dayOfWeekIndex(startDate)
                val targetDays = if (rule.preset == "custom") rule.byDay else listOf(startDow)
                var weekStart = startDate.minusDays(startDow.toLong())
                var stop = false
                for (week in 0 until MAX_EXPANSION_STEPS) {
                    if (stop || (week > 0 && weekStart.isAfter(hardEnd))) break
                    for (dayIdx in targetDays) {
                        val occDate = weekStart.plusDays(dayIdx.toLong())
                        if (!visit(occDate)) {
                            stop = true
                            break
                        }
                    }
                    weekStart = weekStart.plusDays(7L * weekInterval)
                }
            }

            rule.preset == "monthly" || (rule.preset == "custom" && rule.freq == "monthly") -> {
                val monthStep = (if (rule.preset == "monthly") 1 else rule.interval).toLong()
                for (i in 0 until MAX_EXPANSION_STEPS) {
                    // Dihitung langsung dari startDate agar tgl 31 tetap terjaga setelah bulan pendek (mis. Feb 28).
                    val occDate = startDate.plusMonths(i.toLong() * monthStep)
                    if (occDate.isAfter(hardEnd) || !visit(occDate)) break
                }
            }

            rule.preset == "yearly" || (rule.preset == "custom" && rule.freq == "yearly") -> {
                val yearStep = (if (rule.preset == "yearly") 1 else rule.interval).toLong()
                for (i in 0 until MAX_EXPANSION_STEPS) {
                    // Dihitung langsung dari startDate agar 29 Feb kembali pada tahun kabisat berikutnya.
                    val occDate = startDate.plusYears(i.toLong() * yearStep)
                    if (occDate.isAfter(hardEnd) || !visit(occDate)) break
                }
            }
        }

        return results.sortedBy { it.occurrenceDate }
    }

    fun formatRepeatLabel(startDate: LocalDate, rule: RepeatRuleModel): String {
        val normalized = normalize(startDate, rule)
        if (normalized.preset == "none") return "Tidak berulang"

        val dowShort = DOW_SHORT_LABELS[dayOfWeekIndex(startDate)]
        val dayOfMonth = startDate.dayOfMonth
        val monthShort = MONTH_SHORT_LABELS[startDate.monthValue - 1]

        val base = when (normalized.preset) {
            "daily" -> "Setiap hari"
            "weekdays" -> "Setiap hari kerja (Sen–Jum)"
            "weekly" -> "Setiap minggu ($dowShort)"
            "biweekly" -> "Setiap 2 minggu ($dowShort)"
            "monthly" -> "Setiap bulan (tgl $dayOfMonth)"
            "yearly" -> "Setiap tahun ($dayOfMonth $monthShort)"
            else -> {
                val unit = FREQ_UNIT_LABELS[normalized.freq] ?: "minggu"
                val prefix = if (normalized.interval == 1) {
                    "Setiap $unit"
                } else {
                    "Setiap ${normalized.interval} $unit"
                }
                when (normalized.freq) {
                    "weekly" -> {
                        val daysText = normalized.byDay.joinToString(", ") { DOW_SHORT_LABELS[it] }
                        "$prefix ($daysText)"
                    }
                    "monthly" -> "$prefix (tgl $dayOfMonth)"
                    "yearly" -> "$prefix ($dayOfMonth $monthShort)"
                    else -> prefix
                }
            }
        }

        val suffix = when (normalized.endType) {
            "until" -> {
                val parsedUntil = parseIsoDateOrNull(normalized.until)
                if (parsedUntil != null) " • sampai ${formatShortDate(parsedUntil)}" else ""
            }
            "count" -> {
                if (normalized.count != null) " • ${normalized.count} kali" else ""
            }
            else -> ""
        }
        return "$base$suffix"
    }

    private fun parseIsoDateOrNull(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(raw.trim(), API_DATE_FORMATTER) }.getOrNull()
    }
}
