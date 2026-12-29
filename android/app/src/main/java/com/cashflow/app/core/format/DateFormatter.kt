/**
 * Utilitas tanggal bisnis YYYY-MM-DD pada zona waktu Asia/Jakarta (WIB, UTC+7).
 */
package com.cashflow.app.core.format

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val JAKARTA_ZONE: ZoneId = ZoneId.of("Asia/Jakarta")
private val API_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val DISPLAY_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"))

object DateFormatter {
    fun todayJakarta(): LocalDate = LocalDate.now(JAKARTA_ZONE)

    fun toApiDate(date: LocalDate): String = date.format(API_DATE_FORMATTER)

    fun formatDisplay(apiDate: String): String {
        val parsed = runCatching { LocalDate.parse(apiDate, API_DATE_FORMATTER) }.getOrNull()
            ?: return apiDate
        return parsed.format(DISPLAY_DATE_FORMATTER)
    }
}
