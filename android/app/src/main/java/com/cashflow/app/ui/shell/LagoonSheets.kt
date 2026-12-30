/**
 * Kumpulan bottom sheet live untuk mutasi transaksi, agenda, target, profil, pengingat, dan notifikasi.
 */
package com.cashflow.app.ui.shell

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.notifications.ReminderManager
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.MutateRequestDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.ui.components.LagoonDetailRow
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.screens.agent.traceStepLabel
import com.cashflow.app.ui.screens.goals.LiveGoalItem
import com.cashflow.app.ui.screens.goals.goalIcon
import com.cashflow.app.ui.screens.notes.LiveTransactionRow
import com.cashflow.app.ui.screens.notes.transactionIcon
import com.cashflow.app.ui.theme.LagoonColors
import androidx.compose.material3.Icon
import java.time.LocalDate

private val EXPENSE_CATEGORIES = listOf("makan", "transport", "belanja", "tagihan", "hiburan", "pendidikan", "kesehatan", "lainnya")
private val REMINDER_HOUR_CHOICES = listOf(8, 12, 18, 20, 21)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionFormSheetContent(
    expectedVersion: Int,
    defaultDate: String,
    isMutating: Boolean,
    isOffline: Boolean,
    onSubmit: (MutateRequestDto, String) -> Unit
) {
    var txType by remember { mutableStateOf("expense") }
    var amountInput by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("makan") }
    var noteInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Pengeluaran", txType == "expense") {
                txType = "expense"
                if (category == "pemasukan") category = "makan"
            }
            ChoiceChip("Pemasukan", txType == "income") {
                txType = "income"
                category = "pemasukan"
            }
        }
        OutlinedTextField(
            value = amountInput,
            onValueChange = {
                amountInput = it.filter(Char::isDigit)
                errorText = null
            },
            label = { Text("Nominal (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (txType == "expense") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EXPENSE_CATEGORIES.forEach { cat ->
                    ChoiceChip(cat.replaceFirstChar { it.uppercase() }, category == cat) {
                        category = cat
                    }
                }
            }
        }
        OutlinedTextField(
            value = noteInput,
            onValueChange = { noteInput = it },
            label = { Text("Catatan (opsional)") },
            placeholder = { Text("Contoh: Makan siang") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) stringResource(R.string.state_loading) else "Simpan transaksi",
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val amt = amountInput.toLongOrNull()
                if (amt == null || amt <= 0L) {
                    errorText = "Masukkan nominal lebih dari Rp0."
                    return@LagoonPrimaryButton
                }
                onSubmit(
                    MutateRequestDto(
                        operation = "add_transaction",
                        expectedVersion = expectedVersion,
                        txType = txType,
                        amountRp = amt,
                        category = category,
                        txDate = defaultDate,
                        note = noteInput.trim()
                    ),
                    "Transaksi tercatat."
                )
            }
        )
    }
}

@Composable
fun TransactionDetailSheetContent(
    row: LiveTransactionRow,
    expectedVersion: Int,
    isMutating: Boolean,
    isOffline: Boolean,
    onDelete: (MutateRequestDto, String) -> Unit
) {
    val tx = row.preview
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(LagoonColors.NoticeSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = transactionIcon(tx),
                    contentDescription = null,
                    tint = LagoonColors.NavActiveIcon,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(tx.title, style = MaterialTheme.typography.headlineSmall, color = LagoonColors.Ink)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                RupiahFormatter.format(tx.amountRp),
                style = MaterialTheme.typography.headlineLarge,
                color = LagoonColors.Ink
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        LagoonDetailRow("Jenis", if (tx.isIncome) "Pemasukan" else "Pengeluaran")
        LagoonDetailRow("Tanggal bisnis", DateFormatter.formatDisplay(DateFormatter.toApiDate(tx.date)))
        LagoonDetailRow("Dicatat (WIB)", DateFormatter.formatWibDateTime(row.createdAtIso))
        LagoonDetailRow("Kategori", tx.category.label)
        LagoonDetailRow("Catatan", tx.note.ifBlank { "Tidak ada catatan" })
        Spacer(modifier = Modifier.height(16.dp))
        // Tidak ada tombol Edit transaksi karena tidak termasuk allowlist MutateOperation (ADR-06).
        LagoonSecondaryButton(
            text = stringResource(R.string.action_delete),
            isDanger = true,
            onClick = { if (!isMutating && !isOffline) confirmDelete = true }
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Hapus transaksi?",
            body = "Transaksi \"${tx.title}\" (${RupiahFormatter.format(tx.amountRp)}) akan dihapus dari catatan.",
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                onDelete(
                    MutateRequestDto(
                        operation = "delete_transaction",
                        expectedVersion = expectedVersion,
                        transactionId = row.backendId
                    ),
                    "Transaksi dihapus."
                )
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgendaFormSheetContent(
    expectedVersion: Int,
    defaultKind: String,
    defaultDate: String,
    isMutating: Boolean,
    isOffline: Boolean,
    onSubmit: (MutateRequestDto, String) -> Unit
) {
    val isGoalOnly = defaultKind == "goal"
    var kind by remember { mutableStateOf(defaultKind) }
    var title by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var dueDateInput by remember { mutableStateOf(defaultDate) }
    var priority by remember { mutableIntStateOf(3) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!isGoalOnly) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "bill" to "Tagihan",
                    "essential" to "Kebutuhan",
                    "income_fixed" to "Pemasukan tetap",
                    "income_uncertain" to "Honor tidak pasti"
                ).forEach { (key, label) ->
                    ChoiceChip(label, kind == key) { kind = key }
                }
            }
        }
        OutlinedTextField(
            value = title,
            onValueChange = { title = it; errorText = null },
            label = { Text(if (isGoalOnly) "Nama target" else "Judul agenda") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = amountInput,
            onValueChange = { amountInput = it.filter(Char::isDigit); errorText = null },
            label = { Text("Nominal (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = dueDateInput,
            onValueChange = { dueDateInput = it.trim(); errorText = null },
            label = { Text("Tanggal jatuh tempo (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Prioritas (1 terendah – 5 tertinggi)", style = MaterialTheme.typography.labelMedium, color = LagoonColors.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { p ->
                ChoiceChip(p.toString(), priority == p) { priority = p }
            }
        }
        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) stringResource(R.string.state_loading) else if (isGoalOnly) "Simpan target" else "Simpan agenda",
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val amt = amountInput.toLongOrNull()
                val validDate = runCatching { LocalDate.parse(dueDateInput) }.isSuccess
                when {
                    title.isBlank() -> errorText = "Judul wajib diisi."
                    amt == null || amt <= 0L -> errorText = "Masukkan nominal lebih dari Rp0."
                    !validDate -> errorText = "Gunakan format tanggal YYYY-MM-DD."
                    else -> onSubmit(
                        MutateRequestDto(
                            operation = "add_agenda_event",
                            expectedVersion = expectedVersion,
                            kind = kind,
                            title = title.trim(),
                            amountRp = amt,
                            dueDate = dueDateInput,
                            priority = priority,
                            recurrence = "none"
                        ),
                        if (isGoalOnly) "Target baru ditambahkan." else "Agenda baru ditambahkan."
                    )
                }
            }
        )
    }
}

@Composable
fun AgendaDetailSheetContent(
    event: AgendaEventDto,
    expectedVersion: Int,
    todayIso: String,
    isMutating: Boolean,
    isOffline: Boolean,
    onRealize: (MutateRequestDto, String) -> Unit,
    onDelete: (MutateRequestDto, String) -> Unit
) {
    var confirmRealize by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isRealized = event.realizedTxId != null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LagoonDetailRow("Judul", event.title)
        LagoonDetailRow("Nominal", RupiahFormatter.format(event.amountRp))
        LagoonDetailRow("Jatuh tempo", DateFormatter.formatDisplay(event.dueDate))
        LagoonDetailRow("Prioritas", "${event.priority} / 5")
        LagoonDetailRow("Status", if (isRealized) "Sudah direalisasikan" else "Menunggu")
        Spacer(modifier = Modifier.height(8.dp))
        if (!isRealized) {
            LagoonPrimaryButton(
                text = stringResource(R.string.action_realize),
                onClick = { if (!isMutating && !isOffline) confirmRealize = true }
            )
        }
        LagoonSecondaryButton(
            text = stringResource(R.string.action_delete),
            isDanger = true,
            onClick = { if (!isMutating && !isOffline) confirmDelete = true }
        )
    }

    if (confirmRealize) {
        ConfirmDialog(
            title = "Realisasikan agenda?",
            body = "\"${event.title}\" (${RupiahFormatter.format(event.amountRp)}) akan dicatat sebagai transaksi nyata hari ini.",
            confirmLabel = stringResource(R.string.action_realize),
            onConfirm = {
                confirmRealize = false
                onRealize(
                    MutateRequestDto(
                        operation = "realize_agenda_event",
                        expectedVersion = expectedVersion,
                        agendaEventId = event.id,
                        txDate = todayIso
                    ),
                    "Agenda direalisasikan ke catatan."
                )
            },
            onDismiss = { confirmRealize = false }
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Hapus agenda?",
            body = "Agenda \"${event.title}\" akan dihapus.",
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                onDelete(
                    MutateRequestDto(
                        operation = "delete_agenda_event",
                        expectedVersion = expectedVersion,
                        agendaEventId = event.id
                    ),
                    "Agenda dihapus."
                )
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
fun GoalDetailSheetContent(
    item: LiveGoalItem,
    expectedVersion: Int,
    todayIso: String,
    isMutating: Boolean,
    isOffline: Boolean,
    onRealize: (MutateRequestDto, String) -> Unit,
    onDelete: (MutateRequestDto, String) -> Unit
) {
    val goal = item.preview
    var confirmRealize by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(LagoonColors.NoticeSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(goalIcon(goal.iconKind), contentDescription = null, tint = LagoonColors.NavActiveIcon, modifier = Modifier.size(32.dp))
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(goal.title, style = MaterialTheme.typography.headlineSmall, color = LagoonColors.Ink)
            if (item.isRealized) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(stringResource(R.string.goals_achieved), style = MaterialTheme.typography.labelLarge, color = LagoonColors.Primary)
            }
            Text("${goal.progressPercent}%", style = MaterialTheme.typography.displaySmall, color = LagoonColors.Ink)
        }
        LagoonDetailRow("Terkumpul", RupiahFormatter.format(goal.savedRp))
        LagoonDetailRow("Target tabungan", RupiahFormatter.format(goal.targetRp))
        LagoonDetailRow("Masih kurang", RupiahFormatter.format((goal.targetRp - goal.savedRp).coerceAtLeast(0L)))
        LagoonDetailRow("Prioritas", "${item.priority} / 5")
        LagoonDetailRow("Tenggat", DateFormatter.formatDisplay(DateFormatter.toApiDate(goal.dueDate)))
        Spacer(modifier = Modifier.height(16.dp))
        if (!item.isRealized) {
            LagoonPrimaryButton(
                text = stringResource(R.string.goals_mark_achieved),
                onClick = { if (!isMutating && !isOffline) confirmRealize = true }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        LagoonSecondaryButton(
            text = stringResource(R.string.action_delete),
            isDanger = true,
            onClick = { if (!isMutating && !isOffline) confirmDelete = true }
        )
    }

    if (confirmRealize) {
        ConfirmDialog(
            title = "Tandai target tercapai?",
            body = "Target \"${goal.title}\" (${RupiahFormatter.format(goal.targetRp)}) akan direalisasikan sebagai transaksi.",
            confirmLabel = stringResource(R.string.goals_mark_achieved),
            onConfirm = {
                confirmRealize = false
                onRealize(
                    MutateRequestDto(
                        operation = "realize_agenda_event",
                        expectedVersion = expectedVersion,
                        agendaEventId = item.backendId,
                        txDate = todayIso
                    ),
                    "Target direalisasikan."
                )
            },
            onDismiss = { confirmRealize = false }
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Hapus target?",
            body = "Target \"${goal.title}\" akan dihapus.",
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                onDelete(
                    MutateRequestDto(
                        operation = "delete_agenda_event",
                        expectedVersion = expectedVersion,
                        agendaEventId = item.backendId
                    ),
                    "Target dihapus."
                )
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
fun CashSettingsSheetContent(
    liveState: StateDto?,
    isMutating: Boolean,
    isOffline: Boolean,
    onSave: (MutateRequestDto, String) -> Unit
) {
    if (liveState == null) {
        LagoonNoticeBanner(stringResource(R.string.state_loading))
        return
    }
    var openingInput by remember(liveState.version) { mutableStateOf(liveState.openingRp.toString()) }
    var reserveInput by remember(liveState.version) { mutableStateOf(liveState.reserveRp.toString()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LagoonDetailRow("Saldo aktual", RupiahFormatter.format(liveState.actualBalanceRp))
        LagoonDetailRow("Versi rencana", "v${liveState.version}")
        OutlinedTextField(
            value = openingInput,
            onValueChange = { openingInput = it.filter(Char::isDigit); errorText = null },
            label = { Text("Saldo awal (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = reserveInput,
            onValueChange = { reserveInput = it.filter(Char::isDigit); errorText = null },
            label = { Text("Cadangan minimum (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) stringResource(R.string.state_loading) else "Simpan perubahan",
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val opening = openingInput.toLongOrNull()
                val reserve = reserveInput.toLongOrNull()
                if (opening == null || reserve == null || reserve < 0L) {
                    errorText = "Masukkan nilai angka valid (cadangan minimal Rp0)."
                    return@LagoonPrimaryButton
                }
                onSave(
                    MutateRequestDto(
                        operation = "update_profile",
                        expectedVersion = liveState.version,
                        openingRp = opening,
                        reserveRp = reserve
                    ),
                    "Profil saldo dan cadangan diperbarui."
                )
            }
        )
    }
}

@Composable
fun ReminderOptInSheetContent(
    reminderManager: ReminderManager,
    onChanged: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var hasPermission by remember { mutableStateOf(reminderManager.hasNotificationPermission()) }
    var deniedOnce by remember { mutableStateOf(false) }
    var optedIn by remember { mutableStateOf(reminderManager.isReminderEnabled() && hasPermission) }
    var selectedHour by remember { mutableIntStateOf(reminderManager.getReminderTime().first) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) {
            optedIn = true
        } else {
            deniedOnce = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.reminder_optin_body, AppConfig.APP_NAME),
            style = MaterialTheme.typography.bodyMedium,
            color = LagoonColors.Ink
        )

        if (deniedOnce && !hasPermission) {
            LagoonNoticeBanner(stringResource(R.string.reminder_disabled_status), isDanger = true)
            LagoonPrimaryButton(
                text = stringResource(R.string.action_open_settings),
                onClick = { reminderManager.openNotificationSettings() }
            )
            LagoonSecondaryButton(
                text = stringResource(R.string.action_later),
                onClick = onDismiss
            )
        } else if (!optedIn) {
            // Izin POST_NOTIFICATIONS diminta HANYA setelah pengguna mengetuk Aktifkan pengingat (N01).
            LagoonPrimaryButton(
                text = stringResource(R.string.action_enable_reminder),
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !reminderManager.hasNotificationPermission()) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        hasPermission = true
                        optedIn = true
                    }
                }
            )
            LagoonSecondaryButton(
                text = stringResource(R.string.action_later),
                onClick = onDismiss
            )
        } else {
            Text("Pilih waktu pengingat (WIB)", style = MaterialTheme.typography.labelLarge, color = LagoonColors.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                REMINDER_HOUR_CHOICES.forEach { h ->
                    ChoiceChip("%02d.00".format(h), selectedHour == h) { selectedHour = h }
                }
            }
            LagoonPrimaryButton(
                text = "Simpan",
                onClick = {
                    reminderManager.saveAndScheduleReminder(selectedHour, 0)
                    onChanged("Pengingat harian aktif pukul %02d.00 WIB.".format(selectedHour))
                }
            )
            if (reminderManager.isReminderEnabled()) {
                LagoonSecondaryButton(
                    text = "Nonaktifkan pengingat",
                    isDanger = true,
                    onClick = {
                        reminderManager.disableReminder()
                        onChanged("Pengingat harian dinonaktifkan.")
                    }
                )
            }
        }
    }
}

@Composable
fun NotificationsSheetContent(
    reminderManager: ReminderManager,
    liveState: StateDto?,
    onOpenAgent: () -> Unit,
    onDismiss: () -> Unit
) {
    val hasReminder = reminderManager.isReminderEnabled()
    val hasRisk = liveState?.watchdogAlert != null

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hasReminder && !hasRisk) {
            Text(
                text = stringResource(R.string.notifications_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.Muted
            )
        } else {
            if (hasRisk) {
                // Teks aman tanpa nominal/nama tempat/detail akun (N02).
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LagoonColors.DangerSurface)
                        .clickable(role = Role.Button, onClick = onOpenAgent)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        stringResource(R.string.notif_risk_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.DangerText
                    )
                    Text(
                        stringResource(R.string.notif_risk_body, AppConfig.APP_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Ink
                    )
                }
            }
            if (hasReminder) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LagoonColors.NoticeSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "${AppConfig.APP_NAME} · ${reminderManager.formatReminderTime()} WIB",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink
                    )
                    Text(
                        stringResource(R.string.notif_daily_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Ink
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        LagoonPrimaryButton(text = stringResource(R.string.action_close), onClick = onDismiss)
    }
}

@Composable
fun RunHistoryDetailSheetContent(
    isLoading: Boolean,
    detail: AgentRunDetailResponseDto?,
    errorMessage: String?,
    onDismiss: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            isLoading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(color = LagoonColors.Primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.state_loading), style = MaterialTheme.typography.bodyMedium, color = LagoonColors.Muted)
                }
            }
            errorMessage != null -> LagoonNoticeBanner(errorMessage, isDanger = true)
            detail != null -> {
                LagoonDetailRow("Mode", if (detail.mode == "local_fallback") "Simulasi lokal" else AppConfig.CLOUD_AI_LABEL)
                LagoonDetailRow("Status", detail.status)
                LagoonDetailRow("Latensi", "${detail.latencyMs} ms")
                LagoonDetailRow("Waktu", DateFormatter.formatWibDateTime(detail.createdAt))
                if (detail.assistantMessage.isNotBlank()) {
                    LagoonNoticeBanner(detail.assistantMessage)
                }
                detail.traceJson.forEach { step ->
                    LagoonDetailRow(traceStepLabel(step.step), step.status)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        LagoonPrimaryButton(text = stringResource(R.string.action_close), onClick = onDismiss)
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = LagoonColors.Primary,
            selectedLabelColor = Color.White,
            containerColor = LagoonColors.ChipSurface,
            labelColor = LagoonColors.Ink
        )
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LagoonColors.ElevatedSurface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, color = LagoonColors.Ink) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = LagoonColors.Ink) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = LagoonColors.DangerText, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = LagoonColors.Muted, style = MaterialTheme.typography.labelLarge)
            }
        }
    )
}
