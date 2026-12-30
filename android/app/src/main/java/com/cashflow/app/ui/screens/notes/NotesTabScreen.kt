/**
 * Tab Catatan live: filter jenis/kategori, privasi TalkBack baris, agenda, saved plans, dan riwayat agen.
 */
package com.cashflow.app.ui.screens.notes

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.SavedPlanDto
import com.cashflow.app.ui.preview.LagoonSampleData
import com.cashflow.app.ui.preview.PreviewCategory
import com.cashflow.app.ui.preview.PreviewTransaction
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import kotlin.math.roundToInt

enum class TxTypeFilter {
    ALL,
    EXPENSE,
    INCOME
}

data class LiveTransactionRow(
    val backendId: String,
    val createdAtIso: String,
    val preview: PreviewTransaction
)

enum class NotesTotalLabelKind {
    FILTERED,
    INCOME,
    EXPENSE
}

data class NotesSummary(
    val filteredList: List<LiveTransactionRow>,
    val summaryList: List<LiveTransactionRow>,
    val totalRp: Long,
    val categoryTotals: List<Map.Entry<PreviewCategory, Long>>,
    val labelKind: NotesTotalLabelKind
)

fun computeNotesSummary(
    allForDate: List<LiveTransactionRow>,
    typeFilter: TxTypeFilter,
    categoryFilter: PreviewCategory?
): NotesSummary {
    val filteredList = allForDate.filter { row ->
        val matchesType = when (typeFilter) {
            TxTypeFilter.ALL -> true
            TxTypeFilter.EXPENSE -> !row.preview.isIncome
            TxTypeFilter.INCOME -> row.preview.isIncome
        }
        val matchesCategory = categoryFilter == null || row.preview.category == categoryFilter
        matchesType && matchesCategory
    }
    val summaryList = if (typeFilter == TxTypeFilter.ALL && categoryFilter == null) {
        filteredList.filter { !it.preview.isIncome }
    } else {
        filteredList
    }
    val totalRp = summaryList.sumOf { it.preview.amountRp }
    val categoryTotals = summaryList
        .groupBy { it.preview.category }
        .mapValues { (_, list) -> list.sumOf { it.preview.amountRp } }
        .entries
        .sortedByDescending { it.value }
    val labelKind = when {
        categoryFilter != null -> NotesTotalLabelKind.FILTERED
        typeFilter == TxTypeFilter.INCOME -> NotesTotalLabelKind.INCOME
        typeFilter == TxTypeFilter.EXPENSE -> NotesTotalLabelKind.FILTERED
        else -> NotesTotalLabelKind.EXPENSE
    }
    return NotesSummary(
        filteredList = filteredList,
        summaryList = summaryList,
        totalRp = totalRp,
        categoryTotals = categoryTotals,
        labelKind = labelKind
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesTabScreen(
    selectedDate: LocalDate,
    allTransactionsForDate: List<LiveTransactionRow>,
    selectedTypeFilter: TxTypeFilter,
    selectedCategoryFilter: PreviewCategory?,
    upcomingAgenda: List<AgendaEventDto>,
    savedPlans: List<SavedPlanDto>,
    recentRunIds: List<String>,
    scrollState: ScrollState = rememberScrollState(),
    rowFocusRequesters: Map<String, FocusRequester> = emptyMap(),
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onSelectTypeFilter: (TxTypeFilter) -> Unit,
    onToggleCategoryFilter: (PreviewCategory) -> Unit,
    onClearFilter: () -> Unit,
    onOpenFilterSheet: () -> Unit,
    onTransactionClick: (LiveTransactionRow) -> Unit,
    onAddTransactionClick: () -> Unit,
    onAddAgendaClick: () -> Unit,
    onAgendaClick: (AgendaEventDto) -> Unit,
    onRunHistoryClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hasActiveFilter = selectedTypeFilter != TxTypeFilter.ALL || selectedCategoryFilter != null
    val summary = computeNotesSummary(
        allForDate = allTransactionsForDate,
        typeFilter = selectedTypeFilter,
        categoryFilter = selectedCategoryFilter
    )
    val filteredList = summary.filteredList
    val totalRp = summary.totalRp
    val categoryTotals = summary.categoryTotals
    val totalLabel = when (summary.labelKind) {
        NotesTotalLabelKind.FILTERED -> stringResource(R.string.notes_filtered_total)
        NotesTotalLabelKind.INCOME -> stringResource(R.string.notes_income_total)
        NotesTotalLabelKind.EXPENSE -> stringResource(R.string.notes_expense_total)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 22.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onOpenDatePicker)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    tint = LagoonColors.Ink,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = LagoonSampleData.formatFullDate(selectedDate),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row {
                IconButton(onClick = onPreviousDay, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = "Hari sebelumnya",
                        tint = LagoonColors.Ink
                    )
                }
                IconButton(onClick = onNextDay, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Hari berikutnya",
                        tint = LagoonColors.Ink
                    )
                }
            }
        }

        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TypeChip(
                label = stringResource(R.string.notes_filter_all),
                selected = selectedTypeFilter == TxTypeFilter.ALL,
                onClick = { onSelectTypeFilter(TxTypeFilter.ALL) }
            )
            TypeChip(
                label = stringResource(R.string.notes_filter_expense),
                selected = selectedTypeFilter == TxTypeFilter.EXPENSE,
                onClick = { onSelectTypeFilter(TxTypeFilter.EXPENSE) }
            )
            TypeChip(
                label = stringResource(R.string.notes_filter_income),
                selected = selectedTypeFilter == TxTypeFilter.INCOME,
                onClick = { onSelectTypeFilter(TxTypeFilter.INCOME) }
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = totalLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = LagoonColors.Muted
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = RupiahFormatter.format(totalRp),
            style = MaterialTheme.typography.displaySmall,
            color = LagoonColors.Ink
        )

        if (totalRp > 0L) {
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(19.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(LagoonColors.RingBackground)
            ) {
                categoryTotals.forEach { (category, amount) ->
                    val weight = (amount.toFloat() / totalRp.toFloat()).coerceAtLeast(0.01f)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .background(category.color)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                categoryTotals.forEach { (category, amount) ->
                    val pct = ((amount.toDouble() / totalRp.toDouble()) * 100.0).roundToInt()
                    val isSelected = selectedCategoryFilter == category
                    Row(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) LagoonColors.NavActivePill else LagoonColors.Background
                            )
                            .clickable(
                                role = Role.Button,
                                onClick = { onToggleCategoryFilter(category) }
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(category.color)
                        )
                        Text(
                            text = "${category.label} $pct%",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (isSelected) LagoonColors.NavActiveIcon else LagoonColors.Ink
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = buildString {
                    append("${filteredList.size} transaksi")
                    if (selectedCategoryFilter != null) append(" · ${selectedCategoryFilter.label}")
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink
            )
            IconButton(onClick = onOpenFilterSheet, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Filter transaksi",
                    tint = LagoonColors.Ink
                )
            }
        }
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

        if (hasActiveFilter) {
            Text(
                text = "Tampilkan semua",
                style = MaterialTheme.typography.labelLarge,
                color = LagoonColors.LinkText,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onClearFilter)
                    .padding(vertical = 12.dp)
            )
        }

        if (filteredList.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp, horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = null,
                    tint = LagoonColors.Muted,
                    modifier = Modifier.size(38.dp)
                )
                Text(
                    text = stringResource(R.string.ledger_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Muted,
                    textAlign = TextAlign.Center
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = onAddTransactionClick)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Tambah transaksi",
                        style = MaterialTheme.typography.labelLarge,
                        color = LagoonColors.LinkText
                    )
                }
            }
        } else {
            filteredList.forEach { row ->
                val tx = row.preview
                val requester = rowFocusRequesters[row.backendId]
                val a11yLabel = context.getString(
                    R.string.a11y_ledger_row,
                    tx.title,
                    RupiahFormatter.formatDigits(tx.amountRp)
                )
                // Baris daftar ketat: hanya ikon, judul, dan nominal; TalkBack tidak membocorkan jam/kategori/catatan.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                        .focusable()
                        .clearAndSetSemantics {
                            contentDescription = a11yLabel
                            role = Role.Button
                        }
                        .clickable(role = Role.Button, onClick = { onTransactionClick(row) })
                        .padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(15.dp)
                ) {
                    Icon(
                        imageVector = transactionIcon(tx),
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(25.dp)
                    )
                    Text(
                        text = tx.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = LagoonColors.Ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = (if (tx.isIncome) "+" else "") + RupiahFormatter.format(tx.amountRp),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (tx.isIncome) LagoonColors.Primary else LagoonColors.Ink
                    )
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        Spacer(modifier = Modifier.height(26.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.notes_section_agenda),
                style = MaterialTheme.typography.titleMedium,
                color = LagoonColors.Ink
            )
            IconButton(onClick = onAddAgendaClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Tambah agenda",
                    tint = LagoonColors.Primary
                )
            }
        }
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
        if (upcomingAgenda.isEmpty()) {
            Text(
                text = "Belum ada agenda mendatang.",
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted,
                modifier = Modifier.padding(vertical = 14.dp)
            )
        } else {
            upcomingAgenda.forEach { ev ->
                val isRealized = ev.realizedTxId != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(role = Role.Button, onClick = { onAgendaClick(ev) })
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ev.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = LagoonColors.Ink
                        )
                        Text(
                            text = "${agendaKindLabel(ev.kind)} · ${DateFormatter.formatDisplay(ev.dueDate)}" +
                                if (isRealized) " · Selesai" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isRealized) LagoonColors.Primary else LagoonColors.Muted
                        )
                    }
                    Text(
                        text = RupiahFormatter.format(ev.amountRp),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink
                    )
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        if (savedPlans.isNotEmpty()) {
            Spacer(modifier = Modifier.height(26.dp))
            Text(
                text = stringResource(R.string.notes_section_saved_plans),
                style = MaterialTheme.typography.titleMedium,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            savedPlans.forEach { plan ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = savedPlanLabel(plan),
                        style = MaterialTheme.typography.titleSmall,
                        color = LagoonColors.Ink
                    )
                    Text(
                        text = "${DateFormatter.formatDisplay(plan.targetDate)} · ${DateFormatter.formatWibDateTime(plan.appliedAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        if (recentRunIds.isNotEmpty()) {
            Spacer(modifier = Modifier.height(26.dp))
            Text(
                text = stringResource(R.string.notes_section_run_history),
                style = MaterialTheme.typography.titleMedium,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            recentRunIds.forEach { runId ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(role = Role.Button, onClick = { onRunHistoryClick(runId) })
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = LagoonColors.NavActiveIcon,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Analisis ${runId.take(8)}…",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Lihat",
                        style = MaterialTheme.typography.labelLarge,
                        color = LagoonColors.LinkText
                    )
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TypeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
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

private fun agendaKindLabel(kind: String): String = when (kind) {
    "bill" -> "Tagihan"
    "essential" -> "Kebutuhan pokok"
    "income_fixed" -> "Pemasukan tetap"
    "income_uncertain" -> "Pemasukan tidak pasti"
    else -> "Target"
}

private fun savedPlanLabel(plan: SavedPlanDto): String = when (plan.actionType) {
    "cap" -> "Batas belanja ${plan.capRp?.let(RupiahFormatter::format) ?: ""}".trim()
    "delay_7" -> "Tunda pembelian +7 hari"
    "delay_14" -> "Tunda pembelian +14 hari"
    else -> "Pertahankan rencana pembelian"
}

fun transactionIcon(tx: PreviewTransaction): ImageVector {
    if (tx.isCoffee) return Icons.Outlined.Coffee
    return when (tx.category) {
        PreviewCategory.MAKAN -> Icons.Outlined.Restaurant
        PreviewCategory.TRANSPORT -> Icons.Outlined.TwoWheeler
        PreviewCategory.BELANJA -> Icons.Outlined.ShoppingBag
        PreviewCategory.TAGIHAN -> Icons.AutoMirrored.Outlined.ReceiptLong
        PreviewCategory.HIBURAN -> Icons.Outlined.PlayCircle
        PreviewCategory.PENDIDIKAN -> Icons.AutoMirrored.Outlined.MenuBook
        PreviewCategory.KESEHATAN -> Icons.Outlined.Shield
        PreviewCategory.LAINNYA, PreviewCategory.PEMASUKAN -> Icons.Outlined.Payments
    }
}
