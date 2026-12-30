/**
 * ViewModel Tab Agen: gerbang consent C01, polling Glass-Box 600 ms, fallback otomatis, dan keputusan.
 */
package com.cashflow.app.ui.screens.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.AgentPromptParser
import com.cashflow.app.core.model.DigitalTwinChartModel
import com.cashflow.app.core.model.ProposalOptionModel
import com.cashflow.app.core.model.parseApiError
import com.cashflow.app.core.model.parseDigitalTwinChart
import com.cashflow.app.core.model.parseProposalOptions
import com.cashflow.app.core.notifications.ReminderManager
import com.cashflow.app.data.remote.dto.AgentRunCreateRequestDto
import com.cashflow.app.data.remote.dto.DecisionRequestDto
import com.cashflow.app.data.remote.dto.PlanRequestDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.repository.CashflowRepository
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val POLL_INTERVAL_MS = 600L
private const val POLL_TIMEOUT_MS = 25_000L
private const val CONSENT_CANCELLED_TEXT = "Analisis dibatalkan. Catatan dan rencanamu tetap sama."
private const val STATE_NOT_LOADED_TEXT = "Status akun belum termuat. Periksa koneksi lalu coba lagi."
private const val AMBIGUOUS_PROMPT_TEXT = "Berapa harganya dan kapan kamu mau membelinya?"
private const val STALE_VERSION_TEXT = "Rencana sudah berubah. Hitung ulang sebelum menyetujui."
private const val DECISION_REJECTED_TEXT = "Rencana ditolak. Preferensimu dicatat dan saldo tetap sama."
private const val DEFAULT_RECOVERY_PROMPT = "Bagaimana cara menjaga cadangan dari kewajiban yang akan datang?"
private val TERMINAL_STATUSES = setOf("completed", "failed")

class AgentWorkspaceViewModel(
    private val cashflowRepository: CashflowRepository,
    private val reminderManager: ReminderManager,
    private val currentUsername: () -> String,
    private val onStateChanged: (horizonDays: Int) -> Unit,
    private val onUnauthorized: () -> Unit
) : ViewModel() {
    private val _uiState = MutableStateFlow(AgentWorkspaceUiState())
    val uiState: StateFlow<AgentWorkspaceUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var lastSubmittedDraft: ConsentDraft? = null

    fun onComposerTextChange(value: String) {
        _uiState.update { it.copy(composerText = value) }
    }

    fun consumeFeedback() {
        _uiState.update { it.copy(feedbackMessage = null, isErrorFeedback = false) }
    }

    fun dismissWatchdogForVersion(version: Int) {
        _uiState.update { it.copy(dismissedWatchdogVersion = version) }
    }

    fun selectHorizon(horizonDays: Int) {
        if (horizonDays !in setOf(14, 30, 60, 90)) return
        _uiState.update { it.copy(horizonDays = horizonDays) }
        onStateChanged(horizonDays)
    }

    fun selectOption(optionId: String) {
        _uiState.update { state ->
            val next = if (state.selectedOptionId == optionId) null else optionId
            state.copy(selectedOptionId = next)
        }
    }

    fun openChartDetails() {
        _uiState.update { it.copy(showChartDetailsSheet = true) }
    }

    fun dismissChartDetails() {
        _uiState.update { it.copy(showChartDetailsSheet = false) }
    }

    fun openCounterSheet() {
        _uiState.update { it.copy(showCounterSheet = true) }
    }

    fun dismissCounterSheet() {
        _uiState.update { it.copy(showCounterSheet = false) }
    }

    fun onCounterConstraintChange(value: String) {
        _uiState.update { it.copy(counterConstraintInput = value) }
    }

    fun submitComposer(liveState: StateDto?) {
        val raw = _uiState.value.composerText.trim()
        if (raw.isEmpty()) return
        val today = liveState?.today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: DateFormatter.todayJakarta()
        val parsed = AgentPromptParser.parsePrompt(raw, today, _uiState.value.horizonDays)

        // Penjaga pertanyaan ambigu: jangan mengarang nominal atau memanggil AI.
        if (parsed.isAmbiguousPurchase) {
            _uiState.update {
                it.copy(
                    composerText = "",
                    lastUserQuestion = raw,
                    assistantMessage = AMBIGUOUS_PROMPT_TEXT,
                    pendingConsentDraft = null
                )
            }
            return
        }

        val draft = ConsentDraft(
            goalText = raw,
            horizonDays = parsed.horizonDays,
            purchaseAmountRp = parsed.amountRp,
            purchaseDate = parsed.amountRp?.let { DateFormatter.toApiDate(parsed.purchaseDate) }
        )
        _uiState.update {
            it.copy(
                composerText = "",
                lastUserQuestion = raw,
                horizonDays = parsed.horizonDays,
                pendingConsentDraft = draft
            )
        }
    }

    fun openConsentForPurchaseCheck(amountRp: Long, purchaseDate: String, horizonDays: Int) {
        val goalText = "Bisa belanja ${RupiahFormatter.format(amountRp)} pada $purchaseDate?"
        val draft = ConsentDraft(
            goalText = goalText,
            horizonDays = horizonDays,
            purchaseAmountRp = amountRp,
            purchaseDate = purchaseDate
        )
        _uiState.update {
            it.copy(
                lastUserQuestion = goalText,
                horizonDays = horizonDays,
                pendingConsentDraft = draft
            )
        }
    }

    fun openConsentForWatchdog(liveState: StateDto) {
        val horizon = _uiState.value.horizonDays
        val draft = ConsentDraft(
            goalText = DEFAULT_RECOVERY_PROMPT,
            horizonDays = horizon
        )
        _uiState.update {
            it.copy(
                lastUserQuestion = DEFAULT_RECOVERY_PROMPT,
                pendingConsentDraft = draft
            )
        }
    }

    fun cancelConsent() {
        // Wajib 0 request API saat Batal, swipe-down, atau tombol Back.
        _uiState.update {
            it.copy(
                pendingConsentDraft = null,
                feedbackMessage = CONSENT_CANCELLED_TEXT,
                isErrorFeedback = false
            )
        }
    }

    fun allowConsentAndRun(liveState: StateDto?) {
        val draft = _uiState.value.pendingConsentDraft ?: return
        if (liveState == null) {
            _uiState.update {
                it.copy(
                    pendingConsentDraft = null,
                    feedbackMessage = STATE_NOT_LOADED_TEXT,
                    isErrorFeedback = true
                )
            }
            onStateChanged(_uiState.value.horizonDays)
            return
        }
        val expectedVersion = liveState.version
        lastSubmittedDraft = draft
        pollingJob?.cancel()

        _uiState.update {
            it.copy(
                pendingConsentDraft = null,
                dismissedWatchdogVersion = expectedVersion,
                isRunning = true,
                isFallbackMode = false,
                isStaleOrExpired = false,
                assistantMessage = null,
                activeProposalId = null,
                activeProposalVersion = null,
                activeProposalStatus = null,
                options = emptyList(),
                selectedOptionId = null,
                noSafeBreachDate = null,
                noSafeShortfallRp = 0L,
                traceSteps = emptyList(),
                activeRunId = null,
                activeRunMode = null,
                activeRunStatus = "queued",
                activeChart = parseDigitalTwinChart(liveState.baselineProjection)
            )
        }

        pollingJob = viewModelScope.launch {
            val request = AgentRunCreateRequestDto(
                goalText = draft.goalText,
                llmConsent = true,
                expectedVersion = expectedVersion,
                parentRunId = draft.parentRunId,
                userConstraint = draft.userConstraint,
                horizonDays = draft.horizonDays,
                purchaseAmountRp = draft.purchaseAmountRp,
                purchaseDate = draft.purchaseDate
            )
            val startResult = cashflowRepository.startAgentRun(request)
            startResult
                .onSuccess { started ->
                    val user = currentUsername()
                    if (user.isNotBlank()) {
                        reminderManager.recordRecentRunId(user, started.runId)
                    }
                    _uiState.update {
                        it.copy(
                            activeRunId = started.runId,
                            activeRunMode = started.mode,
                            activeRunStatus = started.status
                        )
                    }
                    pollRunUntilTerminal(
                        runId = started.runId,
                        draft = draft,
                        expectedVersion = expectedVersion
                    )
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    when {
                        parsed.statusCode == 401 -> {
                            _uiState.update { it.copy(isRunning = false) }
                            onUnauthorized()
                        }
                        parsed.code == "STALE_VERSION" -> {
                            _uiState.update {
                                it.copy(
                                    isRunning = false,
                                    isStaleOrExpired = true,
                                    feedbackMessage = STALE_VERSION_TEXT,
                                    isErrorFeedback = true
                                )
                            }
                            onStateChanged(_uiState.value.horizonDays)
                        }
                        error is IOException || parsed.statusCode in listOf(429, 500, 502, 503, 504) -> {
                            triggerAutomaticFallback(draft, expectedVersion)
                        }
                        else -> {
                            _uiState.update {
                                it.copy(
                                    isRunning = false,
                                    feedbackMessage = parsed.detail ?: "Gagal memulai analisis.",
                                    isErrorFeedback = true
                                )
                            }
                        }
                    }
                }
        }
    }

    private suspend fun pollRunUntilTerminal(
        runId: String,
        draft: ConsentDraft,
        expectedVersion: Int
    ) {
        val startedAt = System.currentTimeMillis()
        while (System.currentTimeMillis() - startedAt < POLL_TIMEOUT_MS) {
            val detailResult = cashflowRepository.getAgentRun(runId)
            val detail = detailResult.getOrElse { error ->
                val parsed = parseApiError(error)
                if (parsed.statusCode == 401) {
                    _uiState.update { it.copy(isRunning = false) }
                    onUnauthorized()
                    return
                }
                triggerAutomaticFallback(draft, expectedVersion)
                return
            }

            val parsedChart = parseDigitalTwinChart(detail.chartJson)
            val parsedOptions = detail.proposal?.options?.let(::parseProposalOptions) ?: emptyList()
            val isFallback = detail.mode == "local_fallback"
            val cons = parsedChart?.conservative
            val hasNoSafe = detail.status == "completed" &&
                detail.proposal == null &&
                cons != null &&
                !cons.isSafe

            _uiState.update { state ->
                state.copy(
                    activeRunMode = detail.mode,
                    activeRunStatus = detail.status,
                    activeRunLatencyMs = detail.latencyMs,
                    traceSteps = detail.traceJson,
                    activeChart = parsedChart ?: state.activeChart,
                    assistantMessage = detail.assistantMessage.ifBlank { state.assistantMessage },
                    isFallbackMode = isFallback || state.isFallbackMode,
                    activeProposalId = detail.proposal?.id,
                    activeProposalVersion = detail.proposal?.stateVersion,
                    activeProposalStatus = detail.proposal?.status,
                    options = parsedOptions,
                    selectedOptionId = state.selectedOptionId ?: parsedOptions.firstOrNull()?.optionId,
                    noSafeBreachDate = if (hasNoSafe) cons?.firstBreachDate else null,
                    noSafeShortfallRp = if (hasNoSafe) (cons?.maxShortfallRp ?: 0L) else 0L
                )
            }

            if (detail.status in TERMINAL_STATUSES) {
                if (detail.status == "failed") {
                    triggerAutomaticFallback(draft, expectedVersion)
                } else {
                    _uiState.update { it.copy(isRunning = false) }
                }
                return
            }
            delay(POLL_INTERVAL_MS)
        }
        triggerAutomaticFallback(draft, expectedVersion)
    }

    private suspend fun triggerAutomaticFallback(
        draft: ConsentDraft,
        expectedVersion: Int
    ) {
        val amountRp = draft.purchaseAmountRp
        val purchaseDate = draft.purchaseDate ?: DateFormatter.toApiDate(DateFormatter.todayJakarta())
        if (amountRp == null || amountRp <= 0L) {
            _uiState.update {
                it.copy(
                    isRunning = false,
                    isFallbackMode = true,
                    assistantMessage = "${AppConfig.CLOUD_AI_LABEL} sedang tidak tersedia. Sebutkan nominal pembelian untuk simulasi lokal."
                )
            }
            return
        }

        val planResult = cashflowRepository.simulateFallbackPlan(
            PlanRequestDto(
                amountRp = amountRp,
                purchaseDate = purchaseDate,
                horizonDays = draft.horizonDays,
                expectedVersion = expectedVersion,
                userConstraint = draft.userConstraint
            )
        )
        planResult
            .onSuccess { plan ->
                val user = currentUsername()
                if (user.isNotBlank()) {
                    reminderManager.recordRecentRunId(user, plan.runId)
                }
                val parsedChart = parseDigitalTwinChart(plan.baseline)
                val parsedOptions = parseProposalOptions(plan.options)
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        isFallbackMode = true,
                        activeRunId = plan.runId,
                        activeRunMode = plan.mode,
                        activeRunStatus = "completed",
                        activeChart = parsedChart,
                        activeProposalId = plan.proposalId,
                        activeProposalVersion = plan.stateVersion,
                        activeProposalStatus = "pending",
                        options = parsedOptions,
                        selectedOptionId = parsedOptions.firstOrNull()?.optionId,
                        noSafeBreachDate = null,
                        noSafeShortfallRp = 0L,
                        assistantMessage = plan.notice
                    )
                }
            }
            .onFailure { error ->
                val parsed = parseApiError(error)
                when (parsed.code) {
                    "NO_SAFE_OPTIONS" -> {
                        _uiState.update { state ->
                            state.copy(
                                isRunning = false,
                                isFallbackMode = true,
                                activeRunId = parsed.runId ?: state.activeRunId,
                                activeRunMode = "local_fallback",
                                activeRunStatus = "completed",
                                activeChart = parsed.baseline ?: state.activeChart,
                                activeProposalId = null,
                                activeProposalVersion = null,
                                activeProposalStatus = null,
                                options = emptyList(),
                                selectedOptionId = null,
                                noSafeBreachDate = parsed.firstBreachDate,
                                noSafeShortfallRp = parsed.maxShortfallRp
                            )
                        }
                    }
                    "STALE_VERSION" -> {
                        _uiState.update {
                            it.copy(
                                isRunning = false,
                                isStaleOrExpired = true,
                                feedbackMessage = STALE_VERSION_TEXT,
                                isErrorFeedback = true
                            )
                        }
                        onStateChanged(_uiState.value.horizonDays)
                    }
                    else -> {
                        _uiState.update {
                            it.copy(
                                isRunning = false,
                                isFallbackMode = true,
                                feedbackMessage = parsed.detail
                                    ?: "Koneksi terganggu. Periksa jaringan lalu coba lagi.",
                                isErrorFeedback = true
                            )
                        }
                    }
                }
            }
    }

    fun requestApproveConfirmation(option: ProposalOptionModel) {
        val state = _uiState.value
        val proposalId = state.activeProposalId ?: return
        val proposalVersion = state.activeProposalVersion ?: return
        if (state.isStaleOrExpired || state.isSubmittingDecision) return
        // Buat satu Idempotency-Key stabil per modal konfirmasi untuk ketukan ganda/retry.
        _uiState.update {
            it.copy(
                pendingApproval = PendingApprovalConfirmation(
                    proposalId = proposalId,
                    proposalVersion = proposalVersion,
                    option = option,
                    idempotencyKey = UUID.randomUUID().toString()
                )
            )
        }
    }

    fun dismissApproveConfirmation() {
        if (_uiState.value.isSubmittingDecision) return
        _uiState.update { it.copy(pendingApproval = null) }
    }

    fun confirmApproveDecision(liveState: StateDto?) {
        val approval = _uiState.value.pendingApproval ?: return
        val expectedVersion = liveState?.version ?: approval.proposalVersion
        if (_uiState.value.isSubmittingDecision) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingDecision = true) }
            val result = cashflowRepository.submitDecision(
                request = DecisionRequestDto(
                    proposalId = approval.proposalId,
                    proposalVersion = approval.proposalVersion,
                    expectedVersion = expectedVersion,
                    optionId = approval.option.optionId,
                    decision = "approve"
                ),
                idempotencyKey = approval.idempotencyKey
            )
            result
                .onSuccess { res ->
                    val message = if (res.capRp != null) {
                        "Batas belanja ${RupiahFormatter.format(res.capRp)} disimpan. Saldo aktual tetap ${RupiahFormatter.format(res.actualBalanceRp)}."
                    } else {
                        "Rencana disimpan. Saldo aktual tetap ${RupiahFormatter.format(res.actualBalanceRp)}."
                    }
                    _uiState.update {
                        it.copy(
                            isSubmittingDecision = false,
                            pendingApproval = null,
                            activeProposalStatus = res.proposalStatus,
                            activeProposalId = null,
                            options = emptyList(),
                            selectedOptionId = null,
                            isStaleOrExpired = false,
                            feedbackMessage = message,
                            isErrorFeedback = false
                        )
                    }
                    onStateChanged(_uiState.value.horizonDays)
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    when {
                        parsed.statusCode == 401 -> {
                            _uiState.update { it.copy(isSubmittingDecision = false, pendingApproval = null) }
                            onUnauthorized()
                        }
                        parsed.code in setOf("STALE_VERSION", "PROPOSAL_EXPIRED", "PROPOSAL_ALREADY_DECIDED") -> {
                            _uiState.update {
                                it.copy(
                                    isSubmittingDecision = false,
                                    pendingApproval = null,
                                    isStaleOrExpired = true,
                                    feedbackMessage = STALE_VERSION_TEXT,
                                    isErrorFeedback = true
                                )
                            }
                            onStateChanged(_uiState.value.horizonDays)
                        }
                        else -> {
                            _uiState.update {
                                it.copy(
                                    isSubmittingDecision = false,
                                    pendingApproval = null,
                                    feedbackMessage = parsed.detail ?: "Gagal menyimpan keputusan.",
                                    isErrorFeedback = true
                                )
                            }
                        }
                    }
                }
        }
    }

    fun rejectProposal(liveState: StateDto?) {
        val state = _uiState.value
        val proposalId = state.activeProposalId ?: return
        val proposalVersion = state.activeProposalVersion ?: return
        if (state.isSubmittingDecision) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingDecision = true) }
            val result = cashflowRepository.submitDecision(
                request = DecisionRequestDto(
                    proposalId = proposalId,
                    proposalVersion = proposalVersion,
                    expectedVersion = liveState?.version ?: proposalVersion,
                    optionId = state.selectedOptionId,
                    decision = "reject"
                ),
                idempotencyKey = UUID.randomUUID().toString()
            )
            result
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isSubmittingDecision = false,
                            activeProposalId = null,
                            activeProposalStatus = "rejected",
                            options = emptyList(),
                            selectedOptionId = null,
                            feedbackMessage = DECISION_REJECTED_TEXT,
                            isErrorFeedback = false
                        )
                    }
                    onStateChanged(_uiState.value.horizonDays)
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    _uiState.update {
                        it.copy(
                            isSubmittingDecision = false,
                            isStaleOrExpired = parsed.code in setOf("STALE_VERSION", "PROPOSAL_EXPIRED"),
                            feedbackMessage = parsed.detail ?: "Gagal mencatat penolakan.",
                            isErrorFeedback = true
                        )
                    }
                }
        }
    }

    fun submitCounterProposal(liveState: StateDto?) {
        val state = _uiState.value
        val constraint = state.counterConstraintInput.trim()
        if (constraint.isEmpty() || state.isSubmittingDecision) return
        val baseDraft = lastSubmittedDraft ?: ConsentDraft(
            goalText = state.lastUserQuestion.ifBlank { DEFAULT_RECOVERY_PROMPT },
            horizonDays = state.horizonDays
        )
        val parentRunId = state.activeRunId
        val proposalId = state.activeProposalId
        val proposalVersion = state.activeProposalVersion

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingDecision = true, showCounterSheet = false) }
            if (proposalId != null && proposalVersion != null && state.activeProposalStatus == "pending") {
                val rejectResult = cashflowRepository.submitDecision(
                    request = DecisionRequestDto(
                        proposalId = proposalId,
                        proposalVersion = proposalVersion,
                        expectedVersion = liveState?.version ?: proposalVersion,
                        optionId = state.selectedOptionId,
                        decision = "reject"
                    ),
                    idempotencyKey = UUID.randomUUID().toString()
                )
                rejectResult.onFailure { error ->
                    val parsed = parseApiError(error)
                    when {
                        parsed.statusCode == 401 -> {
                            _uiState.update { it.copy(isSubmittingDecision = false) }
                            onUnauthorized()
                            return@launch
                        }
                        parsed.code in setOf("STALE_VERSION", "PROPOSAL_EXPIRED", "PROPOSAL_ALREADY_DECIDED") -> {
                            _uiState.update {
                                it.copy(
                                    isSubmittingDecision = false,
                                    isStaleOrExpired = true,
                                    feedbackMessage = STALE_VERSION_TEXT,
                                    isErrorFeedback = true
                                )
                            }
                            onStateChanged(_uiState.value.horizonDays)
                            return@launch
                        }
                        else -> {
                            _uiState.update {
                                it.copy(
                                    isSubmittingDecision = false,
                                    feedbackMessage = parsed.detail
                                        ?: "Gagal mencatat penolakan. Periksa koneksi lalu coba lagi.",
                                    isErrorFeedback = true
                                )
                            }
                            return@launch
                        }
                    }
                }
            }
            // Wajib membuka ulang Consent Bottom Sheet baru untuk setiap Tawar balik (INV-07).
            val nextDraft = baseDraft.copy(
                parentRunId = parentRunId,
                userConstraint = constraint
            )
            _uiState.update {
                it.copy(
                    isSubmittingDecision = false,
                    counterConstraintInput = "",
                    activeProposalId = null,
                    options = emptyList(),
                    selectedOptionId = null,
                    lastUserQuestion = constraint,
                    pendingConsentDraft = nextDraft
                )
            }
        }
    }

    fun recalculateAfterStale() {
        val baseDraft = lastSubmittedDraft ?: return
        onStateChanged(_uiState.value.horizonDays)
        _uiState.update {
            it.copy(
                isStaleOrExpired = false,
                activeProposalId = null,
                options = emptyList(),
                pendingConsentDraft = baseDraft.copy(parentRunId = null)
            )
        }
    }

    fun resetOnAccountReset() {
        pollingJob?.cancel()
        lastSubmittedDraft = null
        _uiState.value = AgentWorkspaceUiState()
    }

    companion object {
        fun provideFactory(
            cashflowRepository: CashflowRepository,
            reminderManager: ReminderManager,
            currentUsername: () -> String,
            onStateChanged: (horizonDays: Int) -> Unit,
            onUnauthorized: () -> Unit
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AgentWorkspaceViewModel(
                    cashflowRepository = cashflowRepository,
                    reminderManager = reminderManager,
                    currentUsername = currentUsername,
                    onStateChanged = onStateChanged,
                    onUnauthorized = onUnauthorized
                ) as T
            }
        }
    }
}
