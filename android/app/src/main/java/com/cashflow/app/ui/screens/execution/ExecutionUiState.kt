/**
 * Representasi state UI untuk layar Eksekusi Glass-Box dan Negosiasi.
 */
package com.cashflow.app.ui.screens.execution

data class ExecutionUiState(
    val runId: String,
    val isPolling: Boolean = false,
    val isFallbackMode: Boolean = false,
    val errorMessage: String? = null
)
