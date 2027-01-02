/**
 * Unit test perhitungan ringkasan kategori, label total, dan arus kas bersih tab Catatan.
 */
package com.cashflow.app.ui.screens.notes

import com.cashflow.app.ui.preview.PreviewCategory
import com.cashflow.app.ui.preview.PreviewTransaction
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NotesSummaryTest {
    private val sampleDate: LocalDate = LocalDate.of(2026, 12, 28)

    private val mixedRows = listOf(
        row(id = "tx-1", title = "Makan siang", amountRp = 50_000L, category = PreviewCategory.MAKAN, isIncome = false),
        row(id = "tx-2", title = "Ojek", amountRp = 25_000L, category = PreviewCategory.TRANSPORT, isIncome = false),
        row(id = "tx-3", title = "Honor proyek", amountRp = 300_000L, category = PreviewCategory.PEMASUKAN, isIncome = true)
    )

    @Test
    fun allFilterSumsExpensesOnlyAndUsesExpenseLabel() {
        val summary = computeNotesSummary(
            allForDate = mixedRows,
            typeFilter = TxTypeFilter.ALL,
            categoryFilter = null
        )

        assertEquals(3, summary.filteredList.size)
        assertEquals(2, summary.summaryList.size)
        assertEquals(75_000L, summary.totalRp)
        assertEquals(NotesTotalLabelKind.EXPENSE, summary.labelKind)
        assertFalse(summary.categoryTotals.any { it.key == PreviewCategory.PEMASUKAN })
        assertEquals(PreviewCategory.MAKAN, summary.categoryTotals.first().key)
    }

    @Test
    fun incomeFilterIsReachableAndUsesIncomeLabel() {
        val summary = computeNotesSummary(
            allForDate = mixedRows,
            typeFilter = TxTypeFilter.INCOME,
            categoryFilter = null
        )

        assertEquals(1, summary.filteredList.size)
        assertEquals(300_000L, summary.totalRp)
        assertEquals(NotesTotalLabelKind.INCOME, summary.labelKind)
    }

    @Test
    fun expenseFilterUsesFilteredLabel() {
        val summary = computeNotesSummary(
            allForDate = mixedRows,
            typeFilter = TxTypeFilter.EXPENSE,
            categoryFilter = null
        )

        assertEquals(2, summary.filteredList.size)
        assertEquals(75_000L, summary.totalRp)
        assertEquals(NotesTotalLabelKind.FILTERED, summary.labelKind)
    }

    @Test
    fun categoryFilterOverridesLabelToFiltered() {
        val summary = computeNotesSummary(
            allForDate = mixedRows,
            typeFilter = TxTypeFilter.ALL,
            categoryFilter = PreviewCategory.PEMASUKAN
        )

        assertEquals(1, summary.filteredList.size)
        assertEquals(300_000L, summary.totalRp)
        assertEquals(NotesTotalLabelKind.FILTERED, summary.labelKind)
    }

    @Test
    fun cashflowSummaryComputesMixedPositiveNet() {
        val cashflow = computeNotesCashflowSummary(mixedRows)

        assertEquals(300_000L, cashflow.totalIncomeRp)
        assertEquals(75_000L, cashflow.totalExpenseRp)
        assertEquals(225_000L, cashflow.netCashflowRp)
    }

    @Test
    fun cashflowSummaryHandlesNegativeNet() {
        val deficitRows = listOf(
            row(id = "tx-1", title = "Sewa kost", amountRp = 350_000L, category = PreviewCategory.TAGIHAN, isIncome = false),
            row(id = "tx-2", title = "Uang saku", amountRp = 150_000L, category = PreviewCategory.PEMASUKAN, isIncome = true)
        )

        val cashflow = computeNotesCashflowSummary(deficitRows)

        assertEquals(150_000L, cashflow.totalIncomeRp)
        assertEquals(350_000L, cashflow.totalExpenseRp)
        assertEquals(-200_000L, cashflow.netCashflowRp)
    }

    @Test
    fun cashflowSummaryHandlesEmptyList() {
        val cashflow = computeNotesCashflowSummary(emptyList())

        assertEquals(0L, cashflow.totalIncomeRp)
        assertEquals(0L, cashflow.totalExpenseRp)
        assertEquals(0L, cashflow.netCashflowRp)
    }

    @Test
    fun searchQueryFiltersCategoryTotalsAndTotal() {
        val summary = computeNotesSummary(
            allForDate = mixedRows,
            typeFilter = TxTypeFilter.ALL,
            categoryFilter = null,
            searchQuery = "ojek"
        )

        assertEquals(1, summary.filteredList.size)
        assertEquals(25_000L, summary.totalRp)
        assertEquals(listOf(PreviewCategory.TRANSPORT), summary.categoryTotals.map { it.key })
    }

    private fun row(
        id: String,
        title: String,
        amountRp: Long,
        category: PreviewCategory,
        isIncome: Boolean
    ): LiveTransactionRow = LiveTransactionRow(
        backendId = id,
        createdAtIso = "2026-12-28T05:30:00Z",
        preview = PreviewTransaction(
            id = id.hashCode(),
            title = title,
            amountRp = amountRp,
            category = category,
            date = sampleDate,
            timeWib = "12.30",
            note = "",
            isIncome = isIncome
        )
    )
}
