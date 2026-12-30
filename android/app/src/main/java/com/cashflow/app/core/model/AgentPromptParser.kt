/**
 * Parser deterministik input teks pengguna untuk nominal Rupiah, tanggal, horizon, dan pertanyaan ambigu.
 */
package com.cashflow.app.core.model

import java.time.LocalDate
import kotlin.math.roundToLong

private val ALLOWED_HORIZONS = setOf(14, 30, 60, 90)
private val PURCHASE_KEYWORD_RE =
    Regex("""\b(beli|belanja|checkout|cicil|bayar|buy|spend|purchase|ambil)\b""", RegexOption.IGNORE_CASE)
private val AMOUNT_RP_RE =
    Regex("""(?:rp\.?\s*)?(\d{1,3}(?:\.\d{3})+|\d+(?:[.,]\d+)?)\s*(juta|jt|ribu|rb|k)?\b""", RegexOption.IGNORE_CASE)
private val ISO_DATE_RE = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")
private val HORIZON_RE = Regex("""\b(14|30|60|90)\s*(?:hari|h|days?|d)\b""", RegexOption.IGNORE_CASE)

data class ParsedPromptIntent(
    val amountRp: Long?,
    val purchaseDate: LocalDate,
    val horizonDays: Int,
    val isAmbiguousPurchase: Boolean
)

object AgentPromptParser {
    fun parsePrompt(
        text: String,
        today: LocalDate,
        defaultHorizon: Int = 14
    ): ParsedPromptIntent {
        val cleaned = text.trim()
        val parsedAmount = extractAmountRp(cleaned)
        val parsedDate = extractDate(cleaned, today)
        val parsedHorizon = extractHorizon(cleaned, defaultHorizon)
        val ambiguous = parsedAmount == null && PURCHASE_KEYWORD_RE.containsMatchIn(cleaned)
        return ParsedPromptIntent(
            amountRp = parsedAmount,
            purchaseDate = parsedDate,
            horizonDays = parsedHorizon,
            isAmbiguousPurchase = ambiguous
        )
    }

    fun isAmbiguousPurchasePrompt(text: String): Boolean {
        val cleaned = text.trim()
        return extractAmountRp(cleaned) == null && PURCHASE_KEYWORD_RE.containsMatchIn(cleaned)
    }

    fun extractAmountRp(text: String): Long? {
        for (match in AMOUNT_RP_RE.findAll(text)) {
            val whole = match.value.lowercase()
            val numRaw = match.groupValues[1]
            val unit = match.groupValues[2].lowercase()
            // Abaikan angka pendek tanpa prefiks Rp atau satuan (mis. tanggal "14 hari").
            if (!whole.contains("rp") && unit.isEmpty() && !numRaw.contains('.')) {
                val plain = numRaw.toLongOrNull() ?: continue
                if (plain < 1_000L) continue
                return plain
            }
            val parsed = when (unit) {
                "juta", "jt" -> {
                    val normalized = numRaw.replace(',', '.')
                    val value = normalized.toDoubleOrNull() ?: continue
                    (value * 1_000_000.0).roundToLong()
                }
                "ribu", "rb", "k" -> {
                    val normalized = numRaw.replace(',', '.')
                    val value = normalized.toDoubleOrNull() ?: continue
                    (value * 1_000.0).roundToLong()
                }
                else -> {
                    val digitsOnly = numRaw.replace(".", "").replace(",", "")
                    digitsOnly.toLongOrNull() ?: continue
                }
            }
            if (parsed > 0L) return parsed
        }
        return null
    }

    fun extractDate(text: String, today: LocalDate): LocalDate {
        val lower = text.lowercase()
        val isoMatch = ISO_DATE_RE.find(text)
        if (isoMatch != null) {
            val parsed = runCatching { LocalDate.parse(isoMatch.groupValues[1]) }.getOrNull()
            if (parsed != null && !parsed.isBefore(today)) return parsed
        }
        return when {
            lower.contains("lusa") -> today.plusDays(2)
            lower.contains("besok") || lower.contains("tomorrow") -> today.plusDays(1)
            else -> today
        }
    }

    fun extractHorizon(text: String, defaultHorizon: Int = 14): Int {
        val match = HORIZON_RE.find(text)
        val parsed = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (parsed != null && parsed in ALLOWED_HORIZONS) {
            parsed
        } else if (defaultHorizon in ALLOWED_HORIZONS) {
            defaultHorizon
        } else {
            14
        }
    }
}
