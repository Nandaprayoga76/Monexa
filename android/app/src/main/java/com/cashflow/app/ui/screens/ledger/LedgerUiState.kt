/**
 * Representasi state UI untuk layar Buku Besar dan Agenda.
 */
package com.cashflow.app.ui.screens.ledger

import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.SavedPlanDto
import com.cashflow.app.data.remote.dto.TransactionDto

data class LedgerUiState(
    val version: Int = 1,
    val transactions: List<TransactionDto> = emptyList(),
    val agendaEvents: List<AgendaEventDto> = emptyList(),
    val savedPlans: List<SavedPlanDto> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)
