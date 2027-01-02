/**
 * ViewModel ruang kerja Agen v2.0: thread multi-turn persisten, consent sesi (INV-07),
 * polling Glass-Box 600 ms, fallback otomatis (termasuk amount=0), dan komitmen rencana/draf.
 */
package com.cashflow.app.ui.screens.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.AgentPromptParser
import com.cashflow.app.core.model.parseApiError
import com.cashflow.app.core.model.parseDigitalTwinChart
import com.cashflow.app.core.model.parseMutationDraftPayload
import com.cashflow.app.core.model.parseProposalOptions
import com.cashflow.app.core.notifications.ReminderManager
import com.cashflow.app.data.remote.dto.AgentRunCreateRequestDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.DecisionRequestDto
import com.cashflow.app.data.remote.dto.PlanRequestDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.UiContextDto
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
private const val DRAFT_REJECTED_TEXT = "Draf perubahan dibatalkan. Tidak ada data yang diubah."
private const val DEFAULT_RECOVERY_PROMPT = "Bagaimana cara menjaga cadangan dari kewajiban yang akan datang?"
private const val COMPLEX_DRAFT_FALLBACK_TEXT =
    "Simulasi lokal tidak dapat menyusun draf perubahan ini. Gunakan formulir di tab Catatan, Target, atau Kalender."
private val TERMINAL_STATUSES = setOf("completed", "failed")

class AgentWorkspaceViewModel(
    private val cashflowRepository: CashflowRepository,
    private val reminderManager: ReminderManager,
    private val currentUsername: () -> String,
    private val onStateChanged: (horizonDays: Int) -> Unit,
    private val onUnauthorized: () -> Unit,
    private val onSessionConsentGranted: () -> Unit = {}
) : ViewModel() {
    private val _uiState = MutableStateFlow(AgentWorkspaceUiState())
    val uiState: StateFlow<AgentWorkspaceUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var lastSubmittedDraft: ConsentDraft? = null
    private val decisionIdempotencyKeys = mutableMapOf<Pair<String, String>, String>()

    private fun getOrCreateDecisionKey(proposalId: String, actionKey: String): String =
        decisionIdempotencyKeys.getOrPut(proposalId to actionKey) { UUID.randomUUID().toString() }

    private fun clearDecisionKeysForProposal(proposalId: String) {
        decisionIdempotencyKeys.keys.removeAll { it.first == proposalId }
    }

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

    fun loadActiveThread(preserveActiveRun: Boolean = false) {
        if (_uiState.value.isLoadingThread) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingThread = true) }
            cashflowRepository.getActiveThread()
                .onSuccess { thread ->
                    val latest = thread.runs.lastOrNull()
                    _uiState.update { state ->
                        if (preserveActiveRun && state.isRunning) {
                            state.copy(
                                activeThreadId = thread.id,
                                threadRuns = thread.runs,
                                isLoadingThread = false
                            )
                        } else {
                            hydrateFromLatestRun(
                                base = state.copy(
                                    activeThreadId = thread.id,
                                    threadRuns = thread.runs,
                                    isLoadingThread = false
                                ),
                                latest = latest
                            )
                        }
                    }
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    if (parsed.statusCode == 401) {
                        _uiState.update { it.copy(isLoadingThread = false) }
                        onUnauthorized()
                    } else {
                        _uiState.update { it.copy(isLoadingThread = false) }
                    }
                }
        }
    }

    fun startNewThread() {
        pollingJob?.cancel()
        lastSubmittedDraft = null
        decisionIdempotencyKeys.clear()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingThread = true) }
            cashflowRepository.createNewThread()
                .onSuccess { thread ->
                    _uiState.update {
                        AgentWorkspaceUiState(
                            horizonDays = it.horizonDays,
                            dismissedWatchdogVersion = it.dismissedWatchdogVersion,
                            activeThreadId = thread.id,
                            threadRuns = emptyList(),
                            isLoadingThread = false
                        )
                    }
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    if (parsed.statusCode == 401) {
                        _uiState.update { it.copy(isLoadingThread = false) }
                        onUnauthorized()
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoadingThread = false,
                                feedbackMessage = parsed.detail ?: "Gagal membuat obrolan baru.",
                                isErrorFeedback = true
                            )
                        }
                    }
                }
        }
    }

    fun submitComposer(liveState: StateDto?, uiContext: UiContextDto? = null) {
        val raw = _uiState.value.composerText.trim()
        if (raw.isEmpty()) return
        val today = liveState?.today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: DateFormatter.todayJakarta()
        val parsed = AgentPromptParser.parsePrompt(raw, today, _uiState.value.horizonDays)

        // Penjaga pertanyaan pembelian ambigu: jangan mengarang nominal atau memanggil AI.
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
            purchaseDate = parsed.amountRp?.let { DateFormatter.toApiDate(parsed.purchaseDate) },
            uiContext = uiContext
        )
        _uiState.update {
            it.copy(
                composerText = "",
                lastUserQuestion = raw,
                horizonDays = parsed.horizonDays
            )
        }
        dispatchOrRequestConsent(draft, liveState)
    }

    fun openConsentForPurchaseCheck(
        amountRp: Long,
        purchaseDate: String,
        horizonDays: Int,
        liveState: StateDto? = null,
        uiContext: UiContextDto? = null
    ) {
        val goalText = "Bisa belanja ${RupiahFormatter.format(amountRp)} pada $purchaseDate?"
        val draft = ConsentDraft(
            goalText = goalText,
            horizonDays = horizonDays,
            purchaseAmountRp = amountRp,
            purchaseDate = purchaseDate,
            uiContext = uiContext
        )
        _uiState.update {
            it.copy(
                lastUserQuestion = goalText,
                horizonDays = horizonDays
            )
        }
        dispatchOrRequestConsent(draft, liveState)
    }

    fun openConsentForWatchdog(liveState: StateDto, uiContext: UiContextDto? = null) {
        val horizon = _uiState.value.horizonDays
        val draft = ConsentDraft(
            goalText = DEFAULT_RECOVERY_PROMPT,
            horizonDays = horizon,
            purchaseAmountRp = 0L,
            purchaseDate = liveState.today,
            uiContext = uiContext
        )
        _uiState.update { it.copy(lastUserQuestion = DEFAULT_RECOVERY_PROMPT) }
        dispatchOrRequestConsent(draft, liveState)
    }

    fun openConsentForGoalFeasibility(
        goalTitle: String,
        goalId: String,
        liveState: StateDto?,
        uiContext: UiContextDto? = null
    ) {
        val todayIso = liveState?.today ?: DateFormatter.toApiDate(DateFormatter.todayJakarta())
        val goalText = "Apakah target \"$goalTitle\" realistis dengan kebiasaan keuanganku?"
        val context = uiContext ?: UiContextDto(
            activeTab = "goals",
            selectedDate = todayIso,
            focusedEntityType = "goal",
            focusedEntityId = goalId
        )
        val draft = ConsentDraft(
            goalText = goalText,
            horizonDays = _uiState.value.horizonDays,
            uiContext = context
        )
        _uiState.update { it.copy(lastUserQuestion = goalText) }
        dispatchOrRequestConsent(draft, liveState)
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
        executeAgentRun(draft = draft, liveState = liveState, grantSessionConsent = true)
    }

    private fun dispatchOrRequestConsent(draft: ConsentDraft, liveState: StateDto?) {
        // INV-07: gunakan izin sesi aktif bila sudah diberikan; jika belum, tampilkan Consent Sheet.
        if (liveState?.preferences?.aiConsentGranted == true) {
            executeAgentRun(draft = draft, liveState = liveState, grantSessionConsent = false)
        } else {
            _uiState.update { it.copy(pendingConsentDraft = draft) }
        }
    }

    private fun executeAgentRun(
        draft: ConsentDraft,
        liveState: StateDto?,
        grantSessionConsent: Boolean
    ) {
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
        val threadId = _uiState.value.activeThreadId ?: liveState.activeThreadId
        lastSubmittedDraft = draft
        decisionIdempotencyKeys.clear()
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
                activeProposalType = "plan",
                activeProposalStatus = null,
                activeDraftPayload = null,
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
                grantSessionConsent = grantSessionConsent,
                expectedVersion = expectedVersion,
                threadId = threadId,
                parentRunId = draft.parentRunId,
                userConstraint = draft.userConstraint,
                horizonDays = draft.horizonDays,
                purchaseAmountRp = draft.purchaseAmountRp,
                purchaseDate = draft.purchaseDate,
                uiContext = draft.uiContext
            )
            val startResult = cashflowRepository.startAgentRun(request)
            startResult
                .onSuccess { started ->
                    if (grantSessionConsent) {
                        onSessionConsentGranted()
                    }
                    val user = currentUsername()
                    if (user.isNotBlank()) {
                        reminderManager.recordRecentRunId(user, started.runId)
                    }
                    _uiState.update {
                        it.copy(
                            activeRunId = started.runId,
                            activeThreadId = started.threadId ?: it.activeThreadId,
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
                        parsed.code == "CONSENT_REQUIRED" -> {
                            _uiState.update {
                                it.copy(
                                    isRunning = false,
                                    pendingConsentDraft = draft
                                )
                            }
                            onStateChanged(_uiState.value.horizonDays)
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
            val proposal = detail.proposal
            val proposalType = proposal?.proposalType ?: "plan"
            val parsedOptions = if (proposalType == "plan") {
                proposal?.options?.let(::parseProposalOptions) ?: emptyList()
            } else {
                emptyList()
            }
            val parsedDraft = if (proposalType == "mutation_draft") {
                parseMutationDraftPayload(proposal?.draftPayload)
            } else {
                null
            }
            val isFallback = detail.mode == "local_fallback"
            val cons = parsedChart?.conservative
            val hasNoSafe = detail.status == "completed" &&
                proposal == null &&
                cons != null &&
                !cons.isSafe

            _uiState.update { state ->
                state.copy(
                    activeThreadId = detail.threadId ?: state.activeThreadId,
                    activeRunMode = detail.mode,
                    activeRunStatus = detail.status,
                    activeRunLatencyMs = detail.latencyMs,
                    traceSteps = detail.traceJson,
                    activeChart = parsedChart ?: state.activeChart,
                    assistantMessage = detail.assistantMessage.ifBlank { state.assistantMessage },
                    isFallbackMode = isFallback || state.isFallbackMode,
                    activeProposalId = proposal?.id,
                    activeProposalVersion = proposal?.stateVersion,
                    activeProposalType = proposalType,
                    activeProposalStatus = proposal?.status,
                    activeDraftPayload = parsedDraft,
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
                    loadActiveThread(preserveActiveRun = false)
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
        if (amountRp == null || amountRp < 0L) {
            val isLedgerDraft = AgentPromptParser.isLedgerOrAgendaOrGoalPrompt(draft.goalText)
            _uiState.update {
                it.copy(
                    isRunning = false,
                    isFallbackMode = true,
                    assistantMessage = if (isLedgerDraft) {
                        COMPLEX_DRAFT_FALLBACK_TEXT
                    } else {
                        "${AppConfig.CLOUD_AI_LABEL} sedang tidak tersedia. Sebutkan nominal pembelian untuk simulasi lokal."
                    }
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
                        activeProposalType = "plan",
                        activeProposalStatus = "pending",
                        activeDraftPayload = null,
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
                                activeProposalType = "plan",
                                activeProposalStatus = null,
                                activeDraftPayload = null,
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

    fun requestApproveConfirmation(option: com.cashflow.app.core.model.ProposalOptionModel) {
        val state = _uiState.value
        val proposalId = state.activeProposalId ?: return
        val proposalVersion = state.activeProposalVersion ?: return
        if (state.isStaleOrExpired || state.isSubmittingDecision) return
        // Gunakan satu Idempotency-Key stabil per (proposalId, opsi) agar retry jaringan tidak merotasi UUID.
        _uiState.update {
            it.copy(
                pendingApproval = PendingApprovalConfirmation(
                    proposalId = proposalId,
                    proposalVersion = proposalVersion,
                    option = option,
                    idempotencyKey = getOrCreateDecisionKey(proposalId, "approve:${option.optionId}")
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
                    clearDecisionKeysForProposal(approval.proposalId)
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
                            activeDraftPayload = null,
                            options = emptyList(),
                            selectedOptionId = null,
                            isStaleOrExpired = false,
                            feedbackMessage = message,
                            isErrorFeedback = false
                        )
                    }
                    onStateChanged(_uiState.value.horizonDays)
                    loadActiveThread(preserveActiveRun = false)
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    handleDecisionFailure(parsed, approval.proposalId)
                }
        }
    }

    fun approveMutationDraft(liveState: StateDto?) {
        val state = _uiState.value
        val proposalId = state.activeProposalId ?: return
        val proposalVersion = state.activeProposalVersion ?: return
        if (state.activeProposalType != "mutation_draft" || state.isStaleOrExpired || state.isSubmittingDecision) {
            return
        }
        val idempotencyKey = getOrCreateDecisionKey(proposalId, "approve:draft")

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingDecision = true) }
            val result = cashflowRepository.submitDecision(
                request = DecisionRequestDto(
                    proposalId = proposalId,
                    proposalVersion = proposalVersion,
                    expectedVersion = liveState?.version ?: proposalVersion,
                    optionId = null,
                    decision = "approve"
                ),
                idempotencyKey = idempotencyKey
            )
            result
                .onSuccess { res ->
                    clearDecisionKeysForProposal(proposalId)
                    val count = res.appliedOperationsCount.coerceAtLeast(1)
                    val message = "$count perubahan disimpan. Saldo aktual: ${RupiahFormatter.format(res.actualBalanceRp)}."
                    _uiState.update {
                        it.copy(
                            isSubmittingDecision = false,
                            activeProposalStatus = res.proposalStatus,
                            activeProposalId = null,
                            activeDraftPayload = null,
                            options = emptyList(),
                            selectedOptionId = null,
                            isStaleOrExpired = false,
                            feedbackMessage = message,
                            isErrorFeedback = false
                        )
                    }
                    onStateChanged(_uiState.value.horizonDays)
                    loadActiveThread(preserveActiveRun = false)
                }
                .onFailure { error ->
                    handleDecisionFailure(parseApiError(error), proposalId)
                }
        }
    }

    fun rejectProposal(liveState: StateDto?) {
        val state = _uiState.value
        val proposalId = state.activeProposalId ?: return
        val proposalVersion = state.activeProposalVersion ?: return
        if (state.isSubmittingDecision) return
        val isDraft = state.activeProposalType == "mutation_draft"

        val idempotencyKey = getOrCreateDecisionKey(proposalId, "reject")

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingDecision = true) }
            val result = cashflowRepository.submitDecision(
                request = DecisionRequestDto(
                    proposalId = proposalId,
                    proposalVersion = proposalVersion,
                    expectedVersion = liveState?.version ?: proposalVersion,
                    optionId = if (isDraft) null else state.selectedOptionId,
                    decision = "reject"
                ),
                idempotencyKey = idempotencyKey
            )
            result
                .onSuccess {
                    clearDecisionKeysForProposal(proposalId)
                    _uiState.update {
                        it.copy(
                            isSubmittingDecision = false,
                            activeProposalId = null,
                            activeProposalStatus = "rejected",
                            activeDraftPayload = null,
                            options = emptyList(),
                            selectedOptionId = null,
                            feedbackMessage = if (isDraft) DRAFT_REJECTED_TEXT else DECISION_REJECTED_TEXT,
                            isErrorFeedback = false
                        )
                    }
                    onStateChanged(_uiState.value.horizonDays)
                    loadActiveThread(preserveActiveRun = false)
                }
                .onFailure { error ->
                    handleDecisionFailure(parseApiError(error), proposalId)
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
                val rejectKey = getOrCreateDecisionKey(proposalId, "reject")
                val rejectResult = cashflowRepository.submitDecision(
                    request = DecisionRequestDto(
                        proposalId = proposalId,
                        proposalVersion = proposalVersion,
                        expectedVersion = liveState?.version ?: proposalVersion,
                        optionId = state.selectedOptionId,
                        decision = "reject"
                    ),
                    idempotencyKey = rejectKey
                )
                rejectResult.onSuccess {
                    clearDecisionKeysForProposal(proposalId)
                }
                rejectResult.onFailure { error ->
                    val parsed = parseApiError(error)
                    when {
                        parsed.statusCode == 401 -> {
                            _uiState.update { it.copy(isSubmittingDecision = false) }
                            onUnauthorized()
                            return@launch
                        }
                        parsed.code in setOf("STALE_VERSION", "PROPOSAL_EXPIRED", "PROPOSAL_ALREADY_DECIDED") -> {
                            clearDecisionKeysForProposal(proposalId)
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
            val nextDraft = baseDraft.copy(
                parentRunId = parentRunId,
                userConstraint = constraint
            )
            _uiState.update {
                it.copy(
                    isSubmittingDecision = false,
                    counterConstraintInput = "",
                    activeProposalId = null,
                    activeDraftPayload = null,
                    options = emptyList(),
                    selectedOptionId = null,
                    lastUserQuestion = constraint
                )
            }
            dispatchOrRequestConsent(nextDraft, liveState)
        }
    }

    fun recalculateAfterStale(liveState: StateDto? = null) {
        val state = _uiState.value
        val baseDraft = lastSubmittedDraft ?: run {
            val today = liveState?.today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: DateFormatter.todayJakarta()
            val prompt = state.lastUserQuestion.ifBlank { DEFAULT_RECOVERY_PROMPT }
            val parsed = AgentPromptParser.parsePrompt(prompt, today, state.horizonDays)
            ConsentDraft(
                goalText = prompt,
                horizonDays = parsed.horizonDays,
                purchaseAmountRp = parsed.amountRp,
                purchaseDate = parsed.amountRp?.let { DateFormatter.toApiDate(parsed.purchaseDate) }
            )
        }
        val nextDraft = baseDraft.copy(parentRunId = null)
        _uiState.update {
            it.copy(
                isRunning = true,
                isStaleOrExpired = false,
                activeProposalId = null,
                activeDraftPayload = null,
                options = emptyList(),
                selectedOptionId = null
            )
        }
        // Ambil state terbaru lebih dulu agar versi tidak memicu loop 409 STALE_VERSION.
        viewModelScope.launch {
            cashflowRepository.fetchState(horizonDays = baseDraft.horizonDays)
                .onSuccess { freshState ->
                    onStateChanged(baseDraft.horizonDays)
                    _uiState.update { it.copy(isRunning = false) }
                    dispatchOrRequestConsent(nextDraft, freshState)
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    if (parsed.statusCode == 401) {
                        _uiState.update { it.copy(isRunning = false) }
                        onUnauthorized()
                    } else {
                        _uiState.update {
                            it.copy(
                                isRunning = false,
                                isStaleOrExpired = true,
                                feedbackMessage = parsed.detail ?: STATE_NOT_LOADED_TEXT,
                                isErrorFeedback = true
                            )
                        }
                    }
                }
        }
    }

    fun resetOnAccountReset() {
        pollingJob?.cancel()
        lastSubmittedDraft = null
        decisionIdempotencyKeys.clear()
        _uiState.value = AgentWorkspaceUiState()
    }

    private fun handleDecisionFailure(
        parsed: com.cashflow.app.core.model.ParsedApiError,
        proposalId: String
    ) {
        when {
            parsed.statusCode == 401 -> {
                _uiState.update { it.copy(isSubmittingDecision = false, pendingApproval = null) }
                onUnauthorized()
            }
            parsed.code in setOf("STALE_VERSION", "PROPOSAL_EXPIRED", "PROPOSAL_ALREADY_DECIDED") -> {
                clearDecisionKeysForProposal(proposalId)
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
                // Pertahankan pendingApproval & Idempotency-Key saat error jaringan agar retry me-replay key yang sama.
                _uiState.update {
                    it.copy(
                        isSubmittingDecision = false,
                        feedbackMessage = parsed.detail ?: "Gagal menyimpan keputusan.",
                        isErrorFeedback = true
                    )
                }
            }
        }
    }

    private fun hydrateFromLatestRun(
        base: AgentWorkspaceUiState,
        latest: AgentRunDetailResponseDto?
    ): AgentWorkspaceUiState {
        if (latest == null) {
            return base.copy(
                lastUserQuestion = "",
                assistantMessage = null,
                activeRunId = null,
                activeRunMode = null,
                activeRunStatus = null,
                activeRunLatencyMs = 0,
                traceSteps = emptyList(),
                activeChart = null,
                activeProposalId = null,
                activeProposalVersion = null,
                activeProposalType = "plan",
                activeProposalStatus = null,
                activeDraftPayload = null,
                options = emptyList(),
                selectedOptionId = null,
                noSafeBreachDate = null,
                noSafeShortfallRp = 0L,
                isStaleOrExpired = false,
                isFallbackMode = false
            )
        }
        val proposal = latest.proposal
        val isPending = proposal?.status == "pending"
        val isStale = proposal?.status in setOf("stale", "expired")
        val proposalType = proposal?.proposalType ?: "plan"
        val parsedOptions = if (isPending && proposalType == "plan") {
            proposal?.options?.let(::parseProposalOptions) ?: emptyList()
        } else {
            emptyList()
        }
        val parsedDraft = if (isPending && proposalType == "mutation_draft") {
            parseMutationDraftPayload(proposal?.draftPayload)
        } else {
            null
        }
        val parsedChart = parseDigitalTwinChart(latest.chartJson)
        val cons = parsedChart?.conservative
        val hasNoSafe = latest.status == "completed" &&
            proposal == null &&
            cons != null &&
            !cons.isSafe
        return base.copy(
            lastUserQuestion = latest.goalText,
            assistantMessage = latest.assistantMessage.ifBlank { null },
            activeRunId = latest.runId,
            activeRunMode = latest.mode,
            activeRunStatus = latest.status,
            activeRunLatencyMs = latest.latencyMs,
            traceSteps = latest.traceJson,
            activeChart = parsedChart,
            isFallbackMode = latest.mode == "local_fallback",
            activeProposalId = if (isPending) proposal?.id else null,
            activeProposalVersion = if (isPending) proposal?.stateVersion else null,
            activeProposalType = proposalType,
            activeProposalStatus = proposal?.status,
            activeDraftPayload = parsedDraft,
            options = parsedOptions,
            selectedOptionId = parsedOptions.firstOrNull()?.optionId,
            noSafeBreachDate = if (hasNoSafe) cons?.firstBreachDate else null,
            noSafeShortfallRp = if (hasNoSafe) (cons?.maxShortfallRp ?: 0L) else 0L,
            isStaleOrExpired = isStale
        )
    }

    companion object {
        fun provideFactory(
            cashflowRepository: CashflowRepository,
            reminderManager: ReminderManager,
            currentUsername: () -> String,
            onStateChanged: (horizonDays: Int) -> Unit,
            onUnauthorized: () -> Unit,
            onSessionConsentGranted: () -> Unit = {}
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AgentWorkspaceViewModel(
                    cashflowRepository = cashflowRepository,
                    reminderManager = reminderManager,
                    currentUsername = currentUsername,
                    onStateChanged = onStateChanged,
                    onUnauthorized = onUnauthorized,
                    onSessionConsentGranted = onSessionConsentGranted
                ) as T
            }
        }
    }
}
