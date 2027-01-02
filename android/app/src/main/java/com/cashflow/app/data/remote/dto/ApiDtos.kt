/**
 * DTO Kotlinx Serialization yang selaras dengan kontrak Pydantic v2.0 di backend/core/schemas.py.
 */
package com.cashflow.app.data.remote.dto

import com.cashflow.app.core.model.RepeatRuleModel
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    @SerialName("is_demo") val isDemo: Boolean,
    @SerialName("display_name") val displayName: String = ""
)

@Serializable
data class PreferencesDto(
    @SerialName("use_history") val useHistory: Boolean = true,
    @SerialName("behavior_period_days") val behaviorPeriodDays: Int = 14,
    @SerialName("ai_consent_granted") val aiConsentGranted: Boolean = false
)

@Serializable
data class RepeatRuleDto(
    val preset: String = "none",
    val freq: String = "weekly",
    val interval: Int = 1,
    @SerialName("by_day") val byDay: List<Int> = emptyList(),
    @SerialName("end_type") val endType: String = "never",
    val until: String? = null,
    val count: Int? = null
) {
    fun toModel(): RepeatRuleModel = RepeatRuleModel(
        preset = preset,
        freq = freq,
        interval = interval,
        byDay = byDay,
        endType = endType,
        until = until,
        count = count
    )
}

fun RepeatRuleModel.toDto(): RepeatRuleDto = RepeatRuleDto(
    preset = preset,
    freq = freq,
    interval = interval,
    byDay = byDay,
    endType = endType,
    until = until,
    count = count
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
    @SerialName("created_at") val createdAt: String,
    val title: String = "",
    @SerialName("tx_time") val txTime: String = "00:00",
    @SerialName("goal_id") val goalId: String? = null
)

@Serializable
data class AgendaEventDto(
    val id: String,
    val kind: String,
    val title: String,
    @SerialName("amount_rp") val amountRp: Long,
    @SerialName("due_date") val dueDate: String,
    val priority: Int,
    // Dipertahankan sementara dengan default agar shell lama tetap terkompilasi hingga migrasi layar.
    val recurrence: String = "none",
    @SerialName("realized_tx_id") val realizedTxId: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("repeat_rule") val repeatRule: RepeatRuleDto = RepeatRuleDto(),
    @SerialName("realized_dates") val realizedDates: List<String> = emptyList()
)

@Serializable
data class SavingsGoalDto(
    val id: String,
    val title: String,
    @SerialName("target_rp") val targetRp: Long,
    @SerialName("saved_rp") val savedRp: Long,
    @SerialName("due_date") val dueDate: String,
    val priority: Int = 3,
    val icon: String = "target",
    @SerialName("deferred_until") val deferredUntil: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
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
    @SerialName("applied_at") val appliedAt: String,
    @SerialName("is_active") val isActive: Boolean = true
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
    val message: String? = null,
    val user: UserDto? = null,
    val preferences: PreferencesDto = PreferencesDto(),
    @SerialName("safe_to_spend_rp") val safeToSpendRp: Long = 0L,
    @SerialName("active_cap_rp") val activeCapRp: Long? = null,
    @SerialName("savings_goals") val savingsGoals: List<SavingsGoalDto> = emptyList(),
    @SerialName("active_thread_id") val activeThreadId: String? = null
)

@Serializable
data class MutateRequestDto(
    val operation: String,
    @SerialName("expected_version") val expectedVersion: Int,
    @SerialName("tx_type") val txType: String? = null,
    @SerialName("amount_rp") val amountRp: Long? = null,
    val category: String? = null,
    @SerialName("tx_date") val txDate: String? = null,
    @SerialName("tx_time") val txTime: String? = null,
    val note: String? = null,
    @SerialName("transaction_id") val transactionId: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("opening_rp") val openingRp: Long? = null,
    @SerialName("target_actual_balance_rp") val targetActualBalanceRp: Long? = null,
    @SerialName("reserve_rp") val reserveRp: Long? = null,
    @SerialName("use_history") val useHistory: Boolean? = null,
    @SerialName("behavior_period_days") val behaviorPeriodDays: Int? = null,
    @SerialName("ai_consent_granted") val aiConsentGranted: Boolean? = null,
    @SerialName("agenda_event_id") val agendaEventId: String? = null,
    val kind: String? = null,
    val title: String? = null,
    @SerialName("due_date") val dueDate: String? = null,
    val priority: Int? = null,
    val recurrence: String? = null,
    @SerialName("repeat_rule") val repeatRule: RepeatRuleDto? = null,
    @SerialName("occurrence_date") val occurrenceDate: String? = null,
    @SerialName("goal_id") val goalId: String? = null,
    @SerialName("target_rp") val targetRp: Long? = null,
    @SerialName("saved_rp") val savedRp: Long? = null,
    val icon: String? = null,
    @SerialName("deferred_until") val deferredUntil: String? = null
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
    val message: String,
    @SerialName("safe_to_spend_rp") val safeToSpendRp: Long = 0L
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
    val message: String,
    @SerialName("proposal_type") val proposalType: String = "plan",
    @SerialName("safe_to_spend_rp") val safeToSpendRp: Long = 0L,
    @SerialName("applied_operations_count") val appliedOperationsCount: Int = 0
)

@Serializable
data class UiContextDto(
    @SerialName("active_tab") val activeTab: String? = null,
    @SerialName("selected_date") val selectedDate: String? = null,
    @SerialName("focused_entity_type") val focusedEntityType: String? = null,
    @SerialName("focused_entity_id") val focusedEntityId: String? = null
)

@Serializable
data class AgentRunCreateRequestDto(
    @SerialName("goal_text") val goalText: String,
    @SerialName("llm_consent") val llmConsent: Boolean = false,
    @SerialName("expected_version") val expectedVersion: Int,
    @SerialName("parent_run_id") val parentRunId: String? = null,
    @SerialName("user_constraint") val userConstraint: String? = null,
    @SerialName("horizon_days") val horizonDays: Int = 14,
    @SerialName("purchase_amount_rp") val purchaseAmountRp: Long? = null,
    @SerialName("purchase_date") val purchaseDate: String? = null,
    @SerialName("grant_session_consent") val grantSessionConsent: Boolean = false,
    @SerialName("thread_id") val threadId: String? = null,
    @SerialName("ui_context") val uiContext: UiContextDto? = null
)

@Serializable
data class AgentRunStartResponseDto(
    val id: String,
    @SerialName("run_id") val runId: String,
    @SerialName("parent_run_id") val parentRunId: String? = null,
    @SerialName("state_version") val stateVersion: Int,
    val mode: String,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("thread_id") val threadId: String? = null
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
    val options: List<JsonObject> = emptyList(),
    @SerialName("proposal_type") val proposalType: String = "plan",
    @SerialName("draft_payload") val draftPayload: JsonObject? = null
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
    val proposal: ProposalDto? = null,
    @SerialName("thread_id") val threadId: String? = null,
    @SerialName("ui_context") val uiContext: JsonObject = JsonObject(emptyMap())
)

@Serializable
data class AgentThreadDto(
    val id: String,
    val title: String = "",
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val runs: List<AgentRunDetailResponseDto> = emptyList()
)

@Serializable
data class ApiErrorDto(
    val code: String? = null,
    val detail: String? = null
)
