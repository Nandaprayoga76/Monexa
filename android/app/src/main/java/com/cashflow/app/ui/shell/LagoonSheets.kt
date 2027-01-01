/**
 * Kumpulan bottom sheet v2.0 untuk CRUD penuh transaksi, agenda berulang, target tabungan,
 * setoran target, saldo/cadangan, pengingat, notifikasi, dan riwayat analisis agen.
 */
package com.cashflow.app.ui.shell

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import com.cashflow.app.core.model.RepeatRuleExpander
import com.cashflow.app.core.notifications.ReminderManager
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.MutateRequestDto
import com.cashflow.app.data.remote.dto.SavingsGoalDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.TransactionDto
import com.cashflow.app.data.remote.dto.toDto
import com.cashflow.app.ui.components.LagoonDetailRow
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.screens.agent.traceStepLabel
import com.cashflow.app.ui.screens.calendar.AgendaRecurrenceEditor
import com.cashflow.app.ui.screens.goals.LiveGoalItem
import com.cashflow.app.ui.screens.goals.goalIconByKey
import com.cashflow.app.ui.screens.notes.LiveTransactionRow
import com.cashflow.app.ui.screens.notes.transactionIcon
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private val EXPENSE_CATEGORIES = listOf(
    "makan", "transport", "belanja", "tagihan",
    "hiburan", "pendidikan", "kesehatan", "tabungan", "lainnya"
)
private val GOAL_ICON_OPTIONS = listOf(
    "target" to "Target",
    "plane" to "Liburan",
    "laptop" to "Laptop",
    "shield" to "Darurat",
    "camera" to "Kamera",
    "bag" to "Belanja"
)
private val REMINDER_HOUR_CHOICES = listOf(8, 12, 18, 20, 21)
private val TX_TIME_RE = Regex("""^([01]\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?$""")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionFormSheetContent(
    expectedVersion: Int,
    todayIso: String,
    defaultDate: String,
    isMutating: Boolean,
    isOffline: Boolean,
    existing: TransactionDto? = null,
    onSubmit: (MutateRequestDto, String) -> Unit
) {
    val today = remember(todayIso) {
        runCatching { LocalDate.parse(todayIso) }.getOrElse { DateFormatter.todayJakarta() }
    }
    var txType by remember(existing?.id) { mutableStateOf(existing?.txType ?: "expense") }
    var titleInput by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var amountInput by remember(existing?.id) { mutableStateOf(existing?.amountRp?.toString().orEmpty()) }
    var category by remember(existing?.id) { mutableStateOf(existing?.category ?: "makan") }
    var txDateInput by remember(existing?.id, defaultDate) {
        mutableStateOf(existing?.txDate ?: defaultDate)
    }
    var txTimeInput by remember(existing?.id) {
        mutableStateOf(
            existing?.txTime?.take(5)?.takeIf { TX_TIME_RE.matches(it) }
                ?: DateFormatter.formatNowWibTime().replace('.', ':')
        )
    }
    var noteInput by remember(existing?.id) { mutableStateOf(existing?.note.orEmpty()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val isEdit = existing != null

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
            value = titleInput,
            onValueChange = { titleInput = it; errorText = null },
            label = { Text("Nama transaksi") },
            placeholder = { Text("Contoh: Makan siang warteg") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = txDateInput,
                onValueChange = { txDateInput = it.trim(); errorText = null },
                label = { Text("Tanggal (YYYY-MM-DD)") },
                singleLine = true,
                modifier = Modifier.weight(1.4f)
            )
            OutlinedTextField(
                value = txTimeInput,
                onValueChange = { txTimeInput = it.trim(); errorText = null },
                label = { Text("Jam (HH:MM)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedTextField(
            value = noteInput,
            onValueChange = { noteInput = it },
            label = { Text("Catatan pribadi (tidak dikirim ke AI)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) {
                stringResource(R.string.state_loading)
            } else if (isEdit) {
                "Simpan perubahan"
            } else {
                "Simpan transaksi"
            },
            enabled = !isMutating && !isOffline,
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val amt = amountInput.toLongOrNull()
                val parsedDate = runCatching { LocalDate.parse(txDateInput) }.getOrNull()
                val cleanTime = txTimeInput.replace('.', ':')
                when {
                    amt == null || amt <= 0L -> errorText = "Masukkan nominal lebih dari Rp0."
                    parsedDate == null -> errorText = "Gunakan format tanggal YYYY-MM-DD."
                    parsedDate.isAfter(today) -> errorText =
                        "Tanggal transaksi maksimal hari ini ($todayIso). Gunakan Kalender untuk jadwal masa depan."
                    !TX_TIME_RE.matches(cleanTime) -> errorText = "Gunakan format jam WIB HH:MM (mis. 12:30)."
                    else -> {
                        val cleanedTitle = titleInput.trim()
                            .ifBlank { category.replaceFirstChar { it.uppercase() } }
                        val req = if (isEdit) {
                            MutateRequestDto(
                                operation = "update_transaction",
                                expectedVersion = expectedVersion,
                                transactionId = existing!!.id,
                                txType = txType,
                                title = cleanedTitle,
                                amountRp = amt,
                                category = category,
                                txDate = txDateInput,
                                txTime = cleanTime.take(5),
                                note = noteInput.trim()
                            )
                        } else {
                            MutateRequestDto(
                                operation = "add_transaction",
                                expectedVersion = expectedVersion,
                                txType = txType,
                                title = cleanedTitle,
                                amountRp = amt,
                                category = category,
                                txDate = txDateInput,
                                txTime = cleanTime.take(5),
                                note = noteInput.trim()
                            )
                        }
                        onSubmit(req, if (isEdit) "Transaksi diperbarui." else "Transaksi tercatat.")
                    }
                }
            }
        )
    }
}

@Composable
fun TransactionDetailSheetContent(
    row: LiveTransactionRow,
    dto: TransactionDto?,
    expectedVersion: Int,
    isMutating: Boolean,
    isOffline: Boolean,
    onEditClick: () -> Unit,
    onDelete: (MutateRequestDto, String) -> Unit
) {
    val tx = row.preview
    var confirmDelete by remember { mutableStateOf(false) }
    val isGoalContribution = dto?.goalId != null
    val timeLabel = dto?.txTime?.take(5)?.replace(':', '.') ?: tx.timeWib

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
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
            Text(
                dto?.title?.ifBlank { tx.title } ?: tx.title,
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )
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
        LagoonDetailRow("Jam transaksi", "$timeLabel WIB")
        LagoonDetailRow("Kategori", dto?.category?.replaceFirstChar { it.uppercase() } ?: tx.category.label)
        LagoonDetailRow("Catatan pribadi", tx.note.ifBlank { "Tidak ada catatan" })
        Spacer(modifier = Modifier.height(16.dp))
        LagoonPrimaryButton(
            text = "Edit transaksi",
            enabled = !isMutating && !isOffline && dto != null,
            onClick = onEditClick
        )
        Spacer(modifier = Modifier.height(10.dp))
        LagoonSecondaryButton(
            text = "Hapus transaksi",
            isDanger = true,
            enabled = !isMutating && !isOffline,
            onClick = { if (!isMutating && !isOffline) confirmDelete = true }
        )
    }

    if (confirmDelete) {
        val deleteBody = if (isGoalContribution) {
            "Transaksi setoran \"${tx.title}\" (${RupiahFormatter.format(tx.amountRp)}) akan dihapus " +
                "dan saldo terkumpul (saved_rp) pada target terkait akan ikut dikurangi otomatis."
        } else {
            "Transaksi \"${tx.title}\" (${RupiahFormatter.format(tx.amountRp)}) akan dihapus dari catatan."
        }
        ConfirmDialog(
            title = "Hapus transaksi?",
            body = deleteBody,
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                onDelete(
                    MutateRequestDto(
                        operation = "delete_transaction",
                        expectedVersion = expectedVersion,
                        transactionId = row.backendId
                    ),
                    if (isGoalContribution) {
                        "Transaksi dihapus dan progres target disesuaikan."
                    } else {
                        "Transaksi dihapus."
                    }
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
    existing: AgendaEventDto? = null,
    onSubmit: (MutateRequestDto, String) -> Unit
) {
    var kind by remember(existing?.id) { mutableStateOf(existing?.kind ?: defaultKind) }
    var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var amountInput by remember(existing?.id) { mutableStateOf(existing?.amountRp?.toString().orEmpty()) }
    var dueDateInput by remember(existing?.id, defaultDate) { mutableStateOf(existing?.dueDate ?: defaultDate) }
    var priority by remember(existing?.id) { mutableIntStateOf(existing?.priority ?: 3) }
    var repeatRule by remember(existing?.id) {
        mutableStateOf(existing?.repeatRule?.toModel() ?: com.cashflow.app.core.model.RepeatRuleModel())
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    val isEdit = existing != null
    val parsedStartDate = runCatching { LocalDate.parse(dueDateInput) }.getOrElse { DateFormatter.todayJakarta() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        OutlinedTextField(
            value = title,
            onValueChange = { title = it; errorText = null },
            label = { Text("Judul agenda") },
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
            label = { Text("Tanggal mulai / jatuh tempo (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "Prioritas (1 terendah – 5 tertinggi)",
            style = MaterialTheme.typography.labelMedium,
            color = LagoonColors.Muted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { p ->
                ChoiceChip(p.toString(), priority == p) { priority = p }
            }
        }

        AgendaRecurrenceEditor(
            startDate = parsedStartDate,
            value = repeatRule,
            onValueChange = { repeatRule = it }
        )

        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) {
                stringResource(R.string.state_loading)
            } else if (isEdit) {
                "Simpan perubahan"
            } else {
                "Simpan agenda"
            },
            enabled = !isMutating && !isOffline,
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val amt = amountInput.toLongOrNull()
                val validDate = runCatching { LocalDate.parse(dueDateInput) }.getOrNull()
                val normalizedRule = RepeatRuleExpander.normalize(validDate ?: parsedStartDate, repeatRule)
                val parsedUntil = normalizedRule.until?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                when {
                    title.isBlank() -> errorText = "Judul wajib diisi."
                    amt == null || amt <= 0L -> errorText = "Masukkan nominal lebih dari Rp0."
                    validDate == null -> errorText = "Gunakan format tanggal YYYY-MM-DD."
                    normalizedRule.endType == "until" && (parsedUntil == null || parsedUntil.isBefore(validDate)) ->
                        errorText = "Tanggal berakhir pengulangan harus sama atau setelah tanggal mulai."
                    else -> {
                        val req = if (isEdit) {
                            MutateRequestDto(
                                operation = "update_agenda_event",
                                expectedVersion = expectedVersion,
                                agendaEventId = existing!!.id,
                                kind = kind,
                                title = title.trim(),
                                amountRp = amt,
                                dueDate = dueDateInput,
                                priority = priority,
                                repeatRule = normalizedRule.toDto()
                            )
                        } else {
                            MutateRequestDto(
                                operation = "add_agenda_event",
                                expectedVersion = expectedVersion,
                                kind = kind,
                                title = title.trim(),
                                amountRp = amt,
                                dueDate = dueDateInput,
                                priority = priority,
                                repeatRule = normalizedRule.toDto()
                            )
                        }
                        onSubmit(req, if (isEdit) "Agenda diperbarui." else "Agenda baru ditambahkan.")
                    }
                }
            }
        )
    }
}

@Composable
fun AgendaDetailSheetContent(
    event: AgendaEventDto,
    occurrenceDate: String,
    expectedVersion: Int,
    todayIso: String,
    isMutating: Boolean,
    isOffline: Boolean,
    onEditClick: () -> Unit,
    onRealize: (MutateRequestDto, String) -> Unit,
    onDelete: (MutateRequestDto, String) -> Unit
) {
    var confirmRealize by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isRealized = event.realizedDates.contains(occurrenceDate)
    val isIncome = event.kind == "income_fixed" || event.kind == "income_uncertain"
    val startDate = runCatching { LocalDate.parse(event.dueDate) }.getOrElse { DateFormatter.todayJakarta() }
    val repeatLabel = RepeatRuleExpander.formatRepeatLabel(startDate, event.repeatRule.toModel())
    val realizeButtonLabel = if (isIncome) "Terima & Catat" else "Tandai Lunas & Catat"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LagoonDetailRow("Judul", event.title)
        LagoonDetailRow("Nominal", RupiahFormatter.format(event.amountRp))
        LagoonDetailRow("Tanggal siklus", DateFormatter.formatDisplay(occurrenceDate))
        LagoonDetailRow("Pengulangan", repeatLabel)
        LagoonDetailRow("Prioritas", "${event.priority} / 5")
        LagoonDetailRow("Status", if (isRealized) "Sudah direalisasikan" else "Menunggu")
        Spacer(modifier = Modifier.height(8.dp))
        if (!isRealized) {
            LagoonPrimaryButton(
                text = realizeButtonLabel,
                enabled = !isMutating && !isOffline,
                onClick = { if (!isMutating && !isOffline) confirmRealize = true }
            )
        }
        LagoonSecondaryButton(
            text = "Edit agenda",
            enabled = !isMutating && !isOffline,
            onClick = onEditClick
        )
        LagoonSecondaryButton(
            text = stringResource(R.string.action_delete),
            isDanger = true,
            enabled = !isMutating && !isOffline,
            onClick = { if (!isMutating && !isOffline) confirmDelete = true }
        )
    }

    if (confirmRealize) {
        ConfirmDialog(
            title = "Realisasikan siklus agenda?",
            body = "\"${event.title}\" siklus ${DateFormatter.formatDisplay(occurrenceDate)} " +
                "(${RupiahFormatter.format(event.amountRp)}) akan dicatat sebagai transaksi nyata hari ini.",
            confirmLabel = realizeButtonLabel,
            onConfirm = {
                confirmRealize = false
                onRealize(
                    MutateRequestDto(
                        operation = "realize_agenda_event",
                        expectedVersion = expectedVersion,
                        agendaEventId = event.id,
                        occurrenceDate = occurrenceDate,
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
            body = "Agenda \"${event.title}\" beserta seluruh jadwal berulangnya akan dihapus.",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalFormSheetContent(
    expectedVersion: Int,
    defaultDate: String,
    isMutating: Boolean,
    isOffline: Boolean,
    existing: SavingsGoalDto? = null,
    onSubmit: (MutateRequestDto, String) -> Unit
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var iconKey by remember(existing?.id) { mutableStateOf(existing?.icon ?: "target") }
    var targetInput by remember(existing?.id) { mutableStateOf(existing?.targetRp?.toString().orEmpty()) }
    var savedInput by remember(existing?.id) { mutableStateOf((existing?.savedRp ?: 0L).toString()) }
    var dueDateInput by remember(existing?.id, defaultDate) { mutableStateOf(existing?.dueDate ?: defaultDate) }
    var priority by remember(existing?.id) { mutableIntStateOf(existing?.priority ?: 3) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val isEdit = existing != null

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it; errorText = null },
            label = { Text("Nama target") },
            placeholder = { Text("Contoh: Dana darurat") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Ikon target", style = MaterialTheme.typography.labelMedium, color = LagoonColors.Muted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GOAL_ICON_OPTIONS.forEach { (key, label) ->
                val selected = iconKey == key
                FilterChip(
                    selected = selected,
                    onClick = { iconKey = key },
                    leadingIcon = {
                        Icon(
                            imageVector = goalIconByKey(key),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LagoonColors.Primary,
                        selectedLabelColor = Color.White,
                        selectedLeadingIconColor = Color.White,
                        containerColor = LagoonColors.ChipSurface,
                        labelColor = LagoonColors.Ink,
                        iconColor = LagoonColors.Ink
                    )
                )
            }
        }
        OutlinedTextField(
            value = targetInput,
            onValueChange = { targetInput = it.filter(Char::isDigit); errorText = null },
            label = { Text("Target tabungan (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = savedInput,
            onValueChange = { savedInput = it.filter(Char::isDigit); errorText = null },
            label = { Text("Sudah terkumpul (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = dueDateInput,
            onValueChange = { dueDateInput = it.trim(); errorText = null },
            label = { Text("Tenggat (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "Prioritas (1 terendah – 5 tertinggi)",
            style = MaterialTheme.typography.labelMedium,
            color = LagoonColors.Muted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { p ->
                ChoiceChip(p.toString(), priority == p) { priority = p }
            }
        }
        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) {
                stringResource(R.string.state_loading)
            } else if (isEdit) {
                "Simpan perubahan"
            } else {
                "Simpan target"
            },
            enabled = !isMutating && !isOffline,
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val targetRp = targetInput.toLongOrNull()
                val savedRp = savedInput.toLongOrNull() ?: 0L
                val validDate = runCatching { LocalDate.parse(dueDateInput) }.isSuccess
                when {
                    title.isBlank() -> errorText = "Nama target wajib diisi."
                    targetRp == null || targetRp <= 0L -> errorText = "Masukkan target lebih dari Rp0."
                    savedRp < 0L || savedRp > targetRp -> errorText = "Nominal terkumpul tidak boleh melebihi target."
                    !validDate -> errorText = "Gunakan format tanggal YYYY-MM-DD."
                    else -> {
                        val req = if (isEdit) {
                            MutateRequestDto(
                                operation = "update_goal",
                                expectedVersion = expectedVersion,
                                goalId = existing!!.id,
                                title = title.trim(),
                                icon = iconKey,
                                targetRp = targetRp,
                                savedRp = savedRp,
                                dueDate = dueDateInput,
                                priority = priority
                            )
                        } else {
                            MutateRequestDto(
                                operation = "add_goal",
                                expectedVersion = expectedVersion,
                                title = title.trim(),
                                icon = iconKey,
                                targetRp = targetRp,
                                savedRp = savedRp,
                                dueDate = dueDateInput,
                                priority = priority
                            )
                        }
                        onSubmit(req, if (isEdit) "Target diperbarui." else "Target baru ditambahkan.")
                    }
                }
            }
        )
    }
}

@Composable
fun GoalContributeSheetContent(
    item: LiveGoalItem,
    expectedVersion: Int,
    todayIso: String,
    isMutating: Boolean,
    isOffline: Boolean,
    onSubmit: (MutateRequestDto, String) -> Unit
) {
    val goal = item.preview
    val remainingRp = (goal.targetRp - goal.savedRp).coerceAtLeast(0L)
    var amountInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LagoonDetailRow("Target", goal.title)
        LagoonDetailRow("Masih kurang", RupiahFormatter.format(remainingRp))
        LagoonNoticeBanner(stringResource(R.string.goals_contribute_notice))
        OutlinedTextField(
            value = amountInput,
            onValueChange = { amountInput = it.filter(Char::isDigit); errorText = null },
            label = { Text("Nominal setoran (Rp)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = noteInput,
            onValueChange = { noteInput = it },
            label = { Text("Catatan (opsional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        errorText?.let { LagoonNoticeBanner(it, isDanger = true) }
        LagoonPrimaryButton(
            text = if (isMutating) stringResource(R.string.state_loading) else "Simpan setoran",
            enabled = !isMutating && !isOffline && remainingRp > 0L,
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val amt = amountInput.toLongOrNull()
                when {
                    amt == null || amt <= 0L -> errorText = "Masukkan nominal lebih dari Rp0."
                    amt > remainingRp -> errorText =
                        "Setoran melebihi sisa target (${RupiahFormatter.format(remainingRp)})."
                    else -> onSubmit(
                        MutateRequestDto(
                            operation = "contribute_goal",
                            expectedVersion = expectedVersion,
                            goalId = item.backendId,
                            amountRp = amt,
                            txDate = todayIso,
                            note = noteInput.trim()
                        ),
                        "Setoran ${RupiahFormatter.format(amt)} dicatat ke ${goal.title}."
                    )
                }
            }
        )
    }
}

@Composable
fun GoalDetailSheetContent(
    item: LiveGoalItem,
    todayIso: String,
    expectedVersion: Int,
    isMutating: Boolean,
    isOffline: Boolean,
    onCheckRealismClick: () -> Unit,
    onContributeClick: () -> Unit,
    onEditClick: () -> Unit,
    onDelete: (MutateRequestDto, String) -> Unit
) {
    val goal = item.preview
    val remainingRp = (goal.targetRp - goal.savedRp).coerceAtLeast(0L)
    val today = remember(todayIso) {
        runCatching { LocalDate.parse(todayIso) }.getOrElse { DateFormatter.todayJakarta() }
    }
    val daysLeft = ChronoUnit.DAYS.between(today, goal.dueDate).coerceAtLeast(0L)
    val dailyEstimateRp = when {
        remainingRp <= 0L -> 0L
        daysLeft > 0L -> (remainingRp + daysLeft - 1L) / daysLeft
        else -> remainingRp
    }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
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
                    imageVector = goalIconByKey(item.iconKey),
                    contentDescription = null,
                    tint = LagoonColors.NavActiveIcon,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(goal.title, style = MaterialTheme.typography.headlineSmall, color = LagoonColors.Ink)
            if (item.isRealized || remainingRp == 0L) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    stringResource(R.string.goals_achieved),
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.Primary
                )
            } else if (item.isDeferred && item.deferredUntil != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Ditunda hingga ${DateFormatter.formatDisplay(item.deferredUntil)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LagoonColors.DangerText
                )
            }
            Text("${goal.progressPercent}%", style = MaterialTheme.typography.displaySmall, color = LagoonColors.Ink)
        }
        LagoonDetailRow("Terkumpul", RupiahFormatter.format(goal.savedRp))
        LagoonDetailRow("Target tabungan", RupiahFormatter.format(goal.targetRp))
        LagoonDetailRow("Masih kurang", RupiahFormatter.format(remainingRp))
        LagoonDetailRow("Tenggat", DateFormatter.formatDisplay(DateFormatter.toApiDate(goal.dueDate)))
        LagoonDetailRow("Prioritas", "${item.priority} / 5")
        if (remainingRp > 0L) {
            LagoonDetailRow(
                "Estimasi nabung/hari",
                "${RupiahFormatter.format(dailyEstimateRp)} ($daysLeft hari tersisa)"
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        LagoonPrimaryButton(
            text = "Cek realisme dengan Agen",
            enabled = !isOffline,
            onClick = onCheckRealismClick
        )
        if (remainingRp > 0L) {
            Spacer(modifier = Modifier.height(10.dp))
            LagoonSecondaryButton(
                text = "Tambah tabungan",
                enabled = !isMutating && !isOffline,
                onClick = onContributeClick
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        LagoonSecondaryButton(
            text = "Edit target",
            enabled = !isMutating && !isOffline,
            onClick = onEditClick
        )
        Spacer(modifier = Modifier.height(10.dp))
        LagoonSecondaryButton(
            text = stringResource(R.string.action_delete),
            isDanger = true,
            enabled = !isMutating && !isOffline,
            onClick = { if (!isMutating && !isOffline) confirmDelete = true }
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Hapus target?",
            body = "Target \"${goal.title}\" akan dihapus dari daftar target tabunganmu.",
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                onDelete(
                    MutateRequestDto(
                        operation = "delete_goal",
                        expectedVersion = expectedVersion,
                        goalId = item.backendId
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
    var actualBalanceInput by remember(liveState.version) {
        mutableStateOf(liveState.actualBalanceRp.toString())
    }
    var reserveInput by remember(liveState.version) {
        mutableStateOf(liveState.reserveRp.toString())
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LagoonDetailRow("Saldo aktual saat ini", RupiahFormatter.format(liveState.actualBalanceRp))
        LagoonDetailRow("Aman dibelanjakan", RupiahFormatter.format(liveState.safeToSpendRp))
        LagoonDetailRow("Versi rencana", "v${liveState.version}")
        OutlinedTextField(
            value = actualBalanceInput,
            onValueChange = { raw ->
                val filtered = raw.filterIndexed { idx, ch -> ch.isDigit() || (idx == 0 && ch == '-') }
                actualBalanceInput = filtered
                errorText = null
            },
            label = { Text("Saldo aktual baru (Rp)") },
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
            enabled = !isMutating && !isOffline,
            onClick = {
                if (isMutating || isOffline) return@LagoonPrimaryButton
                val targetBalance = actualBalanceInput.toLongOrNull()
                val reserve = reserveInput.toLongOrNull()
                if (targetBalance == null || reserve == null || reserve < 0L) {
                    errorText = "Masukkan nilai angka valid (cadangan minimal Rp0)."
                    return@LagoonPrimaryButton
                }
                onSave(
                    MutateRequestDto(
                        operation = "update_profile",
                        expectedVersion = liveState.version,
                        targetActualBalanceRp = targetBalance,
                        reserveRp = reserve
                    ),
                    "Saldo aktual dan cadangan diperbarui."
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
                    CircularProgressIndicator(
                        color = LagoonColors.Primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        stringResource(R.string.state_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LagoonColors.Muted
                    )
                }
            }
            errorMessage != null -> LagoonNoticeBanner(errorMessage, isDanger = true)
            detail != null -> {
                LagoonDetailRow(
                    "Mode",
                    if (detail.mode == "local_fallback") "Simulasi lokal" else AppConfig.CLOUD_AI_LABEL
                )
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
