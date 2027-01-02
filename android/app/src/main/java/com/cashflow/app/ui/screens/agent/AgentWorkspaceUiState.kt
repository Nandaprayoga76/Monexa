/**
 * State UI untuk ruang kerja Agen v2.0: thread multi-turn, Consent Gate sesi,
 * Glass-Box, Digital Twin, kartu rencana, dan kartu draf mutasi.
 */
package com.cashflow.app.ui.screens.agent

import com.cashflow.app.core.model.DigitalTwinChartModel
import com.cashflow.app.core.model.MutationDraftPayloadModel
import com.cashflow.app.core.model.ProposalOptionModel
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.AgentTraceStepDto
import com.cashflow.app.data.remote.dto.UiContextDto

data class ConsentDraft(
    val goalText: String,
    val horizonDays: Int,
    val purchaseAmountRp: Long? = null,
    val purchaseDate: String? = null,
    val parentRunId: String? = null,
    val userConstraint: String? = null,
    val uiContext: UiContextDto? = null
)

data class PendingApprovalConfirmation(
    val proposalId: String,
    val proposalVersion: Int,
    val option: ProposalOptionModel,
    val idempotencyKey: String
)

data class AgentWorkspaceUiState(
    val composerText: String = "",
    val lastUserQuestion: String = "",
    val assistantMessage: String? = null,
    val horizonDays: Int = 14,
    val dismissedWatchdogVersion: Int? = null,
    val activeThreadId: String? = null,
    val threadRuns: List<AgentRunDetailResponseDto> = emptyList(),
    val isLoadingThread: Boolean = false,
    val pendingConsentDraft: ConsentDraft? = null,
    val isRunning: Boolean = false,
    val isFallbackMode: Boolean = false,
    val activeRunId: String? = null,
    val activeRunMode: String? = null,
    val activeRunStatus: String? = null,
    val activeRunLatencyMs: Int = 0,
    val traceSteps: List<AgentTraceStepDto> = emptyList(),
    val activeChart: DigitalTwinChartModel? = null,
    val activeProposalId: String? = null,
    val activeProposalVersion: Int? = null,
    val activeProposalType: String = "plan",
    val activeProposalStatus: String? = null,
    val activeDraftPayload: MutationDraftPayloadModel? = null,
    val options: List<ProposalOptionModel> = emptyList(),
    val selectedOptionId: String? = null,
    val noSafeBreachDate: String? = null,
    val noSafeShortfallRp: Long = 0L,
    val isStaleOrExpired: Boolean = false,
    val showChartDetailsSheet: Boolean = false,
    val showCounterSheet: Boolean = false,
    val counterConstraintInput: String = "",
    val pendingApproval: PendingApprovalConfirmation? = null,
    val isSubmittingDecision: Boolean = false,
    val feedbackMessage: String? = null,
    val isErrorFeedback: Boolean = false
)
