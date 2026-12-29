/**
 * ViewModel MVVM untuk polling trace agen dan pengiriman keputusan (Hari 6–7).
 */
package com.cashflow.app.ui.screens.execution

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.cashflow.app.data.repository.CashflowRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ExecutionViewModel(
    runId: String,
    @Suppress("unused") private val cashflowRepository: CashflowRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(ExecutionUiState(runId = runId))
    val uiState: StateFlow<ExecutionUiState> = _uiState.asStateFlow()

    companion object {
        fun provideFactory(
            runId: String,
            cashflowRepository: CashflowRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ExecutionViewModel(runId, cashflowRepository) as T
            }
        }
    }
}
