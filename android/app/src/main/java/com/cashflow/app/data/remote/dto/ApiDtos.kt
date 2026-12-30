/**
 * DTO Kotlinx Serialization yang selaras dengan kontrak Pydantic di backend/core/schemas.py.
 */
package com.cashflow.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    @SerialName("is_demo") val isDemo: Boolean
)

@Serializable
data class LoginRequestDto(
    val username: String,
    val password: String
)

@Serializable
data class RegisterRequestDto(
    val username: String,
    val password: String,
    @SerialName("confirm_password") val confirmPassword: String
)

@Serializable
data class RefreshRequestDto(
    @SerialName("refresh_token") val refreshToken: String
)

@Serializable
data class LogoutRequestDto(
    @SerialName("refresh_token") val refreshToken: String? = null
)

@Serializable
data class TokenPairDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String = "bearer",
    @SerialName("expires_in") val expiresIn: Int,
    val user: UserDto
)

@Serializable
data class MessageDto(
    val message: String
)

@Serializable
data class TransactionDto(
    val id: String,
    @SerialName("tx_type") val txType: String,
    @SerialName("amount_rp") val amountRp: Long,
    val category: String,
    @SerialName("tx_date") val txDate: String,
    val note: String,
    @SerialName("dedup_hash") val dedupHash: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class AgendaEventDto(
    val id: String,
    val kind: String,
    val title: String,
    @SerialName("amount_rp") val amountRp: Long,
    @SerialName("due_date") val dueDate: String,
    val priority: Int,
    val recurrence: String,
    @SerialName("realized_tx_id") val realizedTxId: String? = null,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class SavedPlanDto(
    val id: String,
    @SerialName("proposal_id") val proposalId: String,
    @SerialName("option_id") val optionId: String,
    @SerialName("action_type") val actionType: String,
    @SerialName("cap_rp") val capRp: Long? = null,
    @SerialName("target_date") val targetDate: String,
    @SerialName("deferred_goals_json") val deferredGoals: List<String> = emptyList(),
    @SerialName("applied_at") val appliedAt: String
)

@Serializable
data class WatchdogAlertDto(
    val severity: String,
    val reason: String,
    val message: String,
    @SerialName("first_breach_date") val firstBreachDate: String? = null,
    @SerialName("max_shortfall_rp") val maxShortfallRp: Long = 0L,
    @SerialName("overdue_income_count") val overdueIncomeCount: Int = 0
)

@Serializable
data class StateDto(
    val today: String,
    val version: Int,
    @SerialName("opening_rp") val openingRp: Long,
    @SerialName("actual_balance_rp") val actualBalanceRp: Long,
    @SerialName("reserve_rp") val reserveRp: Long,
    @SerialName("watchdog_alert") val watchdogAlert: WatchdogAlertDto? = null,
    val transactions: List<TransactionDto> = emptyList(),
    @SerialName("agenda_events") val agendaEvents: List<AgendaEventDto> = emptyList(),
    @SerialName("saved_plans") val savedPlans: List<SavedPlanDto> = emptyList(),
    @SerialName("baseline_projection") val baselineProjection: JsonObject = JsonObject(emptyMap()),
    @SerialName("pending_run_id") val pendingRunId: String? = null,
    val message: String? = null
)

@Serializable
data class MutateRequestDto(
    val operation: String,
    @SerialName("expected_version") val expectedVersion: Int,
    @SerialName("tx_type") val txType: String? = null,
    @SerialName("amount_rp") val amountRp: Long? = null,
    val category: String? = null,
    @SerialName("tx_date") val txDate: String? = null,
    val note: String? = null,
    @SerialName("transaction_id") val transactionId: String? = null,
    @SerialName("opening_rp") val openingRp: Long? = null,
    @SerialName("reserve_rp") val reserveRp: Long? = null,
    @SerialName("agenda_event_id") val agendaEventId: String? = null,
    val kind: String? = null,
    val title: String? = null,
    @SerialName("due_date") val dueDate: String? = null,
    val priority: Int? = null,
    val recurrence: String? = null
)

@Serializable
data class MutateResponseDto(
    val operation: String,
    val version: Int,
    @SerialName("actual_balance_rp") val actualBalanceRp: Long,
    @SerialName("opening_rp") val openingRp: Long,
    @SerialName("reserve_rp") val reserveRp: Long,
    @SerialName("duplicate_warning") val duplicateWarning: Boolean = false,
    @SerialName("created_id") val createdId: String? = null,
    @SerialName("stale_proposals_marked") val staleProposalsMarked: Int = 0,
    val message: String
)

@Serializable
data class PlanRequestDto(
    @SerialName("amount_rp") val amountRp: Long,
    @SerialName("purchase_date") val purchaseDate: String,
    @SerialName("horizon_days") val horizonDays: Int = 14,
    @SerialName("expected_version") val expectedVersion: Int,
    @SerialName("user_constraint") val userConstraint: String? = null
)

@Serializable
data class PlanResponseDto(
    val mode: String,
    @SerialName("run_id") val runId: String,
    @SerialName("proposal_id") val proposalId: String,
    @SerialName("state_version") val stateVersion: Int,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("first_breach_date") val firstBreachDate: String? = null,
    @SerialName("max_shortfall_rp") val maxShortfallRp: Long = 0L,
    val baseline: JsonObject = JsonObject(emptyMap()),
    val options: List<JsonObject> = emptyList(),
    val notice: String
)

@Serializable
data class DecisionRequestDto(
    @SerialName("proposal_id") val proposalId: String,
    @SerialName("proposal_version") val proposalVersion: Int,
    @SerialName("expected_version") val expectedVersion: Int,
    @SerialName("option_id") val optionId: String? = null,
    val decision: String
)

@Serializable
data class DecisionResponseDto(
    val decision: String,
    @SerialName("proposal_id") val proposalId: String,
    @SerialName("proposal_status") val proposalStatus: String,
    val version: Int,
    @SerialName("actual_balance_rp") val actualBalanceRp: Long,
    @SerialName("saved_plan_id") val savedPlanId: String? = null,
    @SerialName("cap_rp") val capRp: Long? = null,
    @SerialName("target_date") val targetDate: String? = null,
    @SerialName("deferred_goals") val deferredGoals: List<String> = emptyList(),
    val message: String
)

@Serializable
data class AgentRunCreateRequestDto(
    @SerialName("goal_text") val goalText: String,
    @SerialName("llm_consent") val llmConsent: Boolean,
    @SerialName("expected_version") val expectedVersion: Int,
    @SerialName("parent_run_id") val parentRunId: String? = null,
    @SerialName("user_constraint") val userConstraint: String? = null,
    @SerialName("horizon_days") val horizonDays: Int = 14,
    @SerialName("purchase_amount_rp") val purchaseAmountRp: Long? = null,
    @SerialName("purchase_date") val purchaseDate: String? = null
)

@Serializable
data class AgentRunStartResponseDto(
    val id: String,
    @SerialName("run_id") val runId: String,
    @SerialName("parent_run_id") val parentRunId: String? = null,
    @SerialName("state_version") val stateVersion: Int,
    val mode: String,
    val status: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class AgentTraceStepDto(
    val step: String,
    val status: String,
    val summary: String
)

@Serializable
data class ProposalDto(
    val id: String,
    @SerialName("run_id") val runId: String,
    @SerialName("state_version") val stateVersion: Int,
    val status: String,
    @SerialName("expires_at") val expiresAt: String,
    val options: List<JsonObject> = emptyList()
)

@Serializable
data class AgentRunDetailResponseDto(
    val id: String,
    @SerialName("run_id") val runId: String,
    @SerialName("parent_run_id") val parentRunId: String? = null,
    @SerialName("state_version") val stateVersion: Int,
    @SerialName("goal_text") val goalText: String,
    @SerialName("user_constraint") val userConstraint: String? = null,
    val mode: String,
    val status: String,
    @SerialName("trace_json") val traceJson: List<AgentTraceStepDto> = emptyList(),
    @SerialName("chart_json") val chartJson: JsonObject = JsonObject(emptyMap()),
    @SerialName("assistant_message") val assistantMessage: String = "",
    @SerialName("latency_ms") val latencyMs: Int = 0,
    @SerialName("created_at") val createdAt: String,
    val proposal: ProposalDto? = null
)

@Serializable
data class ApiErrorDto(
    val code: String? = null,
    val detail: String? = null
)
