/**
 * Layar tab Kalender agenda berulang dengan grid bulanan, filter jenis, dan daftar kejadian.
 */
package com.cashflow.app.ui.screens.calendar

import androidx.compose.foundation.ScrollState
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.AgendaOccurrenceItem
import com.cashflow.app.core.model.DOW_SHORT_LABELS
import com.cashflow.app.core.model.RepeatRuleExpander
import com.cashflow.app.core.model.RepeatRuleModel
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import java.time.YearMonth

private const val MAX_DAY_DOTS = 3
private const val MINUS_SIGN = "−"
private const val DAYS_PER_WEEK = 7

enum class CalendarFilter {
    ALL,
    BILL,
    INCOME
}

data class CalendarAgendaItem(
    val eventId: String,
    val title: String,
    val kind: String,
    val amountRp: Long,
    val priority: Int,
    val dueDateIso: String,
    val repeatRule: RepeatRuleModel = RepeatRuleModel(),
    val realizedDates: Set<String> = emptySet()
)

private fun isOutflowKind(kind: String): Boolean = kind == "bill" || kind == "essential"

@Composable
fun CalendarTabScreen(
    displayedMonth: YearMonth,
    selectedDate: LocalDate?,
    filter: CalendarFilter,
    agendaItems: List<CalendarAgendaItem>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDate: (LocalDate?) -> Unit,
    onSelectFilter: (CalendarFilter) -> Unit,
    onOccurrenceClick: (AgendaOccurrenceItem) -> Unit,
    onAddAgendaClick: () -> Unit,
    modifier: Modifier = Modifier,
    todayDate: LocalDate = DateFormatter.todayJakarta(),
    scrollState: ScrollState = rememberScrollState()
) {
    val monthStart = displayedMonth.atDay(1)
    val monthEnd = displayedMonth.atEndOfMonth()

    val startDateByEventId = remember(agendaItems) {
        agendaItems.mapNotNull { item ->
            runCatching { item.eventId to LocalDate.parse(item.dueDateIso) }.getOrNull()
        }.toMap()
    }

    val monthOccurrences = remember(agendaItems, displayedMonth) {
        buildList {
            for (item in agendaItems) {
                val startDate = runCatching { LocalDate.parse(item.dueDateIso) }.getOrNull() ?: continue
                addAll(
                    RepeatRuleExpander.expandOccurrences(
                        eventId = item.eventId,
                        title = item.title,
                        kind = item.kind,
                        amountRp = item.amountRp,
                        priority = item.priority,
                        startDate = startDate,
                        repeatRule = item.repeatRule,
                        realizedDates = item.realizedDates,
                        rangeStart = monthStart,
                        rangeEnd = monthEnd
                    )
                )
            }
        }.sortedWith(compareBy<AgendaOccurrenceItem> { it.occurrenceDate }.thenBy { it.eventId })
    }

    val occurrencesByDate = remember(monthOccurrences) {
        monthOccurrences.groupBy { it.occurrenceDate }
    }

    val visibleOccurrences = remember(monthOccurrences, selectedDate, filter) {
        monthOccurrences
            .filter { occ -> selectedDate == null || occ.occurrenceDate == selectedDate }
            .filter { occ ->
                when (filter) {
                    CalendarFilter.ALL -> true
                    CalendarFilter.BILL -> isOutflowKind(occ.kind)
                    CalendarFilter.INCOME -> !isOutflowKind(occ.kind)
                }
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CalendarMonthCard(
            displayedMonth = displayedMonth,
            todayDate = todayDate,
            selectedDate = selectedDate,
            occurrencesByDate = occurrencesByDate,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth,
            onDayClick = { clickedDate ->
                onSelectDate(if (selectedDate == clickedDate) null else clickedDate)
            },
            onClearSelectedDate = { onSelectDate(null) }
        )

        CalendarFilterBar(
            selectedFilter = filter,
            onSelectFilter = onSelectFilter
        )

        if (visibleOccurrences.isEmpty()) {
            CalendarEmptyState(onAddAgendaClick = onAddAgendaClick)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                visibleOccurrences.forEach { occ ->
                    val eventStartDate = startDateByEventId[occ.eventId] ?: occ.occurrenceDate
                    CalendarOccurrenceCard(
                        occurrence = occ,
                        eventStartDate = eventStartDate,
                        onClick = { onOccurrenceClick(occ) }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun CalendarMonthCard(
    displayedMonth: YearMonth,
    todayDate: LocalDate,
    selectedDate: LocalDate?,
    occurrencesByDate: Map<LocalDate, List<AgendaOccurrenceItem>>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDayClick: (LocalDate) -> Unit,
    onClearSelectedDate: () -> Unit
) {
    val firstDayOfMonth = displayedMonth.atDay(1)
    val leadingBlanks = RepeatRuleExpander.dayOfWeekIndex(firstDayOfMonth)
    val daysInMonth = displayedMonth.lengthOfMonth()
    val totalCells = leadingBlanks + daysInMonth
    val weekCount = (totalCells + DAYS_PER_WEEK - 1) / DAYS_PER_WEEK

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LagoonColors.ElevatedSurface,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LagoonColors.Background)
                        .clickable(role = Role.Button, onClick = onPreviousMonth),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.calendar_prev_month),
                        tint = LagoonColors.Ink
                    )
                }
                Text(
                    text = RepeatRuleExpander.formatMonthYear(
                        displayedMonth.year,
                        displayedMonth.monthValue
                    ),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = LagoonColors.Ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LagoonColors.Background)
                        .clickable(role = Role.Button, onClick = onNextMonth),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.calendar_next_month),
                        tint = LagoonColors.Ink
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                DOW_SHORT_LABELS.forEach { dayLabel ->
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (week in 0 until weekCount) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (col in 0 until DAYS_PER_WEEK) {
                            val cellIndex = week * DAYS_PER_WEEK + col
                            val dayNumber = cellIndex - leadingBlanks + 1
                            if (dayNumber !in 1..daysInMonth) {
                                Spacer(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                )
                            } else {
                                val cellDate = displayedMonth.atDay(dayNumber)
                                val cellOccurrences = occurrencesByDate[cellDate].orEmpty()
                                val isToday = cellDate == todayDate
                                val isSelected = cellDate == selectedDate
                                CalendarDayCell(
                                    dayNumber = dayNumber,
                                    isToday = isToday,
                                    isSelected = isSelected,
                                    occurrences = cellOccurrences,
                                    onClick = { onDayClick(cellDate) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            if (selectedDate != null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(LagoonColors.NavActivePill)
                            .clickable(role = Role.Button, onClick = onClearSelectedDate)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.calendar_show_all_month),
                            style = MaterialTheme.typography.labelMedium,
                            color = LagoonColors.LinkText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    dayNumber: Int,
    isToday: Boolean,
    isSelected: Boolean,
    occurrences: List<AgendaOccurrenceItem>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isSelected) LagoonColors.Primary else Color.Transparent
    val borderModifier = if (isToday && !isSelected) {
        Modifier.border(1.5.dp, LagoonColors.Primary, RoundedCornerShape(12.dp))
    } else {
        Modifier
    }
    val textColor = if (isSelected) Color.White else LagoonColors.Ink

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .then(borderModifier)
            .semantics { selected = isSelected }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = dayNumber.toString(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(3.dp))
        Row(
            modifier = Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            occurrences.take(MAX_DAY_DOTS).forEach { occ ->
                val dotColor = when {
                    isSelected -> Color.White
                    occ.isRealized -> LagoonColors.Muted
                    isOutflowKind(occ.kind) -> LagoonColors.DangerText
                    occ.kind == "income_fixed" -> LagoonColors.Primary
                    else -> LagoonColors.HeroMid
                }
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
    }
}

@Composable
private fun CalendarFilterBar(
    selectedFilter: CalendarFilter,
    onSelectFilter: (CalendarFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.Line)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val options = listOf(
            CalendarFilter.ALL to stringResource(R.string.calendar_filter_all),
            CalendarFilter.BILL to stringResource(R.string.calendar_filter_bill),
            CalendarFilter.INCOME to stringResource(R.string.calendar_filter_income)
        )
        options.forEach { (filterOption, label) ->
            val active = filterOption == selectedFilter
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) LagoonColors.ElevatedSurface else Color.Transparent)
                    .semantics { selected = active }
                    .clickable(role = Role.Tab, onClick = { onSelectFilter(filterOption) })
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (active) LagoonColors.Ink else LagoonColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarOccurrenceCard(
    occurrence: AgendaOccurrenceItem,
    eventStartDate: LocalDate,
    onClick: () -> Unit
) {
    val isOutflow = isOutflowKind(occurrence.kind)
    val signedAmount = if (isOutflow) {
        "$MINUS_SIGN${RupiahFormatter.format(occurrence.amountRp)}"
    } else {
        "+${RupiahFormatter.format(occurrence.amountRp)}"
    }
    val (pillBg, pillFg, pillLabel) = when {
        occurrence.isRealized -> Triple(
            LagoonColors.NavActivePill,
            LagoonColors.Primary,
            stringResource(R.string.calendar_status_done)
        )
        occurrence.kind == "bill" -> Triple(
            LagoonColors.DangerSurface,
            LagoonColors.DangerText,
            stringResource(R.string.calendar_status_bill)
        )
        occurrence.kind == "essential" -> Triple(
            LagoonColors.DangerSurface,
            LagoonColors.DangerText,
            stringResource(R.string.calendar_status_essential)
        )
        occurrence.kind == "income_fixed" -> Triple(
            LagoonColors.NavActivePill,
            LagoonColors.Primary,
            stringResource(R.string.calendar_status_income_fixed)
        )
        else -> Triple(
            LagoonColors.ChipSurface,
            LagoonColors.HeroMid,
            stringResource(R.string.calendar_status_income_uncertain)
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LagoonColors.ElevatedSurface,
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (occurrence.isRealized) 0.68f else 1f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = occurrence.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = LagoonColors.Ink
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = pillFg
                        )
                    }
                }
                Text(
                    text = stringResource(
                        R.string.calendar_due_prefix,
                        RepeatRuleExpander.formatFullDate(occurrence.occurrenceDate)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Muted
                )
                if (occurrence.repeatRule.preset != "none") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Repeat,
                            contentDescription = null,
                            tint = LagoonColors.LinkText,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = RepeatRuleExpander.formatRepeatLabel(
                                startDate = eventStartDate,
                                rule = occurrence.repeatRule
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = LagoonColors.LinkText
                        )
                    }
                }
            }
            Text(
                text = signedAmount,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (isOutflow) LagoonColors.DangerText else LagoonColors.Primary,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun CalendarEmptyState(onAddAgendaClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LagoonColors.ElevatedSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.CalendarMonth,
                contentDescription = null,
                tint = LagoonColors.Muted,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = stringResource(R.string.calendar_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.Muted,
                textAlign = TextAlign.Center
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onAddAgendaClick)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.calendar_add_agenda),
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.LinkText
                )
            }
        }
    }
}
