/**
 * Representasi state UI untuk layar utama Agent Workspace.
 */
package com.cashflow.app.ui.screens.workspace

import com.cashflow.app.data.remote.dto.WatchdogAlertDto

data class WorkspaceUiState(
    val version: Int = 1,
    val actualBalanceRp: Long = 0L,
    val reserveRp: Long = 0L,
    val watchdogAlert: WatchdogAlertDto? = null,
    val commandInput: String = "",
    val pendingRunId: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)
