/**
 * Unit test pemformatan waktu WIB untuk timestamp UTC dari backend.
 */
package com.cashflow.app.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class DateFormatterTest {
    @Test
    fun formatWibTimeOnlyConvertsUtcToJakartaTime() {
        assertEquals("12.30", DateFormatter.formatWibTimeOnly("2026-12-28T05:30:00Z"))
        assertEquals("01.05", DateFormatter.formatWibTimeOnly("2026-12-28T18:05:00Z"))
    }

    @Test
    fun formatWibTimeOnlyFallsBackOnInvalidOrBlankInput() {
        assertEquals("—", DateFormatter.formatWibTimeOnly(""))
        assertEquals("—", DateFormatter.formatWibTimeOnly("not-a-timestamp"))
    }
}
