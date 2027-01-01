/**
 * Editor aturan pengulangan agenda bergaya Google Calendar dengan pratinjau bahasa Indonesia langsung.
 */
package com.cashflow.app.ui.screens.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.model.DOW_FULL_LABELS
import com.cashflow.app.core.model.DOW_INITIAL_LABELS
import com.cashflow.app.core.model.MONTH_SHORT_LABELS
import com.cashflow.app.core.model.RepeatRuleExpander
import com.cashflow.app.core.model.RepeatRuleModel
import com.cashflow.app.ui.theme.LagoonColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val MIN_INTERVAL = 1
private const val MAX_INTERVAL = 99
private const val MIN_COUNT = 1
private const val MAX_COUNT = 365
private const val DEFAULT_UNTIL_DAYS_AHEAD = 90L
private const val DEFAULT_COUNT = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaRecurrenceEditor(
    startDate: LocalDate,
    value: RepeatRuleModel,
    onValueChange: (RepeatRuleModel) -> Unit,
    modifier: Modifier = Modifier
) {
    val normalized = remember(startDate, value) { RepeatRuleExpander.normalize(startDate, value) }
    val startDow = RepeatRuleExpander.dayOfWeekIndex(startDate)
    val startDowName = DOW_FULL_LABELS[startDow]
    val startMonthShort = MONTH_SHORT_LABELS[startDate.monthValue - 1]

    var presetMenuOpen by remember { mutableStateOf(false) }
    var freqMenuOpen by remember { mutableStateOf(false) }
    var endMenuOpen by remember { mutableStateOf(false) }
    var showUntilPicker by remember { mutableStateOf(false) }
    var showMinOneDayHint by remember { mutableStateOf(false) }

    val presetOptions = listOf(
        "none" to stringResource(R.string.recurrence_none),
        "daily" to stringResource(R.string.recurrence_daily),
        "weekdays" to stringResource(R.string.recurrence_weekdays),
        "weekly" to stringResource(R.string.recurrence_weekly, startDowName),
        "biweekly" to stringResource(R.string.recurrence_biweekly, startDowName),
        "monthly" to stringResource(R.string.recurrence_monthly, startDate.dayOfMonth),
        "yearly" to stringResource(R.string.recurrence_yearly, startDate.dayOfMonth, startMonthShort),
        "custom" to stringResource(R.string.recurrence_custom)
    )
    val freqOptions = listOf(
        "daily" to stringResource(R.string.recurrence_freq_daily),
        "weekly" to stringResource(R.string.recurrence_freq_weekly),
        "monthly" to stringResource(R.string.recurrence_freq_monthly),
        "yearly" to stringResource(R.string.recurrence_freq_yearly)
    )
    val endOptions = listOf(
        "never" to stringResource(R.string.recurrence_end_never),
        "until" to stringResource(R.string.recurrence_end_until),
        "count" to stringResource(R.string.recurrence_end_count)
    )

    val parsedUntil = remember(normalized.until) {
        normalized.until?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
    }
    val hasUntilError = normalized.endType == "until" &&
        (parsedUntil == null || parsedUntil.isBefore(startDate))

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        EditorDropdownField(
            label = stringResource(R.string.recurrence_label),
            selectedText = presetOptions.firstOrNull { it.first == normalized.preset }?.second
                ?: stringResource(R.string.recurrence_none),
            expanded = presetMenuOpen,
            onExpandedChange = { presetMenuOpen = it },
            options = presetOptions,
            onSelect = { presetKey ->
                presetMenuOpen = false
                showMinOneDayHint = false
                val nextFreq = when (presetKey) {
                    "daily" -> "daily"
                    "monthly" -> "monthly"
                    "yearly" -> "yearly"
                    "custom" -> normalized.freq
                    else -> "weekly"
                }
                val nextInterval = when (presetKey) {
                    "biweekly" -> 2
                    "custom" -> normalized.interval
                    else -> 1
                }
                onValueChange(
                    normalized.copy(
                        preset = presetKey,
                        freq = nextFreq,
                        interval = nextInterval,
                        byDay = if (presetKey == "custom" && nextFreq == "weekly") {
                            normalized.byDay.ifEmpty { listOf(startDow) }
                        } else {
                            listOf(startDow)
                        },
                        endType = if (presetKey == "none") "never" else normalized.endType
                    )
                )
            }
        )

        if (normalized.preset == "custom") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LagoonColors.Background)
                    .border(1.dp, LagoonColors.Line, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.recurrence_repeat_every),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = LagoonColors.Ink
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NumericStepper(
                        value = normalized.interval,
                        minValue = MIN_INTERVAL,
                        maxValue = MAX_INTERVAL,
                        onValueChange = { nextInterval ->
                            onValueChange(normalized.copy(interval = nextInterval))
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        EditorDropdownButton(
                            text = freqOptions.firstOrNull { it.first == normalized.freq }?.second
                                ?: stringResource(R.string.recurrence_freq_weekly),
                            onClick = { freqMenuOpen = true }
                        )
                        DropdownMenu(
                            expanded = freqMenuOpen,
                            onDismissRequest = { freqMenuOpen = false }
                        ) {
                            freqOptions.forEach { (freqKey, freqLabel) ->
                                DropdownMenuItem(
                                    text = { Text(freqLabel) },
                                    onClick = {
                                        freqMenuOpen = false
                                        showMinOneDayHint = false
                                        onValueChange(
                                            normalized.copy(
                                                freq = freqKey,
                                                byDay = if (freqKey == "weekly") {
                                                    normalized.byDay.ifEmpty { listOf(startDow) }
                                                } else {
                                                    listOf(startDow)
                                                }
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                if (normalized.freq == "weekly") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.recurrence_repeat_on_days),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = LagoonColors.Ink
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            DOW_INITIAL_LABELS.forEachIndexed { idx, initial ->
                                val active = normalized.byDay.contains(idx)
                                val fullName = DOW_FULL_LABELS[idx]
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (active) LagoonColors.Primary else LagoonColors.ElevatedSurface)
                                        .border(
                                            width = 1.dp,
                                            color = if (active) LagoonColors.Primary else LagoonColors.Line,
                                            shape = CircleShape
                                        )
                                        .semantics {
                                            selected = active
                                            contentDescription = fullName
                                        }
                                        .clickable(role = Role.Checkbox) {
                                            if (active && normalized.byDay.size <= 1) {
                                                showMinOneDayHint = true
                                            } else {
                                                showMinOneDayHint = false
                                                val updatedDays = if (active) {
                                                    normalized.byDay.filterNot { it == idx }
                                                } else {
                                                    (normalized.byDay + idx).distinct().sorted()
                                                }
                                                onValueChange(normalized.copy(byDay = updatedDays))
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initial,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (active) Color.White else LagoonColors.Muted
                                    )
                                }
                            }
                        }
                        if (showMinOneDayHint) {
                            Text(
                                text = stringResource(R.string.recurrence_min_one_day),
                                style = MaterialTheme.typography.bodySmall,
                                color = LagoonColors.DangerText
                            )
                        }
                    }
                }
            }
        }

        if (normalized.preset != "none") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LagoonColors.Background)
                    .border(1.dp, LagoonColors.Line, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EditorDropdownField(
                    label = stringResource(R.string.recurrence_end_label),
                    selectedText = endOptions.firstOrNull { it.first == normalized.endType }?.second
                        ?: stringResource(R.string.recurrence_end_never),
                    expanded = endMenuOpen,
                    onExpandedChange = { endMenuOpen = it },
                    options = endOptions,
                    onSelect = { endKey ->
                        endMenuOpen = false
                        val defaultUntil = startDate.plusDays(DEFAULT_UNTIL_DAYS_AHEAD).toString()
                        onValueChange(
                            normalized.copy(
                                endType = endKey,
                                until = if (endKey == "until") normalized.until ?: defaultUntil else null,
                                count = if (endKey == "count") normalized.count ?: DEFAULT_COUNT else null
                            )
                        )
                    }
                )

                if (normalized.endType == "until") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.recurrence_until_label),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = LagoonColors.Ink
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LagoonColors.ElevatedSurface)
                                .border(
                                    width = if (hasUntilError) 2.dp else 1.dp,
                                    color = if (hasUntilError) LagoonColors.DangerText else LagoonColors.Muted,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable(role = Role.Button) { showUntilPicker = true }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = parsedUntil?.let { RepeatRuleExpander.formatFullDate(it) }
                                    ?: RepeatRuleExpander.formatFullDate(startDate.plusDays(DEFAULT_UNTIL_DAYS_AHEAD)),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (hasUntilError) LagoonColors.DangerText else LagoonColors.Ink
                            )
                            Icon(
                                imageVector = Icons.Outlined.CalendarToday,
                                contentDescription = null,
                                tint = if (hasUntilError) LagoonColors.DangerText else LagoonColors.Muted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (hasUntilError) {
                            Text(
                                text = stringResource(R.string.recurrence_until_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = LagoonColors.DangerText
                            )
                        }
                    }
                }

                if (normalized.endType == "count") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.recurrence_count_label),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = LagoonColors.Ink
                        )
                        NumericStepper(
                            value = normalized.count ?: DEFAULT_COUNT,
                            minValue = MIN_COUNT,
                            maxValue = MAX_COUNT,
                            onValueChange = { nextCount ->
                                onValueChange(normalized.copy(count = nextCount))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LagoonColors.NavActivePill)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Repeat,
                    contentDescription = null,
                    tint = LagoonColors.LinkText,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = RepeatRuleExpander.formatRepeatLabel(startDate, normalized),
                    style = MaterialTheme.typography.labelMedium,
                    color = LagoonColors.LinkText
                )
            }
        }
    }

    if (showUntilPicker) {
        val initialMillis = (parsedUntil ?: startDate.plusDays(DEFAULT_UNTIL_DAYS_AHEAD))
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showUntilPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedMillis = pickerState.selectedDateMillis
                        if (pickedMillis != null) {
                            val pickedDate = Instant.ofEpochMilli(pickedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            onValueChange(normalized.copy(until = pickedDate.toString()))
                        }
                        showUntilPicker = false
                    }
                ) {
                    Text(stringResource(R.string.action_save_changes))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUntilPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun EditorDropdownField(
    label: String,
    selectedText: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = LagoonColors.Ink
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            EditorDropdownButton(
                text = selectedText,
                onClick = { onExpandedChange(true) }
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { onExpandedChange(false) }
            ) {
                options.forEach { (key, optionLabel) ->
                    DropdownMenuItem(
                        text = { Text(optionLabel) },
                        onClick = { onSelect(key) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorDropdownButton(
    text: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(LagoonColors.ElevatedSurface)
            .border(1.dp, LagoonColors.Muted, RoundedCornerShape(14.dp))
            .clickable(role = Role.DropdownList, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = LagoonColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Outlined.KeyboardArrowDown,
            contentDescription = null,
            tint = LagoonColors.Muted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun NumericStepper(
    value: Int,
    minValue: Int,
    maxValue: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var draftText by remember(value) { mutableStateOf(value.toString()) }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LagoonColors.ElevatedSurface)
                .border(1.dp, LagoonColors.Line, RoundedCornerShape(12.dp))
                .clickable(
                    enabled = value > minValue,
                    role = Role.Button,
                    onClickLabel = "Kurangi",
                    onClick = { onValueChange((value - 1).coerceIn(minValue, maxValue)) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Remove,
                contentDescription = null,
                tint = if (value > minValue) LagoonColors.Ink else LagoonColors.Muted,
                modifier = Modifier.size(18.dp)
            )
        }
        OutlinedTextField(
            value = draftText,
            onValueChange = { raw ->
                val digitsOnly = raw.filter(Char::isDigit).take(3)
                draftText = digitsOnly
                val parsed = digitsOnly.toIntOrNull()
                if (parsed != null) {
                    onValueChange(parsed.coerceIn(minValue, maxValue))
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LagoonColors.ElevatedSurface)
                .border(1.dp, LagoonColors.Line, RoundedCornerShape(12.dp))
                .clickable(
                    enabled = value < maxValue,
                    role = Role.Button,
                    onClickLabel = "Tambah",
                    onClick = { onValueChange((value + 1).coerceIn(minValue, maxValue)) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = null,
                tint = if (value < maxValue) LagoonColors.Ink else LagoonColors.Muted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
