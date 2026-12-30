/**
 * Pemformat mata uang Rupiah berbasis bilangan bulat Long tanpa aritmetika floating-point.
 */
package com.cashflow.app.core.format

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

private const val RUPIAH_PREFIX = "Rp"
private const val MINUS_SIGN = "−"
private val INDONESIA_SYMBOLS = DecimalFormatSymbols(Locale.forLanguageTag("id-ID")).apply {
    groupingSeparator = '.'
}

object RupiahFormatter {
    fun format(amountRp: Long): String {
        val formattedAbs = formatDigits(abs(amountRp))
        return if (amountRp < 0L) {
            "$MINUS_SIGN$RUPIAH_PREFIX$formattedAbs"
        } else {
            "$RUPIAH_PREFIX$formattedAbs"
        }
    }

    fun formatDigits(amountRp: Long): String {
        val formatter = DecimalFormat("#,##0", INDONESIA_SYMBOLS)
        return formatter.format(abs(amountRp))
    }
}
