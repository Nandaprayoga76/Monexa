/**
 * Shell utama 5 tab bergaya Lagoon V2 yang seluruhnya terhubung ke backend REST live dan Spec v1.2.
 */
package com.cashflow.app.ui.shell

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cashflow.app.AppContainer
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.computeRiskBadge
import com.cashflow.app.core.model.parseDigitalTwinChart
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.TransactionDto
import com.cashflow.app.ui.components.LagoonBottomBar
import com.cashflow.app.ui.components.LagoonHomeHeader
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.components.LagoonTab
import com.cashflow.app.ui.components.LagoonTopBar
import com.cashflow.app.ui.components.ProfileAvatar
import com.cashflow.app.ui.preview.GoalIconKind
import com.cashflow.app.ui.preview.LagoonSampleData
import com.cashflow.app.ui.preview.PreviewCategory
import com.cashflow.app.ui.preview.PreviewGoal
import com.cashflow.app.ui.preview.PreviewLesson
import com.cashflow.app.ui.preview.PreviewTransaction
import com.cashflow.app.ui.screens.academy.AcademyPlayerSheet
import com.cashflow.app.ui.screens.academy.AcademyTabScreen
import com.cashflow.app.ui.screens.agent.AgentTabScreen
import com.cashflow.app.ui.screens.agent.AgentWorkspaceViewModel
import com.cashflow.app.ui.screens.agent.ApproveConfirmationDialog
import com.cashflow.app.ui.screens.agent.ChartDetailsBottomSheet
import com.cashflow.app.ui.screens.agent.ConsentGateSheet
import com.cashflow.app.ui.screens.agent.CounterProposalSheet
import com.cashflow.app.ui.screens.agent.RiskBadgeChip
import com.cashflow.app.ui.screens.goals.GoalsTabScreen
import com.cashflow.app.ui.screens.goals.LiveGoalItem
import com.cashflow.app.ui.screens.notes.LiveTransactionRow
import com.cashflow.app.ui.screens.notes.NotesTabScreen
import com.cashflow.app.ui.screens.notes.TxTypeFilter
import com.cashflow.app.ui.screens.profile.ProfileTabScreen
import com.cashflow.app.ui.session.AppSessionViewModel
import com.cashflow.app.ui.session.SessionStage
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import kotlinx.coroutines.launch

private fun mapBackendCategory(raw: String, isIncome: Boolean): PreviewCategory {
    if (isIncome) return PreviewCategory.PEMASUKAN
    return when (raw.trim().lowercase()) {
        "makan", "food" -> PreviewCategory.MAKAN
        "transport", "transportasi" -> PreviewCategory.TRANSPORT
        "belanja", "shopping" -> PreviewCategory.BELANJA
        "tagihan", "bill", "bills", "essential" -> PreviewCategory.TAGIHAN
        "hiburan", "entertainment" -> PreviewCategory.HIBURAN
        "pendidikan", "education" -> PreviewCategory.PENDIDIKAN
        "kesehatan", "health" -> PreviewCategory.KESEHATAN
        else -> PreviewCategory.LAINNYA
    }
}

private fun TransactionDto.toLiveTransactionRow(): LiveTransactionRow {
    val isIncome = txType.equals("income", ignoreCase = true)
    val parsedDate = runCatching { LocalDate.parse(txDate) }.getOrElse { DateFormatter.todayJakarta() }
    val titleText = note.ifBlank { category.replaceFirstChar { it.uppercase() } }
    return LiveTransactionRow(
        backendId = id,
        createdAtIso = createdAt,
        preview = PreviewTransaction(
            id = id.hashCode(),
            title = titleText,
            amountRp = amountRp,
            category = mapBackendCategory(category, isIncome),
            date = parsedDate,
            timeWib = DateFormatter.formatWibTimeOnly(createdAt),
            note = note,
            isIncome = isIncome
        )
    )
}

private fun AgendaEventDto.toLiveGoalItem(): LiveGoalItem {
    val parsedDate = runCatching { LocalDate.parse(dueDate) }.getOrElse { DateFormatter.todayJakarta() }
    val savedRp = if (realizedTxId != null) amountRp else 0L
    val kind = when {
        title.contains("darurat", ignoreCase = true) -> GoalIconKind.SHIELD
        title.contains("laptop", ignoreCase = true) -> GoalIconKind.LAPTOP
        else -> GoalIconKind.PLANE
    }
    return LiveGoalItem(
        backendId = id,
        priority = priority,
        isRealized = realizedTxId != null,
        preview = PreviewGoal(
            id = id.hashCode(),
            title = title,
            savedRp = savedRp,
            targetRp = amountRp,
            dueDate = parsedDate,
            iconKind = kind
        )
    )
}

private sealed interface ActiveSheet {
    data object PurchaseCheck : ActiveSheet
    data object TransactionForm : ActiveSheet
    data class TransactionDetail(val row: LiveTransactionRow) : ActiveSheet
    data object FilterSheet : ActiveSheet
    data object DateInfo : ActiveSheet
    data object AgendaForm : ActiveSheet
    data class AgendaDetail(val event: AgendaEventDto) : ActiveSheet
    data class GoalDetail(val item: LiveGoalItem) : ActiveSheet
    data object GoalForm : ActiveSheet
    data class RunHistoryDetail(val runId: String) : ActiveSheet
    data object ProfileEdit : ActiveSheet
    data object CashSettings : ActiveSheet
    data object Categories : ActiveSheet
    data object Reminder : ActiveSheet
    data object Notifications : ActiveSheet
    data object Period : ActiveSheet
    data object PrivacyInfo : ActiveSheet
    data object ResetDemo : ActiveSheet
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LagoonAppShell(
    appContainer: AppContainer,
    sessionViewModel: AppSessionViewModel,
    sessionState: SessionStage.Authenticated,
    notificationTab: LagoonTab? = null,
    onConsumeNotificationTab: () -> Unit = {}
) {
    val agentViewModel: AgentWorkspaceViewModel = viewModel(
        factory = AgentWorkspaceViewModel.provideFactory(
            cashflowRepository = appContainer.cashflowRepository,
            reminderManager = appContainer.reminderManager,
            currentUsername = { sessionState.username },
            onStateChanged = { horizon -> sessionViewModel.refreshState(horizon) },
            onUnauthorized = sessionViewModel::handleUnauthorized
        )
    )
    val agentState by agentViewModel.uiState.collectAsStateWithLifecycle()

    val liveState = sessionState.state
    val username = sessionState.username
    val isDemo = sessionState.isDemo

    var selectedTab by remember { mutableStateOf(LagoonTab.AGENT) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var selectedTypeFilter by remember { mutableStateOf(TxTypeFilter.ALL) }
    var selectedCategoryFilter by remember { mutableStateOf<PreviewCategory?>(null) }
    var historyEnabled by remember { mutableStateOf(true) }
    var periodDays by remember { mutableIntStateOf(14) }
    var profileName by remember(username) {
        mutableStateOf(username.ifBlank { LagoonSampleData.PROFILE_NAME })
    }
    var bookmarked by remember { mutableStateOf(false) }
    var completedLessonIds by remember { mutableStateOf(setOf(0)) }
    var activeLesson by remember { mutableStateOf<PreviewLesson?>(null) }
    var activeSheet by remember { mutableStateOf<ActiveSheet?>(null) }
    var reminderRefreshKey by remember { mutableIntStateOf(0) }

    var lastFocusedTxId by remember { mutableStateOf<String?>(null) }
    var lastFocusedGoalId by remember { mutableStateOf<String?>(null) }

    var runDetailLoading by remember { mutableStateOf(false) }
    var runDetail by remember { mutableStateOf<AgentRunDetailResponseDto?>(null) }
    var runDetailError by remember { mutableStateOf<String?>(null) }

    val notesScrollState = rememberScrollState()
    val goalsScrollState = rememberScrollState()
    val academyScrollState = rememberScrollState()
    val profileScrollState = rememberScrollState()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    fun showToast(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(notificationTab) {
        if (notificationTab != null) {
            selectedTab = notificationTab
            onConsumeNotificationTab()
        }
    }

    BackHandler(enabled = selectedTab != LagoonTab.AGENT && activeSheet == null && activeLesson == null) {
        selectedTab = LagoonTab.AGENT
    }

    LaunchedEffect(sessionState.statusBanner) {
        val msg = sessionState.statusBanner
        if (!msg.isNullOrBlank()) {
            showToast(msg)
            sessionViewModel.consumeStatusBanner()
        }
    }

    LaunchedEffect(agentState.feedbackMessage) {
        val msg = agentState.feedbackMessage
        if (!msg.isNullOrBlank()) {
            showToast(msg)
            agentViewModel.consumeFeedback()
        }
    }

    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars =
            selectedTab != LagoonTab.AGENT
    }

    val today = remember(liveState?.today) {
        liveState?.today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: DateFormatter.todayJakarta()
    }
    val todayIso = DateFormatter.toApiDate(today)
    val selectedDate = today.plusDays(dayOffset.toLong())
    val mappedTransactions = remember(liveState?.transactions) {
        liveState?.transactions?.map { it.toLiveTransactionRow() } ?: emptyList()
    }
    val visibleTransactions = remember(mappedTransactions, selectedDate) {
        mappedTransactions.filter { it.preview.date == selectedDate }
    }
    val txFocusRequesters = remember(visibleTransactions.map { it.backendId }) {
        visibleTransactions.associate { it.backendId to FocusRequester() }
    }
    val upcomingAgenda = remember(liveState?.agendaEvents) {
        liveState?.agendaEvents?.filter { it.kind != "goal" } ?: emptyList()
    }
    val mappedGoals = remember(liveState?.agendaEvents) {
        liveState?.agendaEvents?.filter { it.kind == "goal" }?.map { it.toLiveGoalItem() } ?: emptyList()
    }
    val goalFocusRequesters = remember(mappedGoals.map { it.backendId }) {
        mappedGoals.associate { it.backendId to FocusRequester() }
    }
    val recentRunIds = remember(liveState?.pendingRunId, agentState.activeRunId, username) {
        buildList {
            liveState?.pendingRunId?.let { add(it) }
            addAll(appContainer.reminderManager.getRecentRunIds(username))
        }.distinct()
    }

    val baselineChart = remember(liveState?.baselineProjection) {
        liveState?.baselineProjection?.let(::parseDigitalTwinChart)
    }
    val riskBadge = computeRiskBadge(
        hasData = liveState != null,
        chart = agentState.activeChart ?: baselineChart,
        hasWatchdogAlert = liveState?.watchdogAlert != null
    )
    val showWatchdog = liveState?.watchdogAlert != null &&
        agentState.dismissedWatchdogVersion != liveState.version

    val lessons = remember { LagoonSampleData.lessons() }
    val reminderLabel = remember(reminderRefreshKey) {
        if (appContainer.reminderManager.isReminderEnabled() && appContainer.reminderManager.hasNotificationPermission()) {
            "${appContainer.reminderManager.formatReminderTime()} WIB"
        } else if (!appContainer.reminderManager.hasNotificationPermission()) {
            "Nonaktif"
        } else {
            "Belum aktif"
        }
    }
    val notificationCount = remember(reminderRefreshKey, liveState?.watchdogAlert) {
        (if (appContainer.reminderManager.isReminderEnabled()) 1 else 0) +
            (if (liveState?.watchdogAlert != null) 1 else 0)
    }
    val liveBalanceRp = liveState?.actualBalanceRp ?: 0L
    val liveAgendaSummary = remember(liveState?.agendaEvents, liveState?.watchdogAlert, liveState?.reserveRp, liveState?.version) {
        when {
            liveState?.watchdogAlert != null -> liveState.watchdogAlert.message
            liveState != null -> "Cadangan minimum ${RupiahFormatter.format(liveState.reserveRp)} · ${liveState.agendaEvents.size} agenda aktif · v${liveState.version}."
            else -> "Tarik atau tekan muat ulang untuk menyinkronkan status terbaru."
        }
    }

    fun dismissSheetWithFocusRestore() {
        val closing = activeSheet
        activeSheet = null
        if (closing is ActiveSheet.TransactionDetail) {
            val req = lastFocusedTxId?.let { txFocusRequesters[it] }
            scope.launch { runCatching { req?.requestFocus() } }
        } else if (closing is ActiveSheet.GoalDetail) {
            val req = lastFocusedGoalId?.let { goalFocusRequesters[it] }
            scope.launch { runCatching { req?.requestFocus() } }
        }
    }

    fun openRunHistory(runId: String) {
        activeSheet = ActiveSheet.RunHistoryDetail(runId)
        runDetailLoading = true
        runDetail = null
        runDetailError = null
        scope.launch {
            appContainer.cashflowRepository.getAgentRun(runId)
                .onSuccess {
                    runDetail = it
                    runDetailLoading = false
                }
                .onFailure {
                    runDetailError = "Gagal memuat riwayat analisis."
                    runDetailLoading = false
                }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            when (selectedTab) {
                LagoonTab.AGENT -> LagoonHomeHeader(
                    firstName = if (username.isBlank()) "" else profileName.substringBefore(' '),
                    isDemo = isDemo,
                    demoBadgeLabel = stringResource(R.string.demo_badge_label),
                    onProfileClick = { selectedTab = LagoonTab.PROFILE }
                )
                LagoonTab.NOTES -> LagoonTopBar(
                    title = LagoonTab.NOTES.label,
                    trailingAction = {
                        RoundAddButton("Tambah transaksi") { activeSheet = ActiveSheet.TransactionForm }
                    }
                )
                LagoonTab.GOALS -> LagoonTopBar(
                    title = LagoonTab.GOALS.label,
                    trailingAction = {
                        RoundAddButton("Tambah target") { activeSheet = ActiveSheet.GoalForm }
                    }
                )
                LagoonTab.ACADEMY -> LagoonTopBar(
                    title = LagoonTab.ACADEMY.label,
                    trailingAction = {
                        IconButton(
                            onClick = {
                                bookmarked = !bookmarked
                                showToast(if (bookmarked) "Pelajaran ditandai" else "Penanda dihapus")
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (bookmarked) LagoonColors.NavActivePill else Color.Transparent)
                        ) {
                            Icon(
                                imageVector = if (bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Tandai pelajaran",
                                tint = LagoonColors.Ink
                            )
                        }
                    }
                )
                LagoonTab.PROFILE -> LagoonTopBar(
                    title = LagoonTab.PROFILE.label,
                    trailingAction = {
                        IconButton(
                            onClick = { activeSheet = ActiveSheet.ProfileEdit },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit profil", tint = LagoonColors.Ink)
                        }
                    }
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    LagoonTab.AGENT -> AgentTabScreen(
                        workspaceState = agentState,
                        headlineAmountRp = liveBalanceRp,
                        summaryText = liveAgendaSummary,
                        riskBadge = riskBadge,
                        baselineChart = baselineChart,
                        watchdogAlert = liveState?.watchdogAlert,
                        showWatchdog = showWatchdog,
                        agendaEvents = liveState?.agendaEvents ?: emptyList(),
                        isOffline = sessionState.isOffline,
                        lastSyncedWib = sessionState.lastSyncedWib,
                        onComposerTextChange = agentViewModel::onComposerTextChange,
                        onSendQuestion = { agentViewModel.submitComposer(liveState) },
                        onOpenPurchaseCheck = { activeSheet = ActiveSheet.PurchaseCheck },
                        onOpenTransactionForm = { activeSheet = ActiveSheet.TransactionForm },
                        onWatchdogSolve = {
                            if (liveState != null) agentViewModel.openConsentForWatchdog(liveState)
                        },
                        onWatchdogDismiss = {
                            if (liveState != null) agentViewModel.dismissWatchdogForVersion(liveState.version)
                        },
                        onSelectHorizon = agentViewModel::selectHorizon,
                        onOpenChartDetails = agentViewModel::openChartDetails,
                        onSelectOption = agentViewModel::selectOption,
                        onApproveOption = agentViewModel::requestApproveConfirmation,
                        onRejectProposal = { agentViewModel.rejectProposal(liveState) },
                        onOpenCounterSheet = agentViewModel::openCounterSheet,
                        onRecalculateStale = agentViewModel::recalculateAfterStale,
                        topContent = {
                            LiveStateStrip(
                                liveState = liveState,
                                riskBadge = riskBadge,
                                isLoading = sessionState.isLoadingState,
                                errorMessage = sessionState.stateError,
                                onRefresh = { sessionViewModel.refreshState(agentState.horizonDays) }
                            )
                        }
                    )
                    LagoonTab.NOTES -> NotesTabScreen(
                        selectedDate = selectedDate,
                        allTransactionsForDate = visibleTransactions,
                        selectedTypeFilter = selectedTypeFilter,
                        selectedCategoryFilter = selectedCategoryFilter,
                        upcomingAgenda = upcomingAgenda,
                        savedPlans = liveState?.savedPlans ?: emptyList(),
                        recentRunIds = recentRunIds,
                        scrollState = notesScrollState,
                        rowFocusRequesters = txFocusRequesters,
                        onPreviousDay = { dayOffset -= 1; selectedCategoryFilter = null },
                        onNextDay = { dayOffset += 1; selectedCategoryFilter = null },
                        onOpenDatePicker = { activeSheet = ActiveSheet.DateInfo },
                        onSelectTypeFilter = { selectedTypeFilter = it },
                        onToggleCategoryFilter = { category ->
                            selectedCategoryFilter = if (selectedCategoryFilter == category) null else category
                        },
                        onClearFilter = {
                            selectedTypeFilter = TxTypeFilter.ALL
                            selectedCategoryFilter = null
                        },
                        onOpenFilterSheet = { activeSheet = ActiveSheet.FilterSheet },
                        onTransactionClick = { row ->
                            lastFocusedTxId = row.backendId
                            activeSheet = ActiveSheet.TransactionDetail(row)
                        },
                        onAddTransactionClick = { activeSheet = ActiveSheet.TransactionForm },
                        onAddAgendaClick = { activeSheet = ActiveSheet.AgendaForm },
                        onAgendaClick = { ev -> activeSheet = ActiveSheet.AgendaDetail(ev) },
                        onRunHistoryClick = ::openRunHistory
                    )
                    LagoonTab.GOALS -> GoalsTabScreen(
                        goals = mappedGoals,
                        scrollState = goalsScrollState,
                        rowFocusRequesters = goalFocusRequesters,
                        onGoalClick = { item ->
                            lastFocusedGoalId = item.backendId
                            activeSheet = ActiveSheet.GoalDetail(item)
                        },
                        onAddGoalClick = { activeSheet = ActiveSheet.GoalForm }
                    )
                    LagoonTab.ACADEMY -> AcademyTabScreen(
                        lessons = lessons,
                        completedLessonIds = completedLessonIds,
                        scrollState = academyScrollState,
                        onLessonClick = { activeLesson = it },
                        onPracticeWithAgent = {
                            // Draf saja di composer Tab Agen (0 panggilan AI).
                            agentViewModel.onComposerTextChange("Bisa belanja Rp200.000 hari ini?")
                            selectedTab = LagoonTab.AGENT
                        }
                    )
                    LagoonTab.PROFILE -> ProfileTabScreen(
                        profileName = profileName,
                        isDemo = isDemo,
                        reminderStatusLabel = reminderLabel,
                        notificationCount = notificationCount,
                        historyEnabled = historyEnabled,
                        periodDays = periodDays,
                        scrollState = profileScrollState,
                        onOpenCashSettings = { activeSheet = ActiveSheet.CashSettings },
                        onOpenCategories = { activeSheet = ActiveSheet.Categories },
                        onOpenReminder = { activeSheet = ActiveSheet.Reminder },
                        onOpenNotifications = { activeSheet = ActiveSheet.Notifications },
                        onToggleHistory = {
                            historyEnabled = !historyEnabled
                            showToast(if (historyEnabled) "Personalisasi aktif" else "Personalisasi nonaktif")
                        },
                        onOpenPeriod = { activeSheet = ActiveSheet.Period },
                        onOpenPrivacy = { activeSheet = ActiveSheet.PrivacyInfo },
                        onOpenResetDemo = { activeSheet = ActiveSheet.ResetDemo },
                        onLogout = sessionViewModel::logout
                    )
                }
            }

            LagoonBottomBar(
                selectedTab = selectedTab,
                onSelectTab = { tapped ->
                    if (tapped == selectedTab) {
                        scope.launch {
                            when (tapped) {
                                LagoonTab.NOTES -> notesScrollState.animateScrollTo(0)
                                LagoonTab.GOALS -> goalsScrollState.animateScrollTo(0)
                                LagoonTab.ACADEMY -> academyScrollState.animateScrollTo(0)
                                LagoonTab.PROFILE -> profileScrollState.animateScrollTo(0)
                                LagoonTab.AGENT -> Unit
                            }
                        }
                    } else {
                        selectedTab = tapped
                    }
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 92.dp)
        )

        // Gerbang Persetujuan C01 (strictly 2 tombol: Izinkan / Batal).
        if (agentState.pendingConsentDraft != null) {
            ConsentGateSheet(
                allowEnabled = !sessionState.isOffline && liveState != null,
                onAllow = { agentViewModel.allowConsentAndRun(liveState) },
                onCancel = agentViewModel::cancelConsent
            )
        }

        // Modal tabel rincian Digital Twin.
        val chartForDetails = agentState.activeChart ?: baselineChart
        if (agentState.showChartDetailsSheet && chartForDetails != null) {
            ChartDetailsBottomSheet(
                chart = chartForDetails,
                onDismiss = agentViewModel::dismissChartDetails
            )
        }

        // Sheet Tawar balik (mencatat penolakan lalu membuka ulang Consent Gate baru).
        if (agentState.showCounterSheet) {
            CounterProposalSheet(
                constraintText = agentState.counterConstraintInput,
                onConstraintChange = agentViewModel::onCounterConstraintChange,
                onSubmit = { agentViewModel.submitCounterProposal(liveState) },
                onDismiss = agentViewModel::dismissCounterSheet
            )
        }

        // Modal konfirmasi persetujuan terpisah (Setujui & simpan).
        val pendingApproval = agentState.pendingApproval
        if (pendingApproval != null) {
            ApproveConfirmationDialog(
                pending = pendingApproval,
                actualBalanceRp = liveBalanceRp,
                currentVersion = liveState?.version ?: pendingApproval.proposalVersion,
                isSubmitting = agentState.isSubmittingDecision,
                isOffline = sessionState.isOffline,
                onConfirm = {
                    if (!sessionState.isOffline) agentViewModel.confirmApproveDecision(liveState)
                },
                onDismiss = agentViewModel::dismissApproveConfirmation
            )
        }

        // Pemutar storyboard animasi Academy (L02).
        val lessonForPlayer = activeLesson
        if (lessonForPlayer != null) {
            AcademyPlayerSheet(
                lesson = lessonForPlayer,
                onMarkCompleted = { id -> completedLessonIds = completedLessonIds + id },
                onPracticeWithAgent = {
                    activeLesson = null
                    agentViewModel.onComposerTextChange("Bisa belanja Rp200.000 hari ini?")
                    selectedTab = LagoonTab.AGENT
                },
                onDismiss = { activeLesson = null }
            )
        }

        val currentSheet = activeSheet
        if (currentSheet != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = ::dismissSheetWithFocusRestore,
                sheetState = sheetState,
                containerColor = LagoonColors.ElevatedSurface,
                shape = RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 22.dp, end = 22.dp, bottom = 30.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeSheetTitle(currentSheet),
                            style = MaterialTheme.typography.headlineSmall,
                            color = LagoonColors.Ink,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = ::dismissSheetWithFocusRestore, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_close), tint = LagoonColors.Ink)
                        }
                    }

                    when (currentSheet) {
                        ActiveSheet.PurchaseCheck -> {
                            var amountInput by remember { mutableStateOf(LagoonSampleData.DEFAULT_CHECK_AMOUNT_RP.toString()) }
                            var dateInput by remember { mutableStateOf(todayIso) }
                            var err by remember { mutableStateOf<String?>(null) }
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedTextField(
                                    value = amountInput,
                                    onValueChange = { amountInput = it.filter(Char::isDigit); err = null },
                                    label = { Text("Nominal belanja (Rp)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = dateInput,
                                    onValueChange = { dateInput = it.trim(); err = null },
                                    label = { Text("Tanggal rencana (YYYY-MM-DD)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                err?.let { LagoonNoticeBanner(it, isDanger = true) }
                                LagoonPrimaryButton(
                                    text = stringResource(R.string.action_continue_consent),
                                    onClick = {
                                        val amt = amountInput.toLongOrNull()
                                        val validDate = runCatching { LocalDate.parse(dateInput) }.getOrNull()
                                        when {
                                            amt == null || amt <= 0L -> err = "Masukkan nominal lebih dari Rp0."
                                            validDate == null || validDate.isBefore(today) -> err = "Tanggal minimal hari ini ($todayIso)."
                                            else -> {
                                                activeSheet = null
                                                selectedTab = LagoonTab.AGENT
                                                agentViewModel.openConsentForPurchaseCheck(amt, dateInput, agentState.horizonDays)
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        ActiveSheet.TransactionForm -> TransactionFormSheetContent(
                            expectedVersion = liveState?.version ?: 1,
                            defaultDate = DateFormatter.toApiDate(selectedDate),
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.TransactionDetail -> TransactionDetailSheetContent(
                            row = currentSheet.row,
                            expectedVersion = liveState?.version ?: 1,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onDelete = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        ActiveSheet.FilterSheet -> {
                            Text("Kategori", style = MaterialTheme.typography.titleSmall, color = LagoonColors.Ink)
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val opts = listOf(null) + PreviewCategory.entries
                                opts.forEach { cat ->
                                    FilterChip(
                                        selected = selectedCategoryFilter == cat,
                                        onClick = {
                                            selectedCategoryFilter = cat
                                            dismissSheetWithFocusRestore()
                                        },
                                        label = { Text(cat?.label ?: "Semua") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = LagoonColors.Primary,
                                            selectedLabelColor = Color.White,
                                            containerColor = LagoonColors.ChipSurface,
                                            labelColor = LagoonColors.Ink
                                        )
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            LagoonSecondaryButton("Reset filter", onClick = {
                                selectedTypeFilter = TxTypeFilter.ALL
                                selectedCategoryFilter = null
                                dismissSheetWithFocusRestore()
                            })
                        }

                        ActiveSheet.DateInfo -> {
                            Text(
                                "Gunakan panah kiri/kanan pada header Catatan untuk melihat tanggal lain.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LagoonColors.Muted
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            LagoonPrimaryButton("Kembali ke hari ini", onClick = {
                                dayOffset = 0
                                selectedCategoryFilter = null
                                dismissSheetWithFocusRestore()
                            })
                        }

                        ActiveSheet.AgendaForm -> AgendaFormSheetContent(
                            expectedVersion = liveState?.version ?: 1,
                            defaultKind = "bill",
                            defaultDate = todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.AgendaDetail -> AgendaDetailSheetContent(
                            event = currentSheet.event,
                            expectedVersion = liveState?.version ?: 1,
                            todayIso = todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onRealize = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            },
                            onDelete = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        ActiveSheet.GoalForm -> AgendaFormSheetContent(
                            expectedVersion = liveState?.version ?: 1,
                            defaultKind = "goal",
                            defaultDate = DateFormatter.toApiDate(today.plusDays(30)),
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.GoalDetail -> GoalDetailSheetContent(
                            item = currentSheet.item,
                            expectedVersion = liveState?.version ?: 1,
                            todayIso = todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onRealize = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            },
                            onDelete = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.RunHistoryDetail -> RunHistoryDetailSheetContent(
                            isLoading = runDetailLoading,
                            detail = runDetail,
                            errorMessage = runDetailError,
                            onDismiss = ::dismissSheetWithFocusRestore
                        )

                        ActiveSheet.ProfileEdit -> {
                            var nameInput by remember { mutableStateOf(profileName) }
                            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                ProfileAvatar(size = 80.dp)
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedTextField(
                                value = nameInput,
                                onValueChange = { nameInput = it },
                                label = { Text("Nama tampilan") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            LagoonPrimaryButton("Simpan perubahan", onClick = {
                                val trimmed = nameInput.trim()
                                if (trimmed.isNotEmpty()) {
                                    profileName = trimmed
                                    dismissSheetWithFocusRestore()
                                    showToast("Nama tampilan diperbarui.")
                                }
                            })
                        }

                        ActiveSheet.CashSettings -> CashSettingsSheetContent(
                            liveState = liveState,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onSave = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        ActiveSheet.Categories -> {
                            PreviewCategory.entries.forEach { category ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable(role = Role.Button) {
                                            selectedCategoryFilter = if (category == PreviewCategory.PEMASUKAN) null else category
                                            selectedTypeFilter = if (category == PreviewCategory.PEMASUKAN) TxTypeFilter.INCOME else TxTypeFilter.ALL
                                            dayOffset = 0
                                            selectedTab = LagoonTab.NOTES
                                            dismissSheetWithFocusRestore()
                                        }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(category.color))
                                    Text(category.label, style = MaterialTheme.typography.bodyMedium, color = LagoonColors.Ink, modifier = Modifier.weight(1f))
                                }
                                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                            }
                        }

                        ActiveSheet.Reminder -> ReminderOptInSheetContent(
                            reminderManager = appContainer.reminderManager,
                            onChanged = { msg ->
                                reminderRefreshKey += 1
                                dismissSheetWithFocusRestore()
                                showToast(msg)
                            },
                            onDismiss = ::dismissSheetWithFocusRestore
                        )

                        ActiveSheet.Notifications -> NotificationsSheetContent(
                            reminderManager = appContainer.reminderManager,
                            liveState = liveState,
                            onOpenAgent = {
                                dismissSheetWithFocusRestore()
                                selectedTab = LagoonTab.AGENT
                            },
                            onDismiss = ::dismissSheetWithFocusRestore
                        )

                        ActiveSheet.Period -> {
                            listOf(7, 14, 30).forEach { days ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable(role = Role.Button) {
                                            periodDays = days
                                            dismissSheetWithFocusRestore()
                                            showToast("Periode acuan diubah ke $days hari.")
                                        }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("$days hari", style = MaterialTheme.typography.bodyMedium, color = LagoonColors.Ink, modifier = Modifier.weight(1f))
                                    if (periodDays == days) {
                                        Icon(Icons.Outlined.Check, contentDescription = "Dipilih", tint = LagoonColors.Primary)
                                    }
                                }
                                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                            }
                        }

                        ActiveSheet.PrivacyInfo -> {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    stringResource(R.string.auth_privacy_notice, AppConfig.APP_NAME),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LagoonColors.Ink
                                )
                                LagoonNoticeBanner(stringResource(R.string.consent_excluded_body))
                                LagoonPrimaryButton("Mengerti", onClick = ::dismissSheetWithFocusRestore)
                            }
                        }

                        ActiveSheet.ResetDemo -> {
                            Text(
                                stringResource(R.string.dialog_reset_f01_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LagoonColors.Ink
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            LagoonSecondaryButton(
                                text = stringResource(R.string.action_confirm_reset),
                                isDanger = true,
                                onClick = {
                                    dismissSheetWithFocusRestore()
                                    agentViewModel.resetOnAccountReset()
                                    sessionViewModel.resetDemoF01()
                                }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LagoonSecondaryButton(stringResource(R.string.action_cancel), onClick = ::dismissSheetWithFocusRestore)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundAddButton(contentDescription: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(38.dp).clip(CircleShape).background(LagoonColors.Primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Add, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun LiveStateStrip(
    liveState: StateDto?,
    riskBadge: com.cashflow.app.core.model.RiskBadgeKind,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.CardWhite)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        when {
            errorMessage != null && liveState == null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("! $errorMessage", style = MaterialTheme.typography.bodySmall, color = LagoonColors.DangerText, modifier = Modifier.weight(1f))
                    IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.action_retry), tint = LagoonColors.Primary)
                    }
                }
            }
            liveState == null || isLoading -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(color = LagoonColors.Primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.state_loading), style = MaterialTheme.typography.bodySmall, color = LagoonColors.Muted)
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "${stringResource(R.string.strip_actual_balance)} · ${DateFormatter.formatDisplay(liveState.today)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = LagoonColors.Muted
                            )
                            RiskBadgeChip(kind = riskBadge)
                        }
                        Text(RupiahFormatter.format(liveState.actualBalanceRp), style = MaterialTheme.typography.titleLarge, color = LagoonColors.Ink)
                        Text(
                            "${stringResource(R.string.strip_reserve)}: ${RupiahFormatter.format(liveState.reserveRp)} · ${stringResource(R.string.state_version_badge, liveState.version)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted
                        )
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.action_retry), tint = LagoonColors.Ink)
                    }
                }
            }
        }
    }
}

private fun activeSheetTitle(sheet: ActiveSheet): String = when (sheet) {
    ActiveSheet.PurchaseCheck -> "Cek rencana belanja"
    ActiveSheet.TransactionForm -> "Catat transaksi"
    is ActiveSheet.TransactionDetail -> "Detail transaksi"
    ActiveSheet.FilterSheet -> "Filter transaksi"
    ActiveSheet.DateInfo -> "Pilih tanggal"
    ActiveSheet.AgendaForm -> "Tambah agenda"
    is ActiveSheet.AgendaDetail -> "Detail agenda"
    is ActiveSheet.GoalDetail -> "Detail target"
    ActiveSheet.GoalForm -> "Target baru"
    is ActiveSheet.RunHistoryDetail -> "Riwayat analisis"
    ActiveSheet.ProfileEdit -> "Edit profil"
    ActiveSheet.CashSettings -> "Saldo dan cadangan"
    ActiveSheet.Categories -> "Kategori transaksi"
    ActiveSheet.Reminder -> "Pengingat harian"
    ActiveSheet.Notifications -> "Notifikasi"
    ActiveSheet.Period -> "Periode acuan"
    ActiveSheet.PrivacyInfo -> "Privasi data"
    ActiveSheet.ResetDemo -> "Reset data demo?"
}
