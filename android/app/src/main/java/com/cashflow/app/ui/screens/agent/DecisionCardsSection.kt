/**
 * Kartu opsi keputusan (maks 3), modal konfirmasi persetujuan terpisah, dan sheet Tawar balik.
 */
package com.cashflow.app.ui.screens.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.ProposalOptionModel
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.theme.LagoonColors

@Composable
fun DecisionCardsSection(
    options: List<ProposalOptionModel>,
    selectedOptionId: String?,
    agendaEvents: List<AgendaEventDto>,
    isStaleOrExpired: Boolean,
    isSubmitting: Boolean,
    isOffline: Boolean = false,
    onSelectOption: (String) -> Unit,
    onApproveClick: (ProposalOptionModel) -> Unit,
    onRejectClick: () -> Unit,
    onCounterClick: () -> Unit,
    onRecalculateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty() && !isStaleOrExpired) return
    val actionsEnabled = !isSubmitting && !isOffline

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isStaleOrExpired) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LagoonColors.DangerSurface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.error_stale_version),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.DangerText
                )
                LagoonPrimaryButton(
                    text = stringResource(R.string.action_recalculate),
                    onClick = onRecalculateClick
                )
            }
        }

        if (options.isNotEmpty()) {
            Text(
                text = "Opsi aman (Konservatif)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink
            )
            options.take(3).forEach { opt ->
                val isSelected = opt.optionId == selectedOptionId
                val deferredNames = opt.deferredGoalIds.mapNotNull { id ->
                    agendaEvents.firstOrNull { it.id == id }?.title
                }
                val title = optionHeadline(opt)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isSelected) LagoonColors.NavActivePill else LagoonColors.CardWhite)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) LagoonColors.Primary else LagoonColors.Line,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable(role = Role.Button, onClick = { onSelectOption(opt.optionId) })
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink
                    )
                    Text(
                        text = "Tanggal: ${DateFormatter.formatDisplay(opt.purchaseDate)} · Saldo minimum aman: ${RupiahFormatter.format(opt.conservativeMinBalanceRp)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                    if (deferredNames.isNotEmpty()) {
                        Text(
                            text = "Target ditunda: ${deferredNames.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Ink
                        )
                    }
                    opt.conditions.forEach { cond ->
                        Text(
                            text = "• $cond",
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Ink
                        )
                    }
                    if (!isStaleOrExpired) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LagoonPrimaryButton(
                            text = stringResource(R.string.action_approve_save),
                            enabled = actionsEnabled,
                            onClick = { if (actionsEnabled) onApproveClick(opt) }
                        )
                    }
                }
            }

            if (!isStaleOrExpired) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LagoonSecondaryButton(
                        text = stringResource(R.string.action_counter),
                        enabled = actionsEnabled,
                        onClick = { if (actionsEnabled) onCounterClick() },
                        modifier = Modifier.weight(1f)
                    )
                    LagoonSecondaryButton(
                        text = stringResource(R.string.action_reject),
                        isDanger = true,
                        enabled = actionsEnabled,
                        onClick = { if (actionsEnabled) onRejectClick() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun ApproveConfirmationDialog(
    pending: PendingApprovalConfirmation,
    actualBalanceRp: Long,
    currentVersion: Int,
    isSubmitting: Boolean,
    isOffline: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val nextVersion = currentVersion + 1
    val confirmEnabled = !isSubmitting && !isOffline
    val title = if (pending.option.actionType == "cap") {
        stringResource(R.string.confirm_cap_title, RupiahFormatter.formatDigits(pending.option.purchaseAmountRp))
    } else {
        stringResource(R.string.confirm_action_title, optionHeadline(pending.option))
    }
    val body = if (pending.option.actionType == "cap") {
        stringResource(
            R.string.confirm_cap_body,
            currentVersion,
            nextVersion,
            RupiahFormatter.formatDigits(actualBalanceRp)
        )
    } else {
        stringResource(
            R.string.confirm_plan_body,
            currentVersion,
            nextVersion,
            RupiahFormatter.formatDigits(actualBalanceRp)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LagoonColors.ElevatedSurface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, color = LagoonColors.Ink) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = LagoonColors.Ink) },
        confirmButton = {
            TextButton(
                enabled = confirmEnabled,
                onClick = onConfirm
            ) {
                Text(
                    text = if (isSubmitting) stringResource(R.string.state_loading) else stringResource(R.string.action_approve_save),
                    color = if (confirmEnabled) LagoonColors.Primary else LagoonColors.Muted,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = onDismiss
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = LagoonColors.Muted,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CounterProposalSheet(
    constraintText: String,
    onConstraintChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LagoonColors.ElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.counter_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )
            OutlinedTextField(
                value = constraintText,
                onValueChange = onConstraintChange,
                label = { Text(stringResource(R.string.counter_input_label)) },
                placeholder = { Text(stringResource(R.string.counter_input_hint)) },
                modifier = Modifier.fillMaxWidth()
            )
            LagoonPrimaryButton(
                text = stringResource(R.string.action_continue_consent),
                onClick = onSubmit
            )
            LagoonSecondaryButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss
            )
        }
    }
}

private fun optionHeadline(opt: ProposalOptionModel): String {
    val amt = RupiahFormatter.format(opt.purchaseAmountRp)
    return when (opt.actionType) {
        "cap" -> "Batasi belanja $amt"
        "delay_7" -> "Tunda belanja +7 hari ($amt)"
        "delay_14" -> "Tunda belanja +14 hari ($amt)"
        else -> "Pertahankan belanja $amt"
    }
}
