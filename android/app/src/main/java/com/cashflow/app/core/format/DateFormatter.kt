/**
 * Utilitas tanggal bisnis YYYY-MM-DD pada zona waktu Asia/Jakarta (WIB, UTC+7).
 */
package com.cashflow.app.core.format

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val JAKARTA_ZONE: ZoneId = ZoneId.of("Asia/Jakarta")
private val API_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val DISPLAY_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"))
private val DISPLAY_DATETIME_WIB_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy · HH.mm", Locale.forLanguageTag("id-ID"))
private val DISPLAY_TIME_WIB_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH.mm", Locale.forLanguageTag("id-ID"))

object DateFormatter {
    fun todayJakarta(): LocalDate = LocalDate.now(JAKARTA_ZONE)

    fun toApiDate(date: LocalDate): String = date.format(API_DATE_FORMATTER)

    fun formatDisplay(apiDate: String): String {
        val parsed = runCatching { LocalDate.parse(apiDate, API_DATE_FORMATTER) }.getOrNull()
            ?: return apiDate
        return parsed.format(DISPLAY_DATE_FORMATTER)
    }

    fun formatWibDateTime(isoUtcTimestamp: String): String {
        val instant = runCatching { Instant.parse(isoUtcTimestamp) }.getOrNull()
            ?: return isoUtcTimestamp
        return "${instant.atZone(JAKARTA_ZONE).format(DISPLAY_DATETIME_WIB_FORMATTER)} WIB"
    }

    fun formatWibTimeOnly(isoUtcTimestamp: String): String {
        val instant = runCatching { Instant.parse(isoUtcTimestamp) }.getOrNull()
            ?: return "—"
        return instant.atZone(JAKARTA_ZONE).format(DISPLAY_TIME_WIB_FORMATTER)
    }

    fun formatNowWibTime(): String {
        return Instant.now().atZone(JAKARTA_ZONE).format(DISPLAY_TIME_WIB_FORMATTER)
    }

    fun formatShortDayLabel(todayIso: String, targetIso: String): String {
        val today = runCatching { LocalDate.parse(todayIso, API_DATE_FORMATTER) }.getOrNull()
            ?: return targetIso
        val target = runCatching { LocalDate.parse(targetIso, API_DATE_FORMATTER) }.getOrNull()
            ?: return targetIso
        val diff = ChronoUnit.DAYS.between(today, target)
        return when {
            diff == 0L -> "H"
            diff > 0L -> "H+$diff"
            else -> "H$diff"
        }
    }
}
