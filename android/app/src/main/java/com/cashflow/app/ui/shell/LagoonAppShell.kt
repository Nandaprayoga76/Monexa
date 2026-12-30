/**
 * Shell utama 5 tab bergaya Lagoon beserta modal bottom sheet pratinjau lokal.
 */
package com.cashflow.app.ui.shell

import android.app.Activity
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.TransactionDto
import java.time.LocalDate
import com.cashflow.app.ui.components.LagoonBottomBar
import com.cashflow.app.ui.components.LagoonDetailRow
import com.cashflow.app.ui.components.LagoonHomeHeader
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonProgressTrack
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
import com.cashflow.app.ui.screens.academy.AcademyTabScreen
import com.cashflow.app.ui.screens.agent.AgentTabScreen
import com.cashflow.app.ui.screens.goals.GoalsTabScreen
import com.cashflow.app.ui.screens.goals.goalIcon
import com.cashflow.app.ui.screens.notes.NotesTabScreen
import com.cashflow.app.ui.screens.notes.transactionIcon
import com.cashflow.app.ui.screens.profile.ProfileTabScreen
import com.cashflow.app.ui.theme.LagoonColors
import kotlinx.coroutines.launch

private const val PREVIEW_NOTICE_TEXT = "Aksi ini akan dihubungkan pada tahap berikutnya."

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

private fun TransactionDto.toPreviewTransaction(): PreviewTransaction {
    val isIncome = txType.equals("income", ignoreCase = true)
    val parsedDate = runCatching { LocalDate.parse(txDate) }.getOrElse { DateFormatter.todayJakarta() }
    val titleText = note.ifBlank { category.replaceFirstChar { it.uppercase() } }
    return PreviewTransaction(
        id = id.hashCode(),
        title = titleText,
        amountRp = amountRp,
        category = mapBackendCategory(category, isIncome),
        date = parsedDate,
        timeWib = "—",
        note = note,
        isIncome = isIncome
    )
}

private fun AgendaEventDto.toPreviewGoal(): PreviewGoal {
    val parsedDate = runCatching { LocalDate.parse(dueDate) }.getOrElse { DateFormatter.todayJakarta() }
    val savedRp = if (realizedTxId != null) amountRp else 0L
    val kind = when {
        title.contains("darurat", ignoreCase = true) -> GoalIconKind.SHIELD
        title.contains("laptop", ignoreCase = true) -> GoalIconKind.LAPTOP
        else -> GoalIconKind.PLANE
    }
    return PreviewGoal(
        id = id.hashCode(),
        title = title,
        savedRp = savedRp,
        targetRp = amountRp,
        dueDate = parsedDate,
        iconKind = kind
    )
}

private sealed interface PreviewSheet {
    data object Suggestions : PreviewSheet
    data object PurchaseCheck : PreviewSheet
    data object TransactionForm : PreviewSheet
    data class TransactionDetail(val tx: PreviewTransaction) : PreviewSheet
    data object FilterSheet : PreviewSheet
    data object DateInfo : PreviewSheet
    data class GoalDetail(val goal: PreviewGoal) : PreviewSheet
    data object GoalForm : PreviewSheet
    data class LessonPreview(val lesson: PreviewLesson) : PreviewSheet
    data object ProfileEdit : PreviewSheet
    data object CashSettings : PreviewSheet
    data object Categories : PreviewSheet
    data object Reminder : PreviewSheet
    data object Period : PreviewSheet
    data object PrivacyInfo : PreviewSheet
    data object ResetDemo : PreviewSheet
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LagoonAppShell(
    username: String = "",
    isDemo: Boolean = false,
    liveState: StateDto? = null,
    isLoadingState: Boolean = false,
    stateError: String? = null,
    statusBanner: String? = null,
    onConsumeStatusBanner: () -> Unit = {},
    onRefreshState: () -> Unit = {},
    onResetDemoF01: () -> Unit = {},
    onLogout: () -> Unit = {}
) {
    var selectedTab by remember { mutableStateOf(LagoonTab.AGENT) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var selectedCategoryFilter by remember { mutableStateOf<PreviewCategory?>(null) }
    var composerText by remember { mutableStateOf("") }
    var currentQuestion by remember { mutableStateOf("Bisa belanja Rp200.000 hari ini?") }
    var historyEnabled by remember { mutableStateOf(true) }
    var periodDays by remember { mutableIntStateOf(14) }
    var reminderTime by remember { mutableStateOf(LagoonSampleData.DEFAULT_REMINDER_TIME) }
    var profileName by remember(username) {
        mutableStateOf(username.ifBlank { LagoonSampleData.PROFILE_NAME })
    }
    var bookmarked by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<PreviewSheet?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    val today = remember(liveState?.today) {
        liveState?.today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: DateFormatter.todayJakarta()
    }
    val selectedDate = today.plusDays(dayOffset.toLong())
    val mappedTransactions = remember(liveState?.transactions) {
        liveState?.transactions?.map { it.toPreviewTransaction() } ?: emptyList()
    }
    val visibleTransactions = remember(mappedTransactions, selectedDate) {
        mappedTransactions.filter { it.date == selectedDate }
    }
    val mappedGoals = remember(liveState?.agendaEvents) {
        liveState?.agendaEvents
            ?.filter { it.kind == "goal" }
            ?.map { it.toPreviewGoal() }
            ?: emptyList()
    }
    val lessons = remember { LagoonSampleData.lessons() }
    val liveBalanceRp = liveState?.actualBalanceRp ?: 0L
    val liveReserveRp = liveState?.reserveRp ?: 0L
    val liveVersion = liveState?.version ?: 1
    val liveAgendaSummary = remember(liveState?.agendaEvents, liveState?.watchdogAlert) {
        when {
            liveState?.watchdogAlert != null -> liveState.watchdogAlert.message
            liveState != null -> "Cadangan minimum ${RupiahFormatter.format(liveState.reserveRp)} · ${liveState.agendaEvents.size} agenda aktif · v${liveState.version}."
            else -> "Tarik atau tekan muat ulang untuk menyinkronkan status terbaru."
        }
    }

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(statusBanner)
            onConsumeStatusBanner()
        }
    }

    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars =
            selectedTab != LagoonTab.AGENT
    }

    fun showToast(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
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
                        RoundAddButton(
                            contentDescription = "Tambah transaksi",
                            onClick = { activeSheet = PreviewSheet.TransactionForm }
                        )
                    }
                )
                LagoonTab.GOALS -> LagoonTopBar(
                    title = LagoonTab.GOALS.label,
                    trailingAction = {
                        RoundAddButton(
                            contentDescription = "Tambah target",
                            onClick = { activeSheet = PreviewSheet.GoalForm }
                        )
                    }
                )
                LagoonTab.ACADEMY -> LagoonTopBar(
                    title = LagoonTab.ACADEMY.label,
                    trailingAction = {
                        IconButton(
                            onClick = {
                                bookmarked = !bookmarked
                                showToast(
                                    if (bookmarked) "Pelajaran ditandai" else "Penanda dihapus"
                                )
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (bookmarked) LagoonColors.NavActivePill else Color.Transparent
                                )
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
                            onClick = { activeSheet = PreviewSheet.ProfileEdit },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit profil",
                                tint = LagoonColors.Ink
                            )
                        }
                    }
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    LagoonTab.AGENT -> AgentTabScreen(
                        userQuestion = currentQuestion,
                        headlineAmountRp = liveBalanceRp,
                        summaryText = liveAgendaSummary,
                        composerText = composerText,
                        onComposerTextChange = { composerText = it },
                        onSendQuestion = {
                            val trimmed = composerText.trim()
                            if (trimmed.isNotEmpty()) {
                                currentQuestion = trimmed
                                composerText = ""
                                showToast(PREVIEW_NOTICE_TEXT)
                            } else {
                                showToast("Ketik pertanyaan terlebih dahulu.")
                            }
                        },
                        onOpenSuggestions = { activeSheet = PreviewSheet.Suggestions },
                        onOpenPurchaseCheck = { activeSheet = PreviewSheet.PurchaseCheck },
                        onOpenTransactionForm = { activeSheet = PreviewSheet.TransactionForm },
                        topContent = {
                            LiveStateStrip(
                                liveState = liveState,
                                isLoading = isLoadingState,
                                errorMessage = stateError,
                                onRefresh = onRefreshState
                            )
                        }
                    )
                    LagoonTab.NOTES -> NotesTabScreen(
                        selectedDate = selectedDate,
                        allTransactionsForDate = visibleTransactions,
                        selectedFilter = selectedCategoryFilter,
                        onPreviousDay = {
                            dayOffset -= 1
                            selectedCategoryFilter = null
                        },
                        onNextDay = {
                            dayOffset += 1
                            selectedCategoryFilter = null
                        },
                        onOpenDatePicker = { activeSheet = PreviewSheet.DateInfo },
                        onToggleCategoryFilter = { category ->
                            selectedCategoryFilter =
                                if (selectedCategoryFilter == category) null else category
                        },
                        onClearFilter = { selectedCategoryFilter = null },
                        onOpenFilterSheet = { activeSheet = PreviewSheet.FilterSheet },
                        onTransactionClick = { tx ->
                            activeSheet = PreviewSheet.TransactionDetail(tx)
                        },
                        onAddTransactionClick = { activeSheet = PreviewSheet.TransactionForm }
                    )
                    LagoonTab.GOALS -> GoalsTabScreen(
                        goals = mappedGoals,
                        onGoalClick = { goal -> activeSheet = PreviewSheet.GoalDetail(goal) }
                    )
                    LagoonTab.ACADEMY -> AcademyTabScreen(
                        lessons = lessons,
                        onLessonClick = { lesson ->
                            activeSheet = PreviewSheet.LessonPreview(lesson)
                        },
                        onPracticeWithAgent = {
                            composerText = "Bisa belanja Rp200.000 hari ini?"
                            selectedTab = LagoonTab.AGENT
                        }
                    )
                    LagoonTab.PROFILE -> ProfileTabScreen(
                        profileName = profileName,
                        isDemo = isDemo,
                        reminderTime = reminderTime,
                        historyEnabled = historyEnabled,
                        periodDays = periodDays,
                        onOpenCashSettings = { activeSheet = PreviewSheet.CashSettings },
                        onOpenCategories = { activeSheet = PreviewSheet.Categories },
                        onOpenReminder = { activeSheet = PreviewSheet.Reminder },
                        onToggleHistory = {
                            historyEnabled = !historyEnabled
                            showToast(
                                if (historyEnabled) "Personalisasi aktif" else "Personalisasi nonaktif"
                            )
                        },
                        onOpenPeriod = { activeSheet = PreviewSheet.Period },
                        onOpenPrivacy = { activeSheet = PreviewSheet.PrivacyInfo },
                        onOpenResetDemo = { activeSheet = PreviewSheet.ResetDemo },
                        onLogout = onLogout
                    )
                }
            }

            LagoonBottomBar(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 92.dp)
        )

        val currentSheet = activeSheet
        if (currentSheet != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { activeSheet = null },
                sheetState = sheetState,
                containerColor = LagoonColors.ElevatedSurface,
                shape = RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp)
            ) {
                PreviewSheetBody(
                    sheet = currentSheet,
                    profileName = profileName,
                    isDemo = isDemo,
                    liveState = liveState,
                    periodDays = periodDays,
                    reminderTime = reminderTime,
                    selectedCategoryFilter = selectedCategoryFilter,
                    onDismiss = { activeSheet = null },
                    onToast = ::showToast,
                    onUpdateProfileName = { profileName = it },
                    onSelectPeriod = {
                        periodDays = it
                        activeSheet = null
                        showToast("Periode acuan diubah ke $it hari.")
                    },
                    onSelectReminder = {
                        reminderTime = it
                        activeSheet = null
                        showToast("Pengingat disimpan.")
                    },
                    onSelectCategoryFilter = { category ->
                        selectedCategoryFilter = category
                        dayOffset = 0
                        selectedTab = LagoonTab.NOTES
                        activeSheet = null
                    },
                    onResetDateToday = {
                        dayOffset = 0
                        selectedCategoryFilter = null
                        activeSheet = null
                    },
                    onPracticeAgent = {
                        composerText = "Bisa belanja Rp200.000 hari ini?"
                        selectedTab = LagoonTab.AGENT
                        activeSheet = null
                    },
                    onResetPreview = {
                        activeSheet = null
                        if (isDemo) {
                            onResetDemoF01()
                        } else {
                            selectedTab = LagoonTab.AGENT
                            dayOffset = 0
                            selectedCategoryFilter = null
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun RoundAddButton(
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(LagoonColors.Primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun LiveStateStrip(
    liveState: StateDto?,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.CardWhite)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        when {
            errorMessage != null && liveState == null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "! $errorMessage",
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.DangerText,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_retry),
                            tint = LagoonColors.Primary
                        )
                    }
                }
            }
            liveState == null || isLoading -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = LagoonColors.Primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.state_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${stringResource(R.string.strip_actual_balance)} · ${DateFormatter.formatDisplay(liveState.today)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = RupiahFormatter.format(liveState.actualBalanceRp),
                            style = MaterialTheme.typography.titleLarge,
                            color = LagoonColors.Ink
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${stringResource(R.string.strip_reserve)}: ${RupiahFormatter.format(liveState.reserveRp)} · ${stringResource(R.string.state_version_badge, liveState.version)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_retry),
                            tint = LagoonColors.Ink
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewSheetBody(
    sheet: PreviewSheet,
    profileName: String,
    isDemo: Boolean,
    liveState: StateDto?,
    periodDays: Int,
    reminderTime: String,
    selectedCategoryFilter: PreviewCategory?,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
    onUpdateProfileName: (String) -> Unit,
    onSelectPeriod: (Int) -> Unit,
    onSelectReminder: (String) -> Unit,
    onSelectCategoryFilter: (PreviewCategory?) -> Unit,
    onResetDateToday: () -> Unit,
    onPracticeAgent: () -> Unit,
    onResetPreview: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 23.dp, end = 23.dp, bottom = 32.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = sheetTitle(sheet),
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Tutup",
                    tint = LagoonColors.Ink
                )
            }
        }

        when (sheet) {
            PreviewSheet.Suggestions -> {
                LagoonDetailRow("Kategori terbesar hari ini", "Makan (Rp60.000)")
                LagoonDetailRow("Rata-rata 7 hari tercatat", "Rp45.000")
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner("Saran menggunakan data contoh lokal · belum terhubung ke server.")
                Spacer(modifier = Modifier.height(14.dp))
                LagoonDetailRow("1. Tinjau belanja kecil", "Hemat Rp22.000 pada kopi pagi")
                LagoonDetailRow("2. Bandingkan anggaran", "Kurangi Rp15.000 besok")
                LagoonDetailRow("3. Sisihkan ke target", "Rp10.000/hari = Rp70.000/minggu")
                Spacer(modifier = Modifier.height(18.dp))
                LagoonPrimaryButton(
                    text = "Lihat transaksi Makan",
                    onClick = { onSelectCategoryFilter(PreviewCategory.MAKAN) }
                )
            }

            PreviewSheet.PurchaseCheck -> {
                var amountInput by remember { mutableStateOf(LagoonSampleData.DEFAULT_CHECK_AMOUNT_RP.toString()) }
                Text(
                    text = "Masukkan nominal yang ingin kamu cek terhadap sewa besok dan cadangan minimum.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Muted
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it.filter(Char::isDigit) },
                    label = { Text("Nominal (Rp)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                LagoonDetailRow("Saldo aktual", RupiahFormatter.format(LagoonSampleData.DEFAULT_BALANCE_RP))
                LagoonDetailRow("Sewa besok", "−" + RupiahFormatter.format(LagoonSampleData.DEFAULT_RENT_RP))
                LagoonDetailRow("Cadangan minimum", RupiahFormatter.format(LagoonSampleData.DEFAULT_RESERVE_RP))
                LagoonDetailRow("Batas aman hari ini", RupiahFormatter.format(LagoonSampleData.DEFAULT_SAFE_CAP_RP))
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner(
                    text = "Simulasi F01: belanja Rp200.000 memicu defisit −Rp50.000 pada H+1.",
                    isDanger = true
                )
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Kirim ke ${AppConfig.APP_NAME}",
                    onClick = {
                        onDismiss()
                        onToast(PREVIEW_NOTICE_TEXT)
                    }
                )
            }

            PreviewSheet.TransactionForm -> {
                var titleInput by remember { mutableStateOf("") }
                var amountInput by remember { mutableStateOf("") }
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Nama transaksi") },
                    placeholder = { Text("Contoh: Makan siang") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it.filter(Char::isDigit) },
                    label = { Text("Nominal (Rp)") },
                    placeholder = { Text("Contoh: 25000") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner(PREVIEW_NOTICE_TEXT)
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Simpan (Pratinjau)",
                    onClick = {
                        onDismiss()
                        onToast(PREVIEW_NOTICE_TEXT)
                    }
                )
            }

            is PreviewSheet.TransactionDetail -> {
                val tx = sheet.tx
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(LagoonColors.NoticeSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = transactionIcon(tx),
                            contentDescription = null,
                            tint = LagoonColors.NavActiveIcon,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(tx.title, style = MaterialTheme.typography.headlineSmall, color = LagoonColors.Ink)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        RupiahFormatter.format(tx.amountRp),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = MaterialTheme.typography.headlineLarge.fontSize
                        ),
                        color = LagoonColors.Ink
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LagoonDetailRow("Jenis", if (tx.isIncome) "Pemasukan" else "Pengeluaran")
                LagoonDetailRow("Tanggal", LagoonSampleData.formatFullDate(tx.date))
                LagoonDetailRow("Waktu", "${tx.timeWib} WIB")
                LagoonDetailRow("Kategori", tx.category.label)
                LagoonDetailRow("Catatan", tx.note.ifBlank { "Tidak ada catatan" })
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Edit transaksi (Pratinjau)",
                    onClick = {
                        onDismiss()
                        onToast(PREVIEW_NOTICE_TEXT)
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                LagoonSecondaryButton(
                    text = "Hapus transaksi (Pratinjau)",
                    isDanger = true,
                    onClick = {
                        onDismiss()
                        onToast(PREVIEW_NOTICE_TEXT)
                    }
                )
            }

            PreviewSheet.FilterSheet -> {
                Text("Kategori", style = MaterialTheme.typography.titleSmall, color = LagoonColors.Ink)
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options = listOf(null, PreviewCategory.MAKAN, PreviewCategory.TRANSPORT, PreviewCategory.BELANJA)
                    options.forEach { category ->
                        val label = category?.label ?: "Semua"
                        val selected = selectedCategoryFilter == category
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectCategoryFilter(category) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LagoonColors.Primary,
                                selectedLabelColor = Color.White,
                                containerColor = LagoonColors.ChipSurface,
                                labelColor = LagoonColors.Ink
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
                LagoonSecondaryButton(
                    text = "Reset filter",
                    onClick = { onSelectCategoryFilter(null) }
                )
            }

            PreviewSheet.DateInfo -> {
                Text(
                    text = "Gunakan panah kiri/kanan pada header Catatan untuk melihat tanggal lain.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Muted
                )
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Kembali ke hari ini",
                    onClick = onResetDateToday
                )
            }

            is PreviewSheet.GoalDetail -> {
                val goal = sheet.goal
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(LagoonColors.NoticeSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = goalIcon(goal.iconKind),
                            contentDescription = null,
                            tint = LagoonColors.NavActiveIcon,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(goal.title, style = MaterialTheme.typography.headlineSmall, color = LagoonColors.Ink)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("${goal.progressPercent}%", style = MaterialTheme.typography.displaySmall, color = LagoonColors.Ink)
                }
                Spacer(modifier = Modifier.height(12.dp))
                LagoonProgressTrack(
                    progressFraction = goal.progressPercent / 100f,
                    height = 12.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(14.dp))
                LagoonDetailRow("Terkumpul", RupiahFormatter.format(goal.savedRp))
                LagoonDetailRow("Target tabungan", RupiahFormatter.format(goal.targetRp))
                LagoonDetailRow("Masih kurang", RupiahFormatter.format((goal.targetRp - goal.savedRp).coerceAtLeast(0L)))
                LagoonDetailRow("Tenggat", LagoonSampleData.formatFullDate(goal.dueDate))
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Tambah tabungan (Pratinjau)",
                    onClick = {
                        onDismiss()
                        onToast(PREVIEW_NOTICE_TEXT)
                    }
                )
            }

            PreviewSheet.GoalForm -> {
                var goalName by remember { mutableStateOf("") }
                var targetInput by remember { mutableStateOf("") }
                OutlinedTextField(
                    value = goalName,
                    onValueChange = { goalName = it },
                    label = { Text("Nama target") },
                    placeholder = { Text("Contoh: Laptop baru") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it.filter(Char::isDigit) },
                    label = { Text("Target tabungan (Rp)") },
                    placeholder = { Text("Contoh: 2000000") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner(PREVIEW_NOTICE_TEXT)
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Simpan target (Pratinjau)",
                    onClick = {
                        onDismiss()
                        onToast(PREVIEW_NOTICE_TEXT)
                    }
                )
            }

            is PreviewSheet.LessonPreview -> {
                val lesson = sheet.lesson
                Text(
                    text = lesson.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(12.dp))
                lesson.frames.forEachIndexed { index, frame ->
                    LagoonDetailRow("${index + 1}. ${frame.headline}", frame.body)
                }
                Spacer(modifier = Modifier.height(18.dp))
                LagoonPrimaryButton(
                    text = "Praktik dengan Agen",
                    onClick = onPracticeAgent
                )
            }

            PreviewSheet.ProfileEdit -> {
                var nameInput by remember { mutableStateOf(profileName) }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ProfileAvatar(size = 84.dp)
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Nama pengguna") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Simpan perubahan",
                    onClick = {
                        val trimmed = nameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onUpdateProfileName(trimmed)
                            onDismiss()
                            onToast("Nama profil diperbarui (lokal).")
                        }
                    }
                )
            }

            PreviewSheet.CashSettings -> {
                if (liveState != null) {
                    LagoonDetailRow("Saldo awal", RupiahFormatter.format(liveState.openingRp))
                    LagoonDetailRow("Saldo aktual", RupiahFormatter.format(liveState.actualBalanceRp))
                    LagoonDetailRow("Cadangan minimum", RupiahFormatter.format(liveState.reserveRp))
                    LagoonDetailRow("Versi rencana", "v${liveState.version}")
                    LagoonDetailRow("Tanggal bisnis (WIB)", DateFormatter.formatDisplay(liveState.today))
                } else {
                    LagoonNoticeBanner(stringResource(R.string.state_loading))
                }
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(text = "Tutup", onClick = onDismiss)
            }

            PreviewSheet.Categories -> {
                PreviewCategory.entries.forEach { category ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clickable(
                                role = Role.Button,
                                onClick = {
                                    onSelectCategoryFilter(
                                        if (category == PreviewCategory.PEMASUKAN) null else category
                                    )
                                }
                            )
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(category.color)
                        )
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = LagoonColors.Ink,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                }
            }

            PreviewSheet.Reminder -> {
                var timeInput by remember { mutableStateOf(reminderTime) }
                OutlinedTextField(
                    value = timeInput,
                    onValueChange = { timeInput = it },
                    label = { Text("Waktu pengingat WIB") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner("Notifikasi Android belum dihubungkan pada mode pratinjau.")
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(
                    text = "Simpan waktu",
                    onClick = { onSelectReminder(timeInput.ifBlank { LagoonSampleData.DEFAULT_REMINDER_TIME }) }
                )
            }

            PreviewSheet.Period -> {
                listOf(7, 14, 30).forEach { days ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clickable(role = Role.Button, onClick = { onSelectPeriod(days) })
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$days hari",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = LagoonColors.Ink,
                            modifier = Modifier.weight(1f)
                        )
                        if (periodDays == days) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "Dipilih",
                                tint = LagoonColors.Primary
                            )
                        }
                    }
                    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                }
            }

            PreviewSheet.PrivacyInfo -> {
                Text(
                    text = "Pratinjau ini berjalan sepenuhnya dengan data contoh lokal tanpa mengirim data ke layanan eksternal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(12.dp))
                LagoonNoticeBanner("Saat backend aktif, analisis ${AppConfig.CLOUD_AI_LABEL} selalu meminta persetujuan per eksekusi.")
                Spacer(modifier = Modifier.height(16.dp))
                LagoonPrimaryButton(text = "Mengerti", onClick = onDismiss)
            }

            PreviewSheet.ResetDemo -> {
                Text(
                    text = if (isDemo) {
                        stringResource(R.string.dialog_reset_f01_body)
                    } else {
                        "Kembalikan seluruh filter dan tampilan ke kondisi awal?"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(16.dp))
                LagoonSecondaryButton(
                    text = if (isDemo) stringResource(R.string.action_confirm_reset) else "Reset sekarang",
                    isDanger = true,
                    onClick = onResetPreview
                )
                Spacer(modifier = Modifier.height(10.dp))
                LagoonSecondaryButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss
                )
            }
        }
    }
}

private fun sheetTitle(sheet: PreviewSheet): String = when (sheet) {
    PreviewSheet.Suggestions -> "Saran untukmu"
    PreviewSheet.PurchaseCheck -> "Cek rencana belanja"
    PreviewSheet.TransactionForm -> "Catat transaksi"
    is PreviewSheet.TransactionDetail -> "Detail transaksi"
    PreviewSheet.FilterSheet -> "Filter transaksi"
    PreviewSheet.DateInfo -> "Pilih tanggal"
    is PreviewSheet.GoalDetail -> "Detail target"
    PreviewSheet.GoalForm -> "Target baru"
    is PreviewSheet.LessonPreview -> "${AppConfig.APP_NAME} Academy"
    PreviewSheet.ProfileEdit -> "Edit profil"
    PreviewSheet.CashSettings -> "Saldo dan cadangan"
    PreviewSheet.Categories -> "Kategori transaksi"
    PreviewSheet.Reminder -> "Pengingat harian"
    PreviewSheet.Period -> "Periode acuan"
    PreviewSheet.PrivacyInfo -> "Privasi data"
    PreviewSheet.ResetDemo -> "Reset data demo?"
}
