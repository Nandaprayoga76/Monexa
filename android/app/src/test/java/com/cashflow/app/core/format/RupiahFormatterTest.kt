/**
 * Unit test pemformat Rupiah menggunakan nilai referensi kanonik F01.
 */
package com.cashflow.app.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class RupiahFormatterTest {
    @Test
    fun format_canonicalF01Amounts_matchIndonesianNotation() {
        assertEquals("Rp500.000", RupiahFormatter.format(500_000L))
        assertEquals("Rp100.000", RupiahFormatter.format(100_000L))
        assertEquals("Rp50.000", RupiahFormatter.format(50_000L))
        assertEquals("−Rp50.000", RupiahFormatter.format(-50_000L))
        assertEquals("Rp0", RupiahFormatter.format(0L))
    }
}
