/**
 * Unit test parser prompt Rupiah, tanggal relatif, horizon, dan deteksi pertanyaan ambigu.
 */
package com.cashflow.app.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPromptParserTest {
    private val today = LocalDate.of(2026, 12, 30)

    @Test
    fun parsePrompt_extractsRupiahVariantsAndDates() {
        val p1 = AgentPromptParser.parsePrompt("Bisa belanja Rp200.000 hari ini?", today)
        assertEquals(200_000L, p1.amountRp)
        assertEquals(today, p1.purchaseDate)
        assertFalse(p1.isAmbiguousPurchase)

        val p2 = AgentPromptParser.parsePrompt("Beli headset 200rb besok untuk 30 hari", today)
        assertEquals(200_000L, p2.amountRp)
        assertEquals(today.plusDays(1), p2.purchaseDate)
        assertEquals(30, p2.horizonDays)

        val p3 = AgentPromptParser.parsePrompt("Rencana belanja 1,5jt lusa", today)
        assertEquals(1_500_000L, p3.amountRp)
        assertEquals(today.plusDays(2), p3.purchaseDate)

        val p4 = AgentPromptParser.parsePrompt("Checkout 50k hari ini", today)
        assertEquals(50_000L, p4.amountRp)
    }

    @Test
    fun parsePrompt_flagsAmbiguousPurchaseWithoutFabricatingAmount() {
        val ambiguous = AgentPromptParser.parsePrompt("Bisa belanja hari ini?", today)
        assertNull(ambiguous.amountRp)
        assertTrue(ambiguous.isAmbiguousPurchase)
    }

    @Test
    fun parsePrompt_ignoresIsoDateYearWhenExtractingAmount() {
        val parsed = AgentPromptParser.parsePrompt("Tanggal 2026-12-31 bisa beli Rp200.000?", today)
        assertEquals(200_000L, parsed.amountRp)
        assertEquals(LocalDate.of(2026, 12, 31), parsed.purchaseDate)
        assertFalse(parsed.isAmbiguousPurchase)
    }

    @Test
    fun parsePrompt_isoDateWithoutAmountRemainsAmbiguous() {
        val parsed = AgentPromptParser.parsePrompt("Tanggal 2026-12-31 bisa beli barang?", today)
        assertNull(parsed.amountRp)
        assertEquals(LocalDate.of(2026, 12, 31), parsed.purchaseDate)
        assertTrue(parsed.isAmbiguousPurchase)
    }

    @Test
    fun parsePrompt_integerScalingWithoutFloatPrecisionLoss() {
        assertEquals(1_500_000L, AgentPromptParser.extractAmountRp("1,5jt"))
        assertEquals(2_250_000L, AgentPromptParser.extractAmountRp("2.25jt"))
        assertEquals(12_500L, AgentPromptParser.extractAmountRp("12,5rb"))
        assertEquals(1_250_000L, AgentPromptParser.extractAmountRp("Rp1.250.000"))
        assertNull(AgentPromptParser.extractAmountRp("Rp99999999999999999999999"))
    }

    @Test
    fun parsePrompt_doesNotFlagLedgerAgendaGoalOrDeficitIntentsAsAmbiguous() {
        val nonAmbiguous = listOf(
            "Catat makan siang Rp35.000",
            "Tandai sewa lunas",
            "Target kamera realistis nggak?",
            "Sudah bayar UKT 500rb",
            "Sudah bayar sewa",
            "Cek risiko defisit",
            "Hapus transaksi kopi"
        )
        for (prompt in nonAmbiguous) {
            val parsed = AgentPromptParser.parsePrompt(prompt, today)
            assertFalse("Should not be ambiguous: $prompt", parsed.isAmbiguousPurchase)
            assertTrue("Should detect ledger/agenda/goal intent: $prompt", parsed.isLedgerOrAgendaOrGoalIntent)
            assertFalse("Helper should agree: $prompt", AgentPromptParser.isAmbiguousPurchasePrompt(prompt))
        }
    }

    @Test
    fun parsePrompt_keepsHypotheticalPurchasesWithoutAmountAmbiguous() {
        val ambiguousPrompts = listOf(
            "Bisa beli barang hari ini?",
            "Mau checkout sepatu",
            "Pengen belanja besok"
        )
        for (prompt in ambiguousPrompts) {
            val parsed = AgentPromptParser.parsePrompt(prompt, today)
            assertNull(parsed.amountRp)
            assertTrue("Should be ambiguous: $prompt", parsed.isAmbiguousPurchase)
            assertFalse("Should not be ledger/agenda/goal intent: $prompt", parsed.isLedgerOrAgendaOrGoalIntent)
            assertTrue("Helper should agree: $prompt", AgentPromptParser.isAmbiguousPurchasePrompt(prompt))
        }
    }
}
