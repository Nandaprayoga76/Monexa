/**
 * Shell utama hibrida 5 tab Lagoon v2.0: Dasbor, Catatan, Target, Academy, Kalender,
 * dock Agen persisten lintas tab dengan ui_context, layar penuh Agen & Profil, dan CRUD penuh.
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cashflow.app.AppContainer
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.RepeatRuleExpander
import com.cashflow.app.core.model.computeRiskBadge
import com.cashflow.app.core.model.parseDigitalTwinChart
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.MutateRequestDto
import com.cashflow.app.data.remote.dto.SavingsGoalDto
import com.cashflow.app.data.remote.dto.TransactionDto
import com.cashflow.app.data.remote.dto.UiContextDto
import com.cashflow.app.ui.components.LagoonBottomBar
import com.cashflow.app.ui.components.LagoonHomeHeader
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.components.LagoonTab
import com.cashflow.app.ui.components.LagoonTopBar
import com.cashflow.app.ui.components.PersistentAgentDock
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
import com.cashflow.app.ui.screens.calendar.CalendarAgendaItem
import com.cashflow.app.ui.screens.calendar.CalendarFilter
import com.cashflow.app.ui.screens.calendar.CalendarTabScreen
import com.cashflow.app.ui.screens.dashboard.DashboardBillKpi
import com.cashflow.app.ui.screens.dashboard.DashboardGoalKpi
import com.cashflow.app.ui.screens.dashboard.DashboardRecentTx
import com.cashflow.app.ui.screens.dashboard.DashboardTabScreen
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
import java.time.YearMonth
import kotlinx.coroutines.launch

private const val DEMO_DEFICIT_TITLE = "Pinjol"
private const val DEMO_DEFICIT_AMOUNT_RP = 15_000_000L
private const val DASHBOARD_BILL_LOOKAHEAD_DAYS = 60L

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
    // Fallback judul transaksi ke category/default, jangan pernah memakai note privat.
    val displayTitle = title.ifBlank { category.ifBlank { "Transaksi" }.replaceFirstChar { it.uppercase() } }
    val displayTime = txTime.take(5).takeIf { it.contains(':') && it != "00:00" }
        ?.replace(':', '.')
        ?: DateFormatter.formatWibTimeOnly(createdAt)
    return LiveTransactionRow(
        backendId = id,
        createdAtIso = createdAt,
        preview = PreviewTransaction(
            id = id.hashCode(),
            title = displayTitle,
            amountRp = amountRp,
            category = mapBackendCategory(category, isIncome),
            date = parsedDate,
            timeWib = displayTime,
            note = note,
            isIncome = isIncome
        )
    )
}

private fun SavingsGoalDto.toLiveGoalItem(todayIso: String): LiveGoalItem {
    val parsedDate = runCatching { LocalDate.parse(dueDate) }.getOrElse { DateFormatter.todayJakarta() }
    val iconKind = when (icon.trim().lowercase()) {
        "plane", "travel", "liburan" -> GoalIconKind.PLANE
        "laptop", "device", "gadget" -> GoalIconKind.LAPTOP
        "shield", "emergency", "darurat" -> GoalIconKind.SHIELD
        else -> when {
            title.contains("darurat", ignoreCase = true) -> GoalIconKind.SHIELD
            title.contains("laptop", ignoreCase = true) -> GoalIconKind.LAPTOP
            else -> GoalIconKind.PLANE
        }
    }
    return LiveGoalItem(
        backendId = id,
        priority = priority,
        isRealized = savedRp >= targetRp,
        preview = PreviewGoal(
            id = id.hashCode(),
            title = title,
            savedRp = savedRp,
            targetRp = targetRp,
            dueDate = parsedDate,
            iconKind = iconKind
        ),
        isDeferred = deferredUntil != null && deferredUntil >= todayIso,
        deferredUntil = deferredUntil,
        iconKey = icon
    )
}

private fun LagoonTab.toUiContextTabName(): String = when (this) {
    LagoonTab.DASHBOARD -> "dashboard"
    LagoonTab.NOTES -> "notes"
    LagoonTab.GOALS -> "goals"
    LagoonTab.ACADEMY -> "academy"
    LagoonTab.CALENDAR -> "calendar"
}

private sealed interface ActiveSheet {
    data class TransactionForm(val existing: TransactionDto? = null) : ActiveSheet
    data class TransactionDetail(val row: LiveTransactionRow) : ActiveSheet
    data object FilterSheet : ActiveSheet
    data object DateInfo : ActiveSheet
    data class AgendaForm(val existing: AgendaEventDto? = null) : ActiveSheet
    data class AgendaDetail(val event: AgendaEventDto, val occurrenceDate: String) : ActiveSheet
    data class GoalDetail(val item: LiveGoalItem) : ActiveSheet
    data class GoalForm(val existing: SavingsGoalDto? = null) : ActiveSheet
    data class GoalContribute(val item: LiveGoalItem) : ActiveSheet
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
            onUnauthorized = sessionViewModel::handleUnauthorized,
            onSessionConsentGranted = { sessionViewModel.updateLocalConsent(true) }
        )
    )
    val agentState by agentViewModel.uiState.collectAsStateWithLifecycle()

    val liveState = sessionState.state
    val username = sessionState.username
    val isDemo = sessionState.isDemo

    var selectedTab by remember { mutableStateOf(LagoonTab.DASHBOARD) }
    var showProfileScreen by remember { mutableStateOf(false) }
    var showAgentThread by remember { mutableStateOf(false) }
    var agentReturnTab by remember { mutableStateOf(LagoonTab.DASHBOARD) }

    var dayOffset by remember { mutableIntStateOf(0) }
    var notesSearchQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf(TxTypeFilter.ALL) }
    var selectedCategoryFilter by remember { mutableStateOf<PreviewCategory?>(null) }

    var displayedMonth by remember { mutableStateOf(YearMonth.from(DateFormatter.todayJakarta())) }
    var selectedCalendarDate by remember { mutableStateOf<LocalDate?>(null) }
    var calendarFilter by remember { mutableStateOf(CalendarFilter.ALL) }

    var bookmarked by remember { mutableStateOf(false) }
    var completedLessonIds by remember { mutableStateOf(setOf(0)) }
    var activeLesson by remember { mutableStateOf<PreviewLesson?>(null) }
    var activeSheet by remember { mutableStateOf<ActiveSheet?>(null) }
    var showRevokeConsentDialog by remember { mutableStateOf(false) }
    var reminderRefreshKey by remember { mutableIntStateOf(0) }

    var lastFocusedTxId by remember { mutableStateOf<String?>(null) }
    var lastFocusedGoalId by remember { mutableStateOf<String?>(null) }

    var runDetailLoading by remember { mutableStateOf(false) }
    var runDetail by remember { mutableStateOf<AgentRunDetailResponseDto?>(null) }
    var runDetailError by remember { mutableStateOf<String?>(null) }

    val dashboardScrollState = rememberScrollState()
    val notesScrollState = rememberScrollState()
    val goalsScrollState = rememberScrollState()
    val academyScrollState = rememberScrollState()
    val calendarScrollState = rememberScrollState()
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

    LaunchedEffect(Unit) {
        agentViewModel.loadActiveThread()
    }

    LaunchedEffect(notificationTab) {
        if (notificationTab != null) {
            showAgentThread = false
            showProfileScreen = false
            selectedTab = notificationTab
            onConsumeNotificationTab()
        }
    }

    BackHandler(enabled = showAgentThread && activeSheet == null && activeLesson == null) {
        showAgentThread = false
        selectedTab = agentReturnTab
    }
    BackHandler(enabled = !showAgentThread && showProfileScreen && activeSheet == null && activeLesson == null) {
        showProfileScreen = false
    }
    BackHandler(enabled = !showAgentThread && !showProfileScreen && selectedTab != LagoonTab.DASHBOARD && activeSheet == null && activeLesson == null) {
        selectedTab = LagoonTab.DASHBOARD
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
        val isDarkGradientHeader = !showAgentThread && !showProfileScreen && selectedTab == LagoonTab.DASHBOARD
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDarkGradientHeader
    }

    val today = remember(liveState?.today) {
        liveState?.today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: DateFormatter.todayJakarta()
    }
    val todayIso = DateFormatter.toApiDate(today)
    val selectedNotesDate = today.plusDays(dayOffset.toLong())

    val displayName = sessionState.displayName
        .ifBlank { liveState?.user?.displayName.orEmpty() }
        .ifBlank { username.ifBlank { LagoonSampleData.PROFILE_NAME } }
    val firstName = displayName.trim().substringBefore(' ')
    val preferences = liveState?.preferences
    val historyEnabled = preferences?.useHistory ?: true
    val periodDays = preferences?.behaviorPeriodDays ?: 14
    val aiConsentGranted = preferences?.aiConsentGranted ?: false

    val txDtosById = remember(liveState?.transactions) {
        liveState?.transactions?.associateBy { it.id } ?: emptyMap()
    }
    val goalDtosById = remember(liveState?.savingsGoals) {
        liveState?.savingsGoals?.associateBy { it.id } ?: emptyMap()
    }
    val agendaDtosById = remember(liveState?.agendaEvents) {
        liveState?.agendaEvents?.associateBy { it.id } ?: emptyMap()
    }

    val allMappedTransactions = remember(liveState?.transactions) {
        liveState?.transactions?.map { it.toLiveTransactionRow() } ?: emptyList()
    }
    val txFocusRequesters = remember(allMappedTransactions.map { it.backendId }) {
        allMappedTransactions.associate { it.backendId to FocusRequester() }
    }
    val mappedGoals = remember(liveState?.savingsGoals, todayIso) {
        liveState?.savingsGoals?.map { it.toLiveGoalItem(todayIso) } ?: emptyList()
    }
    val goalFocusRequesters = remember(mappedGoals.map { it.backendId }) {
        mappedGoals.associate { it.backendId to FocusRequester() }
    }
    val calendarItems = remember(liveState?.agendaEvents) {
        liveState?.agendaEvents?.map { ev ->
            CalendarAgendaItem(
                eventId = ev.id,
                title = ev.title,
                kind = ev.kind,
                amountRp = ev.amountRp,
                priority = ev.priority,
                dueDateIso = ev.dueDate,
                repeatRule = ev.repeatRule.toModel(),
                realizedDates = ev.realizedDates.toSet()
            )
        } ?: emptyList()
    }
    val demoDeficitEvent = remember(liveState?.agendaEvents) {
        liveState?.agendaEvents?.firstOrNull {
            it.kind == "bill" &&
                it.title.equals(DEMO_DEFICIT_TITLE, ignoreCase = true) &&
                it.amountRp == DEMO_DEFICIT_AMOUNT_RP
        }
    }

    val netCashflowRp = remember(liveState?.transactions) {
        val txs = liveState?.transactions ?: return@remember 0L
        var income = 0L
        var expense = 0L
        txs.forEach { tx ->
            if (tx.txType.equals("income", ignoreCase = true)) income += tx.amountRp else expense += tx.amountRp
        }
        income - expense
    }
    val nextBillKpi = remember(calendarItems, today) {
        calendarItems
            .filter { it.kind == "bill" || it.kind == "essential" }
            .mapNotNull { item ->
                val start = runCatching { LocalDate.parse(item.dueDateIso) }.getOrNull() ?: return@mapNotNull null
                RepeatRuleExpander.nextRelevantOccurrence(
                    eventId = item.eventId,
                    title = item.title,
                    kind = item.kind,
                    amountRp = item.amountRp,
                    priority = item.priority,
                    startDate = start,
                    repeatRule = item.repeatRule,
                    realizedDates = item.realizedDates,
                    today = today,
                    lookaheadDays = DASHBOARD_BILL_LOOKAHEAD_DAYS
                )?.takeIf { !it.isRealized }
            }
            .minByOrNull { it.occurrenceDate }
            ?.let { occ ->
                DashboardBillKpi(
                    eventId = occ.eventId,
                    title = occ.title,
                    amountRp = occ.amountRp,
                    dueDateIso = DateFormatter.toApiDate(occ.occurrenceDate)
                )
            }
    }
    val topGoalKpi = remember(mappedGoals) {
        mappedGoals
            .sortedWith(compareBy<LiveGoalItem> { it.isRealized }.thenByDescending { it.priority })
            .firstOrNull()
            ?.let { item ->
                DashboardGoalKpi(
                    goalId = item.backendId,
                    title = item.preview.title,
                    savedRp = item.preview.savedRp,
                    targetRp = item.preview.targetRp,
                    progressPercent = item.preview.progressPercent
                )
            }
    }
    val recentTransactionsKpi = remember(liveState?.transactions) {
        (liveState?.transactions ?: emptyList())
            .sortedWith(
                compareByDescending<TransactionDto> { it.txDate }
                    .thenByDescending { it.txTime }
                    .thenByDescending { it.createdAt }
            )
            .take(3)
            .map { dto ->
                val isIncome = dto.txType.equals("income", ignoreCase = true)
                DashboardRecentTx(
                    txId = dto.id,
                    title = dto.title.ifBlank { dto.category.ifBlank { "Transaksi" }.replaceFirstChar { it.uppercase() } },
                    category = dto.category.replaceFirstChar { it.uppercase() },
                    dateLabel = DateFormatter.formatDisplay(dto.txDate),
                    amountRp = dto.amountRp,
                    isIncome = isIncome
                )
            }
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
    val hasDockAlert = liveState?.watchdogAlert != null || agentState.activeProposalId != null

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

    fun buildCurrentUiContext(
        overrideEntityType: String? = null,
        overrideEntityId: String? = null
    ): UiContextDto {
        val activeTabName = if (showProfileScreen) "profile" else selectedTab.toUiContextTabName()
        val ctxDate = if (selectedTab == LagoonTab.CALENDAR && selectedCalendarDate != null) {
            DateFormatter.toApiDate(selectedCalendarDate!!)
        } else {
            todayIso
        }
        val (entityType, entityId) = when {
            overrideEntityType != null && overrideEntityId != null -> overrideEntityType to overrideEntityId
            activeSheet is ActiveSheet.GoalDetail -> "goal" to (activeSheet as ActiveSheet.GoalDetail).item.backendId
            activeSheet is ActiveSheet.TransactionDetail -> "transaction" to (activeSheet as ActiveSheet.TransactionDetail).row.backendId
            activeSheet is ActiveSheet.AgendaDetail -> "agenda_event" to (activeSheet as ActiveSheet.AgendaDetail).event.id
            else -> null to null
        }
        return UiContextDto(
            activeTab = activeTabName,
            selectedDate = ctxDate,
            focusedEntityType = entityType,
            focusedEntityId = entityId
        )
    }

    fun openAgentThreadScreen(fromTab: LagoonTab = selectedTab) {
        if (!showAgentThread) {
            agentReturnTab = fromTab
            showAgentThread = true
            agentViewModel.loadActiveThread(preserveActiveRun = true)
        }
    }

    fun submitFromDock() {
        val uiCtx = buildCurrentUiContext()
        openAgentThreadScreen(selectedTab)
        agentViewModel.submitComposer(liveState, uiCtx)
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
        when {
            showAgentThread -> {
                AgentTabScreen(
                    workspaceState = agentState,
                    firstName = firstName,
                    riskBadge = riskBadge,
                    agendaEvents = liveState?.agendaEvents ?: emptyList(),
                    savingsGoals = liveState?.savingsGoals ?: emptyList(),
                    isOffline = sessionState.isOffline,
                    lastSyncedWib = sessionState.lastSyncedWib,
                    onBack = {
                        showAgentThread = false
                        selectedTab = agentReturnTab
                    },
                    onNewChat = agentViewModel::startNewThread,
                    onAiStatusClick = { activeSheet = ActiveSheet.PrivacyInfo },
                    onComposerTextChange = agentViewModel::onComposerTextChange,
                    onSendQuestion = {
                        agentViewModel.submitComposer(liveState, buildCurrentUiContext())
                    },
                    onSelectHorizon = agentViewModel::selectHorizon,
                    onOpenChartDetails = agentViewModel::openChartDetails,
                    onSelectOption = agentViewModel::selectOption,
                    onApproveOption = agentViewModel::requestApproveConfirmation,
                    onApproveDraft = { agentViewModel.approveMutationDraft(liveState) },
                    onRejectProposal = { agentViewModel.rejectProposal(liveState) },
                    onOpenCounterSheet = agentViewModel::openCounterSheet,
                    onRecalculateStale = { agentViewModel.recalculateAfterStale(liveState) }
                )
            }

            showProfileScreen -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    LagoonTopBar(
                        title = stringResource(R.string.nav_profil),
                        onBackClick = { showProfileScreen = false },
                        trailingAction = {
                            IconButton(
                                onClick = { activeSheet = ActiveSheet.ProfileEdit },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = stringResource(R.string.profile_edit_title),
                                    tint = LagoonColors.Ink
                                )
                            }
                        }
                    )
                    ProfileTabScreen(
                        profileName = displayName,
                        isDemo = isDemo,
                        reminderStatusLabel = reminderLabel,
                        notificationCount = notificationCount,
                        historyEnabled = historyEnabled,
                        periodDays = periodDays,
                        scrollState = profileScrollState,
                        username = username,
                        aiConsentGranted = aiConsentGranted,
                        onToggleAiConsent = {
                            if (liveState != null) {
                                if (aiConsentGranted) {
                                    showRevokeConsentDialog = true
                                } else {
                                    sessionViewModel.executeMutation(
                                        MutateRequestDto(
                                            operation = "update_profile",
                                            expectedVersion = liveState.version,
                                            aiConsentGranted = true
                                        ),
                                        "Izin ${AppConfig.CLOUD_AI_LABEL} diaktifkan."
                                    ) { res ->
                                        if (res.isSuccess) sessionViewModel.updateLocalConsent(true)
                                    }
                                }
                            }
                        },
                        deficitModeActive = demoDeficitEvent != null,
                        onToggleDeficitMode = if (isDemo) {
                            {
                                if (liveState != null) {
                                    val existingDeficit = demoDeficitEvent
                                    if (existingDeficit == null) {
                                        sessionViewModel.executeMutation(
                                            MutateRequestDto(
                                                operation = "add_agenda_event",
                                                expectedVersion = liveState.version,
                                                kind = "bill",
                                                title = DEMO_DEFICIT_TITLE,
                                                amountRp = DEMO_DEFICIT_AMOUNT_RP,
                                                dueDate = DateFormatter.toApiDate(today.plusDays(1)),
                                                priority = 5
                                            ),
                                            "Simulasi Mode Defisit diaktifkan."
                                        )
                                    } else {
                                        sessionViewModel.executeMutation(
                                            MutateRequestDto(
                                                operation = "delete_agenda_event",
                                                expectedVersion = liveState.version,
                                                agendaEventId = existingDeficit.id
                                            ),
                                            "Simulasi Mode Defisit dinonaktifkan."
                                        )
                                    }
                                }
                            }
                        } else null,
                        reserveSummaryLabel = liveState?.let { RupiahFormatter.format(it.reserveRp) },
                        onOpenCashSettings = { activeSheet = ActiveSheet.CashSettings },
                        onOpenCategories = { activeSheet = ActiveSheet.Categories },
                        onOpenReminder = { activeSheet = ActiveSheet.Reminder },
                        onOpenNotifications = { activeSheet = ActiveSheet.Notifications },
                        onToggleHistory = {
                            if (liveState != null) {
                                val nextVal = !historyEnabled
                                sessionViewModel.executeMutation(
                                    MutateRequestDto(
                                        operation = "update_profile",
                                        expectedVersion = liveState.version,
                                        useHistory = nextVal
                                    ),
                                    if (nextVal) "Personalisasi riwayat aktif." else "Personalisasi riwayat nonaktif."
                                )
                            }
                        },
                        onOpenPeriod = { activeSheet = ActiveSheet.Period },
                        onOpenPrivacy = { activeSheet = ActiveSheet.PrivacyInfo },
                        onOpenResetDemo = { activeSheet = ActiveSheet.ResetDemo },
                        onLogout = sessionViewModel::logout,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    when (selectedTab) {
                        LagoonTab.DASHBOARD -> LagoonHomeHeader(
                            firstName = firstName,
                            isDemo = isDemo,
                            demoBadgeLabel = stringResource(R.string.demo_badge_label),
                            onProfileClick = { showProfileScreen = true }
                        )
                        LagoonTab.NOTES -> LagoonTopBar(
                            title = LagoonTab.NOTES.label,
                            trailingAction = {
                                RoundAddButton("Tambah transaksi") {
                                    activeSheet = ActiveSheet.TransactionForm(null)
                                }
                            }
                        )
                        LagoonTab.GOALS -> LagoonTopBar(
                            title = LagoonTab.GOALS.label,
                            trailingAction = {
                                RoundAddButton("Tambah target") {
                                    activeSheet = ActiveSheet.GoalForm(null)
                                }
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
                        LagoonTab.CALENDAR -> LagoonTopBar(
                            title = LagoonTab.CALENDAR.label,
                            trailingAction = {
                                RoundAddButton("Tambah agenda") {
                                    activeSheet = ActiveSheet.AgendaForm(null)
                                }
                            }
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (selectedTab) {
                            LagoonTab.DASHBOARD -> DashboardTabScreen(
                                wibDateLabel = DateFormatter.formatDisplay(todayIso),
                                actualBalanceRp = liveBalanceRp,
                                safeToSpendRp = liveState?.safeToSpendRp ?: 0L,
                                netCashflowRp = netCashflowRp,
                                showDeficitBanner = showWatchdog,
                                alertMessage = liveState?.watchdogAlert?.message.orEmpty(),
                                nextBill = nextBillKpi,
                                topGoal = topGoalKpi,
                                recentTransactions = recentTransactionsKpi,
                                onDeficitAction = {
                                    if (liveState != null) {
                                        val ctx = buildCurrentUiContext()
                                        openAgentThreadScreen(LagoonTab.DASHBOARD)
                                        agentViewModel.openConsentForWatchdog(liveState, ctx)
                                    }
                                },
                                onDismissDeficit = {
                                    if (liveState != null) {
                                        agentViewModel.dismissWatchdogForVersion(liveState.version)
                                    }
                                },
                                onBalanceClick = { activeSheet = ActiveSheet.CashSettings },
                                onBillsClick = { selectedTab = LagoonTab.CALENDAR },
                                onGoalsClick = { selectedTab = LagoonTab.GOALS },
                                onSeeAllTransactions = { selectedTab = LagoonTab.NOTES },
                                onTransactionClick = { recent ->
                                    val row = allMappedTransactions.firstOrNull { it.backendId == recent.txId }
                                    if (row != null) {
                                        lastFocusedTxId = row.backendId
                                        activeSheet = ActiveSheet.TransactionDetail(row)
                                    }
                                },
                                scrollState = dashboardScrollState
                            )
                            LagoonTab.NOTES -> NotesTabScreen(
                                selectedDate = selectedNotesDate,
                                allTransactionsForDate = allMappedTransactions,
                                selectedTypeFilter = selectedTypeFilter,
                                selectedCategoryFilter = selectedCategoryFilter,
                                upcomingAgenda = liveState?.agendaEvents ?: emptyList(),
                                savedPlans = liveState?.savedPlans ?: emptyList(),
                                recentRunIds = recentRunIds,
                                scrollState = notesScrollState,
                                rowFocusRequesters = txFocusRequesters,
                                searchQuery = notesSearchQuery,
                                onSearchQueryChange = { notesSearchQuery = it },
                                groupByDate = true,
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
                                    notesSearchQuery = ""
                                },
                                onOpenFilterSheet = { activeSheet = ActiveSheet.FilterSheet },
                                onTransactionClick = { row ->
                                    lastFocusedTxId = row.backendId
                                    activeSheet = ActiveSheet.TransactionDetail(row)
                                },
                                onAddTransactionClick = { activeSheet = ActiveSheet.TransactionForm(null) },
                                onAddAgendaClick = { activeSheet = ActiveSheet.AgendaForm(null) },
                                onAgendaClick = { ev, occDate ->
                                    activeSheet = ActiveSheet.AgendaDetail(event = ev, occurrenceDate = occDate)
                                },
                                onRunHistoryClick = ::openRunHistory,
                                todayDate = today
                            )
                            LagoonTab.GOALS -> GoalsTabScreen(
                                goals = mappedGoals,
                                scrollState = goalsScrollState,
                                rowFocusRequesters = goalFocusRequesters,
                                onGoalClick = { item ->
                                    lastFocusedGoalId = item.backendId
                                    activeSheet = ActiveSheet.GoalDetail(item)
                                },
                                onAddGoalClick = { activeSheet = ActiveSheet.GoalForm(null) },
                                onContributeGoalClick = { item ->
                                    activeSheet = ActiveSheet.GoalContribute(item)
                                }
                            )
                            LagoonTab.ACADEMY -> AcademyTabScreen(
                                lessons = lessons,
                                completedLessonIds = completedLessonIds,
                                scrollState = academyScrollState,
                                onLessonClick = { activeLesson = it },
                                onPracticeWithAgent = {
                                    // Draf saja di komposer Agen persisten (0 panggilan AI).
                                    agentViewModel.onComposerTextChange("Bisa belanja Rp200.000 hari ini?")
                                    showToast("Draf dimasukkan ke komposer Agen.")
                                }
                            )
                            LagoonTab.CALENDAR -> CalendarTabScreen(
                                displayedMonth = displayedMonth,
                                selectedDate = selectedCalendarDate,
                                filter = calendarFilter,
                                agendaItems = calendarItems,
                                todayDate = today,
                                scrollState = calendarScrollState,
                                onPreviousMonth = { displayedMonth = displayedMonth.minusMonths(1) },
                                onNextMonth = { displayedMonth = displayedMonth.plusMonths(1) },
                                onSelectDate = { selectedCalendarDate = it },
                                onSelectFilter = { calendarFilter = it },
                                onOccurrenceClick = { occ ->
                                    val dto = agendaDtosById[occ.eventId]
                                    if (dto != null) {
                                        activeSheet = ActiveSheet.AgendaDetail(
                                            event = dto,
                                            occurrenceDate = DateFormatter.toApiDate(occ.occurrenceDate)
                                        )
                                    }
                                },
                                onAddAgendaClick = { activeSheet = ActiveSheet.AgendaForm(null) }
                            )
                        }
                    }

                    PersistentAgentDock(
                        composerText = agentState.composerText,
                        onComposerTextChange = agentViewModel::onComposerTextChange,
                        onSubmit = ::submitFromDock,
                        onOpenAgent = { openAgentThreadScreen(selectedTab) },
                        onAiStatusClick = { activeSheet = ActiveSheet.PrivacyInfo },
                        hasAlert = hasDockAlert,
                        isRunning = agentState.isRunning
                    )

                    LagoonBottomBar(
                        selectedTab = selectedTab,
                        onSelectTab = { tapped ->
                            if (tapped == selectedTab) {
                                scope.launch {
                                    when (tapped) {
                                        LagoonTab.DASHBOARD -> dashboardScrollState.animateScrollTo(0)
                                        LagoonTab.NOTES -> notesScrollState.animateScrollTo(0)
                                        LagoonTab.GOALS -> goalsScrollState.animateScrollTo(0)
                                        LagoonTab.ACADEMY -> academyScrollState.animateScrollTo(0)
                                        LagoonTab.CALENDAR -> calendarScrollState.animateScrollTo(0)
                                    }
                                }
                            } else {
                                selectedTab = tapped
                            }
                        }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = if (showAgentThread || showProfileScreen) 92.dp else 168.dp)
        )

        if (showRevokeConsentDialog && liveState != null) {
            AlertDialog(
                onDismissRequest = { showRevokeConsentDialog = false },
                containerColor = LagoonColors.ElevatedSurface,
                title = {
                    Text(
                        text = "Cabut izin ${AppConfig.CLOUD_AI_LABEL}?",
                        style = MaterialTheme.typography.titleMedium,
                        color = LagoonColors.Ink
                    )
                },
                text = {
                    Text(
                        text = "Analisis AI berikutnya akan meminta persetujuanmu kembali sebelum mengirim ringkasan ter-samarkan.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LagoonColors.Ink
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showRevokeConsentDialog = false
                            sessionViewModel.executeMutation(
                                MutateRequestDto(
                                    operation = "update_profile",
                                    expectedVersion = liveState.version,
                                    aiConsentGranted = false
                                ),
                                "Izin ${AppConfig.CLOUD_AI_LABEL} dicabut."
                            ) { res ->
                                if (res.isSuccess) sessionViewModel.updateLocalConsent(false)
                            }
                        }
                    ) {
                        Text("Cabut izin", color = LagoonColors.DangerText, style = MaterialTheme.typography.labelLarge)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRevokeConsentDialog = false }) {
                        Text(stringResource(R.string.action_cancel), color = LagoonColors.Muted, style = MaterialTheme.typography.labelLarge)
                    }
                }
            )
        }

        // Gerbang Persetujuan sesi (strictly 2 tombol: Izinkan / Batal).
        if (agentState.pendingConsentDraft != null) {
            ConsentGateSheet(
                allowEnabled = !sessionState.isOffline && liveState != null,
                onAllow = { agentViewModel.allowConsentAndRun(liveState) },
                onCancel = agentViewModel::cancelConsent
            )
        }

        val chartForDetails = agentState.activeChart ?: baselineChart
        if (agentState.showChartDetailsSheet && chartForDetails != null) {
            ChartDetailsBottomSheet(
                chart = chartForDetails,
                onDismiss = agentViewModel::dismissChartDetails
            )
        }

        if (agentState.showCounterSheet) {
            CounterProposalSheet(
                constraintText = agentState.counterConstraintInput,
                onConstraintChange = agentViewModel::onCounterConstraintChange,
                onSubmit = { agentViewModel.submitCounterProposal(liveState) },
                onDismiss = agentViewModel::dismissCounterSheet
            )
        }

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

        val lessonForPlayer = activeLesson
        if (lessonForPlayer != null) {
            AcademyPlayerSheet(
                lesson = lessonForPlayer,
                onMarkCompleted = { id -> completedLessonIds = completedLessonIds + id },
                onPracticeWithAgent = {
                    activeLesson = null
                    agentViewModel.onComposerTextChange("Bisa belanja Rp200.000 hari ini?")
                    showToast("Draf dimasukkan ke komposer Agen.")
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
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
                        is ActiveSheet.TransactionForm -> TransactionFormSheetContent(
                            expectedVersion = liveState?.version ?: 1,
                            todayIso = todayIso,
                            defaultDate = currentSheet.existing?.txDate ?: todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            existing = currentSheet.existing,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.TransactionDetail -> {
                            val txDto = txDtosById[currentSheet.row.backendId]
                            TransactionDetailSheetContent(
                                row = currentSheet.row,
                                dto = txDto,
                                expectedVersion = liveState?.version ?: 1,
                                isMutating = sessionState.isMutating,
                                isOffline = sessionState.isOffline,
                                onEditClick = {
                                    activeSheet = ActiveSheet.TransactionForm(existing = txDto)
                                },
                                onDelete = { req, msg ->
                                    sessionViewModel.executeMutation(req, msg) { res ->
                                        if (res.isSuccess) dismissSheetWithFocusRestore()
                                    }
                                }
                            )
                        }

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
                                notesSearchQuery = ""
                                dismissSheetWithFocusRestore()
                            })
                        }

                        ActiveSheet.DateInfo -> {
                            Text(
                                "Daftar catatan menampilkan semua transaksi yang dikelompokkan berdasarkan tanggal.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LagoonColors.Muted
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            LagoonPrimaryButton("Tutup", onClick = ::dismissSheetWithFocusRestore)
                        }

                        is ActiveSheet.AgendaForm -> AgendaFormSheetContent(
                            expectedVersion = liveState?.version ?: 1,
                            defaultKind = currentSheet.existing?.kind ?: "bill",
                            defaultDate = currentSheet.existing?.dueDate
                                ?: selectedCalendarDate?.let(DateFormatter::toApiDate)
                                ?: todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            existing = currentSheet.existing,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.AgendaDetail -> AgendaDetailSheetContent(
                            event = currentSheet.event,
                            occurrenceDate = currentSheet.occurrenceDate,
                            expectedVersion = liveState?.version ?: 1,
                            todayIso = todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onEditClick = {
                                activeSheet = ActiveSheet.AgendaForm(existing = currentSheet.event)
                            },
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

                        is ActiveSheet.GoalForm -> GoalFormSheetContent(
                            expectedVersion = liveState?.version ?: 1,
                            defaultDate = currentSheet.existing?.dueDate ?: DateFormatter.toApiDate(today.plusDays(30)),
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            existing = currentSheet.existing,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.GoalContribute -> GoalContributeSheetContent(
                            item = currentSheet.item,
                            expectedVersion = liveState?.version ?: 1,
                            todayIso = todayIso,
                            isMutating = sessionState.isMutating,
                            isOffline = sessionState.isOffline,
                            onSubmit = { req, msg ->
                                sessionViewModel.executeMutation(req, msg) { res ->
                                    if (res.isSuccess) dismissSheetWithFocusRestore()
                                }
                            }
                        )

                        is ActiveSheet.GoalDetail -> {
                            val item = currentSheet.item
                            val goalDto = goalDtosById[item.backendId]
                            GoalDetailSheetContent(
                                item = item,
                                todayIso = todayIso,
                                expectedVersion = liveState?.version ?: 1,
                                isMutating = sessionState.isMutating,
                                isOffline = sessionState.isOffline,
                                onCheckRealismClick = {
                                    activeSheet = null
                                    val ctx = UiContextDto(
                                        activeTab = "goals",
                                        selectedDate = todayIso,
                                        focusedEntityType = "goal",
                                        focusedEntityId = item.backendId
                                    )
                                    openAgentThreadScreen(selectedTab)
                                    agentViewModel.openConsentForGoalFeasibility(
                                        goalTitle = item.preview.title,
                                        goalId = item.backendId,
                                        liveState = liveState,
                                        uiContext = ctx
                                    )
                                },
                                onContributeClick = {
                                    activeSheet = ActiveSheet.GoalContribute(item)
                                },
                                onEditClick = {
                                    activeSheet = ActiveSheet.GoalForm(existing = goalDto)
                                },
                                onDelete = { req, msg ->
                                    sessionViewModel.executeMutation(req, msg) { res ->
                                        if (res.isSuccess) dismissSheetWithFocusRestore()
                                    }
                                }
                            )
                        }

                        is ActiveSheet.RunHistoryDetail -> RunHistoryDetailSheetContent(
                            isLoading = runDetailLoading,
                            detail = runDetail,
                            errorMessage = runDetailError,
                            onDismiss = ::dismissSheetWithFocusRestore
                        )

                        ActiveSheet.ProfileEdit -> {
                            var nameInput by remember(displayName) { mutableStateOf(displayName) }
                            var err by remember { mutableStateOf<String?>(null) }
                            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                ProfileAvatar(size = 80.dp)
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedTextField(
                                value = nameInput,
                                onValueChange = { nameInput = it; err = null },
                                label = { Text(stringResource(R.string.profile_display_name_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            err?.let {
                                Spacer(modifier = Modifier.height(8.dp))
                                LagoonNoticeBanner(it, isDanger = true)
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            LagoonPrimaryButton(
                                text = if (sessionState.isMutating) stringResource(R.string.state_loading) else "Simpan perubahan",
                                enabled = !sessionState.isMutating && !sessionState.isOffline && liveState != null,
                                onClick = {
                                    val trimmed = nameInput.trim()
                                    if (trimmed.isEmpty()) {
                                        err = "Nama tampilan tidak boleh kosong."
                                        return@LagoonPrimaryButton
                                    }
                                    val st = liveState ?: return@LagoonPrimaryButton
                                    sessionViewModel.executeMutation(
                                        MutateRequestDto(
                                            operation = "update_profile",
                                            expectedVersion = st.version,
                                            displayName = trimmed
                                        ),
                                        "Nama tampilan diperbarui."
                                    ) { res ->
                                        if (res.isSuccess) {
                                            sessionViewModel.updateDisplayName(trimmed)
                                            dismissSheetWithFocusRestore()
                                        }
                                    }
                                }
                            )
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
                                            showProfileScreen = false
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
                                showProfileScreen = false
                                openAgentThreadScreen(selectedTab)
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
                                            val st = liveState ?: return@clickable
                                            sessionViewModel.executeMutation(
                                                MutateRequestDto(
                                                    operation = "update_profile",
                                                    expectedVersion = st.version,
                                                    behaviorPeriodDays = days
                                                ),
                                                "Periode acuan diubah ke $days hari."
                                            ) { res ->
                                                if (res.isSuccess) dismissSheetWithFocusRestore()
                                            }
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
                                LagoonNoticeBanner(stringResource(R.string.consent_shared_body))
                                LagoonNoticeBanner(stringResource(R.string.consent_excluded_body))
                                Text(
                                    stringResource(R.string.consent_session_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LagoonColors.Muted
                                )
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
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(LagoonColors.Primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Add, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

private fun activeSheetTitle(sheet: ActiveSheet): String = when (sheet) {
    is ActiveSheet.TransactionForm -> if (sheet.existing == null) "Catat transaksi" else "Edit transaksi"
    is ActiveSheet.TransactionDetail -> "Detail transaksi"
    ActiveSheet.FilterSheet -> "Filter transaksi"
    ActiveSheet.DateInfo -> "Pilih tanggal"
    is ActiveSheet.AgendaForm -> if (sheet.existing == null) "Tambah agenda" else "Edit agenda"
    is ActiveSheet.AgendaDetail -> "Detail agenda"
    is ActiveSheet.GoalDetail -> "Detail target"
    is ActiveSheet.GoalForm -> if (sheet.existing == null) "Target baru" else "Edit target"
    is ActiveSheet.GoalContribute -> "Tambah tabungan"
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
