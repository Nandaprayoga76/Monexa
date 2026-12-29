/**
 * ViewModel MVVM untuk memuat ringkasan state arus kas pada Agent Workspace.
 */
package com.cashflow.app.ui.screens.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.data.repository.CashflowRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class WorkspaceViewModel(
    private val cashflowRepository: CashflowRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(WorkspaceUiState())
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    init {
        refreshState()
    }

    fun onCommandInputChange(value: String) {
        _uiState.update { it.copy(commandInput = value) }
    }

    fun refreshState() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            cashflowRepository.fetchState()
                .onSuccess { state ->
                    _uiState.update {
                        it.copy(
                            version = state.version,
                            actualBalanceRp = state.actualBalanceRp,
                            reserveRp = state.reserveRp,
                            watchdogAlert = state.watchdogAlert,
                            pendingRunId = state.pendingRunId,
                            isLoading = false
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Gagal memuat status arus kas."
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
                return WorkspaceViewModel(cashflowRepository) as T
            }
        }
    }
}
