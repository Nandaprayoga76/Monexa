/**
 * Tab Catatan v2.0: ringkasan arus kas, pencarian lokal, filter jenis/kategori,
 * daftar dikelompokkan per tanggal dengan privasi catatan dan TalkBack sesuai AC-03.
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.RepeatRuleExpander
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.SavedPlanDto
import com.cashflow.app.ui.preview.LagoonSampleData
import com.cashflow.app.ui.preview.PreviewCategory
import com.cashflow.app.ui.preview.PreviewTransaction
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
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

data class NotesCashflowSummary(
    val totalIncomeRp: Long,
    val totalExpenseRp: Long,
    val netCashflowRp: Long
)

fun computeNotesCashflowSummary(rows: List<LiveTransactionRow>): NotesCashflowSummary {
    var totalIncome = 0L
    var totalExpense = 0L
    rows.forEach { row ->
        if (row.preview.isIncome) {
            totalIncome += row.preview.amountRp
        } else {
            totalExpense += row.preview.amountRp
        }
    }
    return NotesCashflowSummary(
        totalIncomeRp = totalIncome,
        totalExpenseRp = totalExpense,
        netCashflowRp = totalIncome - totalExpense
    )
}

fun computeNotesSummary(
    allForDate: List<LiveTransactionRow>,
    typeFilter: TxTypeFilter,
    categoryFilter: PreviewCategory?,
    searchQuery: String = ""
): NotesSummary {
    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val filteredList = allForDate.filter { row ->
        val matchesType = when (typeFilter) {
            TxTypeFilter.ALL -> true
            TxTypeFilter.EXPENSE -> !row.preview.isIncome
            TxTypeFilter.INCOME -> row.preview.isIncome
        }
        val matchesCategory = categoryFilter == null || row.preview.category == categoryFilter
        val matchesQuery = normalizedQuery.isEmpty() ||
            row.preview.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            row.preview.category.label.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            row.preview.note.lowercase(Locale.ROOT).contains(normalizedQuery)
        matchesType && matchesCategory && matchesQuery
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
    onAgendaClick: (AgendaEventDto, String) -> Unit,
    onRunHistoryClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    searchQuery: String = "",
    onSearchQueryChange: ((String) -> Unit)? = null,
    groupByDate: Boolean = false,
    todayDate: LocalDate = DateFormatter.todayJakarta()
) {
    val context = LocalContext.current
    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val hasActiveFilter = selectedTypeFilter != TxTypeFilter.ALL ||
        selectedCategoryFilter != null ||
        normalizedQuery.isNotEmpty()

    val summary = computeNotesSummary(
        allForDate = allTransactionsForDate,
        typeFilter = selectedTypeFilter,
        categoryFilter = selectedCategoryFilter,
        searchQuery = searchQuery
    )
    val displayedTransactions = summary.filteredList
    val cashflowSummary = computeNotesCashflowSummary(
        if (hasActiveFilter) displayedTransactions else allTransactionsForDate
    )
    val shouldGroupByDate = groupByDate ||
        onSearchQueryChange != null ||
        displayedTransactions.map { it.preview.date }.distinct().size > 1
    val sortedTransactions = displayedTransactions.sortedWith(
        compareByDescending<LiveTransactionRow> { it.preview.date }
            .thenByDescending { it.preview.timeWib }
            .thenByDescending { it.createdAtIso }
    )
    val totalRp = summary.totalRp
    val categoryTotals = summary.categoryTotals

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (!groupByDate) {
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
            Spacer(modifier = Modifier.height(10.dp))
        }

        // Tumpukan kartu ringkasan sesuai Prototype 2: Pemasukan + Pengeluaran + Arus kas bersih.
        NotesSummaryStack(
            summary = cashflowSummary,
            isFiltered = hasActiveFilter
        )

        if (totalRp > 0L) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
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

            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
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

        Spacer(modifier = Modifier.height(16.dp))
        if (onSearchQueryChange != null) {
            LedgerSearchPill(
                query = searchQuery,
                onQueryChange = onSearchQueryChange
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        CompactTypeSwitcher(
            selectedFilter = selectedTypeFilter,
            onSelectFilter = onSelectTypeFilter
        )

        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = buildString {
                    append("${sortedTransactions.size} transaksi")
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
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) {
                        onClearFilter()
                        if (onSearchQueryChange != null && searchQuery.isNotEmpty()) {
                            onSearchQueryChange("")
                        }
                    }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "Tampilkan semua",
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.LinkText
                )
            }
        }

        if (sortedTransactions.isEmpty()) {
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
                    text = if (normalizedQuery.isNotEmpty()) {
                        "Tidak ada transaksi yang cocok."
                    } else {
                        stringResource(R.string.ledger_empty)
                    },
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
        } else if (shouldGroupByDate) {
            val grouped = sortedTransactions.groupBy { it.preview.date }
            val dates = grouped.keys.sortedDescending()
            dates.forEachIndexed { groupIndex, date ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = LagoonSampleData.formatFullDate(date),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
                    )
                    grouped[date].orEmpty().forEach { row ->
                        LedgerTransactionRow(
                            row = row,
                            requester = rowFocusRequesters[row.backendId],
                            context = context,
                            onClick = { onTransactionClick(row) }
                        )
                    }
                }
                if (groupIndex < dates.lastIndex) {
                    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                }
            }
        } else {
            sortedTransactions.forEachIndexed { index, row ->
                LedgerTransactionRow(
                    row = row,
                    requester = rowFocusRequesters[row.backendId],
                    context = context,
                    onClick = { onTransactionClick(row) }
                )
                if (index < sortedTransactions.lastIndex) {
                    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                }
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
                val parsedStart = runCatching { LocalDate.parse(ev.dueDate) }.getOrNull()
                val nextOcc = parsedStart?.let { start ->
                    RepeatRuleExpander.nextRelevantOccurrence(
                        eventId = ev.id,
                        title = ev.title,
                        kind = ev.kind,
                        amountRp = ev.amountRp,
                        priority = ev.priority,
                        startDate = start,
                        repeatRule = ev.repeatRule.toModel(),
                        realizedDates = ev.realizedDates.toSet(),
                        today = todayDate,
                        lookaheadDays = 60L
                    )
                }
                val resolvedOccDate = nextOcc?.let { DateFormatter.toApiDate(it.occurrenceDate) } ?: ev.dueDate
                val isRealized = nextOcc?.isRealized
                    ?: (ev.realizedTxId != null ||
                        (ev.repeatRule.preset == "none" && ev.realizedDates.contains(ev.dueDate)))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(role = Role.Button, onClick = { onAgendaClick(ev, resolvedOccDate) })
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
                            text = "${agendaKindLabel(ev.kind)} · ${DateFormatter.formatDisplay(resolvedOccDate)}" +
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
private fun NotesSummaryStack(
    summary: NotesCashflowSummary,
    isFiltered: Boolean
) {
    val netText = formatSignedNet(summary.netCashflowRp)
    val netColor = when {
        summary.netCashflowRp > 0L -> LagoonColors.Primary
        summary.netCashflowRp < 0L -> LagoonColors.DangerText
        else -> LagoonColors.Ink
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = LagoonColors.ElevatedSurface,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = "Pemasukan",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Muted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = RupiahFormatter.format(summary.totalIncomeRp),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = LagoonColors.ElevatedSurface,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = "Pengeluaran",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Muted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = RupiahFormatter.format(summary.totalExpenseRp),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.DangerText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = LagoonColors.ElevatedSurface,
            shadowElevation = 1.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isFiltered) {
                        "Arus kas bersih · ${stringResource(R.string.notes_filtered_total)}"
                    } else {
                        "Arus kas bersih"
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Muted,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = netText,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = netColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LedgerSearchPill(
    query: String,
    onQueryChange: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(LagoonColors.Line)
            .padding(start = 16.dp, end = if (query.isNotEmpty()) 4.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = "Cari transaksi…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Placeholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = LagoonColors.Ink),
                cursorBrush = SolidColor(LagoonColors.Primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
                    .semantics { contentDescription = "Cari transaksi" }
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Hapus pencarian",
                    tint = LagoonColors.Muted,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = LagoonColors.Muted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CompactTypeSwitcher(
    selectedFilter: TxTypeFilter,
    onSelectFilter: (TxTypeFilter) -> Unit
) {
    val options = listOf(
        TxTypeFilter.ALL to stringResource(R.string.notes_filter_all),
        TxTypeFilter.INCOME to stringResource(R.string.notes_filter_income),
        TxTypeFilter.EXPENSE to stringResource(R.string.notes_filter_expense)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.Line)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (filter, label) ->
            val isSelected = selectedFilter == filter
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isSelected) LagoonColors.ElevatedSurface else Color.Transparent
                    )
                    .semantics {
                        role = Role.Tab
                        selected = isSelected
                    }
                    .clickable(role = Role.Tab, onClick = { onSelectFilter(filter) })
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) LagoonColors.Ink else LagoonColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LedgerTransactionRow(
    row: LiveTransactionRow,
    requester: FocusRequester?,
    context: android.content.Context,
    onClick: () -> Unit
) {
    val tx = row.preview
    val signedAmount = formatSignedTransactionAmount(amountRp = tx.amountRp, isIncome = tx.isIncome)
    // AC-03: catatan pribadi disembunyikan dari baris daftar dan tidak pernah dibacakan TalkBack.
    val a11yLabel = context.getString(
        R.string.a11y_ledger_row_v2,
        tx.title,
        signedAmount,
        "${tx.category.label} ${tx.timeWib} WIB"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .focusable()
            .clearAndSetSemantics {
                contentDescription = a11yLabel
                role = Role.Button
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tx.category.color),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = transactionIcon(tx),
                contentDescription = null,
                tint = categoryBadgeIconTint(tx.category),
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tx.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${tx.category.label} • ${tx.timeWib} WIB",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = LagoonColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = signedAmount,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = if (tx.isIncome) LagoonColors.Primary else LagoonColors.DangerText,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = LagoonColors.Muted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun formatSignedTransactionAmount(amountRp: Long, isIncome: Boolean): String {
    val absAmount = abs(amountRp)
    return if (isIncome) {
        "+${RupiahFormatter.format(absAmount)}"
    } else {
        RupiahFormatter.format(-absAmount)
    }
}

private fun formatSignedNet(netRp: Long): String = when {
    netRp > 0L -> "+${RupiahFormatter.format(netRp)}"
    netRp < 0L -> RupiahFormatter.format(netRp)
    else -> RupiahFormatter.format(0L)
}

private fun categoryBadgeIconTint(category: PreviewCategory): Color = when (category) {
    PreviewCategory.LAINNYA,
    PreviewCategory.KESEHATAN,
    PreviewCategory.HIBURAN -> LagoonColors.Ink
    else -> Color.White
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
