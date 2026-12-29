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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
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

private const val PREVIEW_NOTICE_TEXT = "Mode pratinjau UI · belum terhubung ke backend"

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
fun LagoonAppShell() {
    var selectedTab by remember { mutableStateOf(LagoonTab.AGENT) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var selectedCategoryFilter by remember { mutableStateOf<PreviewCategory?>(null) }
    var composerText by remember { mutableStateOf("") }
    var currentQuestion by remember { mutableStateOf(LagoonSampleData.SAMPLE_USER_QUESTION) }
    var historyEnabled by remember { mutableStateOf(true) }
    var periodDays by remember { mutableIntStateOf(LagoonSampleData.DEFAULT_PERIOD_DAYS) }
    var reminderTime by remember { mutableStateOf(LagoonSampleData.DEFAULT_REMINDER_TIME) }
    var profileName by remember { mutableStateOf(LagoonSampleData.PROFILE_NAME) }
    var bookmarked by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<PreviewSheet?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    val today = remember { DateFormatter.todayJakarta() }
    val selectedDate = today.plusDays(dayOffset.toLong())
    val todayTransactions = remember { LagoonSampleData.todayTransactions() }
    val visibleTransactions = if (dayOffset == 0) todayTransactions else emptyList()
    val todayTotalRp = remember(todayTransactions) { todayTransactions.sumOf { it.amountRp } }
    val goals = remember { LagoonSampleData.goals() }
    val lessons = remember { LagoonSampleData.lessons() }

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
                    firstName = profileName.substringBefore(' '),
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
                        headlineAmountRp = todayTotalRp,
                        summaryText = "Makan dan minum Rp60.000. Naik Rp15.000 dari rata-rata harianmu.",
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
                        onOpenTransactionForm = { activeSheet = PreviewSheet.TransactionForm }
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
                        goals = goals,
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
                        onOpenResetDemo = { activeSheet = PreviewSheet.ResetDemo }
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
                    periodDays = periodDays,
                    reminderTime = reminderTime,
                    selectedCategoryFilter = selectedCategoryFilter,
                    onDismiss = { activeSheet = null },
                    onToast = ::showToast,
                    onUpdateProfileName = { profileName = it },
                    onSelectPeriod = {
                        periodDays = it
                        activeSheet = null
                        showToast("Periode acuan diubah ke $it hari (pratinjau).")
                    },
                    onSelectReminder = {
                        reminderTime = it
                        activeSheet = null
                        showToast("Pengingat disimpan (pratinjau).")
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
                        selectedTab = LagoonTab.AGENT
                        dayOffset = 0
                        selectedCategoryFilter = null
                        composerText = ""
                        currentQuestion = LagoonSampleData.SAMPLE_USER_QUESTION
                        historyEnabled = true
                        periodDays = LagoonSampleData.DEFAULT_PERIOD_DAYS
                        reminderTime = LagoonSampleData.DEFAULT_REMINDER_TIME
                        profileName = LagoonSampleData.PROFILE_NAME
                        bookmarked = false
                        activeSheet = null
                        showToast("Tampilan pratinjau direset.")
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewSheetBody(
    sheet: PreviewSheet,
    profileName: String,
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
                LagoonDetailRow("Saldo aktual", RupiahFormatter.format(LagoonSampleData.DEFAULT_BALANCE_RP))
                LagoonDetailRow("Sewa besok", RupiahFormatter.format(LagoonSampleData.DEFAULT_RENT_RP))
                LagoonDetailRow("Cadangan minimum", RupiahFormatter.format(LagoonSampleData.DEFAULT_RESERVE_RP))
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner("Nilai di atas adalah contoh F01 untuk pratinjau antarmuka.")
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
                    text = "Kembalikan seluruh filter, nama profil, dan tab pratinjau ke kondisi awal?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(16.dp))
                LagoonSecondaryButton(
                    text = "Reset sekarang",
                    isDanger = true,
                    onClick = onResetPreview
                )
                Spacer(modifier = Modifier.height(10.dp))
                LagoonSecondaryButton(
                    text = "Batal",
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
