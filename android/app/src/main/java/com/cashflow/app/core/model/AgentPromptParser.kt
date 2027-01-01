/**
 * Parser deterministik input teks pengguna untuk nominal Rupiah, tanggal, horizon, dan pertanyaan ambigu.
 */
package com.cashflow.app.core.model

import java.time.LocalDate

private val ALLOWED_HORIZONS = setOf(14, 30, 60, 90)
private val PURCHASE_KEYWORD_RE =
    Regex("""\b(beli|belanja|checkout|cicil|bayar|buy|spend|purchase|ambil)\b""", RegexOption.IGNORE_CASE)
// Pisahkan intent pencatatan buku kas, realisasi agenda, edit/hapus, dan evaluasi target/risiko agar tidak dianggap pembelian hipotetis ambigu.
private val LEDGER_AGENDA_GOAL_INTENT_RE = Regex(
    """\b(catat|tulis|rekam|simpan|hapus|delete|edit|ubah|ganti|update|perbarui|tandai|lunas|terbayar|terima|realisasi|transaksi|catatan|ledger|pemasukan|pengeluaran|tagihan|agenda|jadwal|rutin|target|goal|tabungan|setor|realistis|feasible|tercapai|risiko|defisit|minus|tekor|proyeksi|analisis|ringkasan|rekap|laporan|cek|lihat|tampilkan|berapa|sudah\s+(?:bayar|beli|transfer|setor|lunas|terima)|udah\s+(?:bayar|beli|transfer|setor|lunas|terima)|telah\s+(?:bayar|beli|transfer|setor|lunas|terima))\b""",
    RegexOption.IGNORE_CASE
)
private val AMOUNT_RP_RE =
    Regex("""(?:rp\.?\s*)?(\d{1,3}(?:\.\d{3})+|\d+(?:[.,]\d+)?)\s*(juta|jt|ribu|rb|k)?\b""", RegexOption.IGNORE_CASE)
private val ISO_DATE_RE = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")
private val HORIZON_RE = Regex("""\b(14|30|60|90)\s*(?:hari|h|days?|d)\b""", RegexOption.IGNORE_CASE)

data class ParsedPromptIntent(
    val amountRp: Long?,
    val purchaseDate: LocalDate,
    val horizonDays: Int,
    val isAmbiguousPurchase: Boolean,
    val isLedgerOrAgendaOrGoalIntent: Boolean = false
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
        val ledgerOrAgendaOrGoal = isLedgerOrAgendaOrGoalPrompt(cleaned)
        val ambiguous = parsedAmount == null &&
            !ledgerOrAgendaOrGoal &&
            PURCHASE_KEYWORD_RE.containsMatchIn(cleaned)
        return ParsedPromptIntent(
            amountRp = parsedAmount,
            purchaseDate = parsedDate,
            horizonDays = parsedHorizon,
            isAmbiguousPurchase = ambiguous,
            isLedgerOrAgendaOrGoalIntent = ledgerOrAgendaOrGoal
        )
    }

    fun isLedgerOrAgendaOrGoalPrompt(text: String): Boolean =
        LEDGER_AGENDA_GOAL_INTENT_RE.containsMatchIn(text.trim())

    fun isAmbiguousPurchasePrompt(text: String): Boolean {
        val cleaned = text.trim()
        if (extractAmountRp(cleaned) != null) return false
        if (isLedgerOrAgendaOrGoalPrompt(cleaned)) return false
        return PURCHASE_KEYWORD_RE.containsMatchIn(cleaned)
    }

    fun extractAmountRp(text: String): Long? {
        // Samarkan tanggal ISO terlebih dahulu agar tahun (mis. 2026) tidak terbaca sebagai nominal Rp.
        val sanitized = ISO_DATE_RE.replace(text, " ")
        for (match in AMOUNT_RP_RE.findAll(sanitized)) {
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
                "juta", "jt" -> parseScaledInteger(numRaw, scaleDigits = 6)
                "ribu", "rb", "k" -> parseScaledInteger(numRaw, scaleDigits = 3)
                else -> {
                    val digitsOnly = numRaw.replace(".", "").replace(",", "")
                    digitsOnly.toLongOrNull()
                }
            } ?: continue
            if (parsed > 0L) return parsed
        }
        return null
    }

    private fun parseScaledInteger(numRaw: String, scaleDigits: Int): Long? = runCatching {
        val cleaned = numRaw.trim().replace(" ", "")
        val normalized = if (scaleDigits == 3) {
            if (',' in cleaned) cleaned.replace(".", "").replace(',', '.') else cleaned.replace(",", "")
        } else {
            val withDots = cleaned.replace(',', '.')
            if (withDots.count { it == '.' } > 1) withDots.replace(".", "") else withDots
        }
        val factor = if (scaleDigits == 3) 1_000L else 1_000_000L
        if ('.' in normalized) {
            val (wholeRaw, fracRaw) = normalized.split('.', limit = 2)
            val wholeLong = if (wholeRaw.isEmpty()) 0L else wholeRaw.toLong()
            val fracLong = fracRaw.padEnd(scaleDigits, '0').take(scaleDigits).toLong()
            Math.addExact(Math.multiplyExact(wholeLong, factor), fracLong)
        } else {
            Math.multiplyExact(normalized.toLong(), factor)
        }
    }.getOrNull()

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
