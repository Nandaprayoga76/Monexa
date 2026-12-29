/**
 * ViewModel MVVM untuk memuat transaksi, agenda, dan rencana tersimpan (Hari 7).
 */
package com.cashflow.app.ui.screens.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.data.repository.CashflowRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LedgerViewModel(
    private val cashflowRepository: CashflowRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(LedgerUiState())
    val uiState: StateFlow<LedgerUiState> = _uiState.asStateFlow()

    init {
        refreshLedger()
    }

    fun refreshLedger() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            cashflowRepository.fetchState()
                .onSuccess { state ->
                    _uiState.update {
                        it.copy(
                            version = state.version,
                            transactions = state.transactions,
                            agendaEvents = state.agendaEvents,
                            savedPlans = state.savedPlans,
                            isLoading = false
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Gagal memuat buku besar."
                        )
                    }
                }
        }
    }

    companion object {
        fun provideFactory(
            cashflowRepository: CashflowRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LedgerViewModel(cashflowRepository) as T
            }
        }
    }
}
