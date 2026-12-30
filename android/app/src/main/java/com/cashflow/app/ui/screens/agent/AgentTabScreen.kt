/**
 * Tab Agen live: strip ringkas, Watchdog, gelembung tanya jawab, Glass-Box, Digital Twin, dan keputusan.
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.DigitalTwinChartModel
import com.cashflow.app.core.model.ProposalOptionModel
import com.cashflow.app.core.model.RiskBadgeKind
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.WatchdogAlertDto
import com.cashflow.app.ui.components.AppWaveLogo
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.theme.LagoonColors

@Composable
fun AgentTabScreen(
    workspaceState: AgentWorkspaceUiState,
    headlineAmountRp: Long,
    summaryText: String,
    riskBadge: RiskBadgeKind,
    baselineChart: DigitalTwinChartModel?,
    watchdogAlert: WatchdogAlertDto?,
    showWatchdog: Boolean,
    agendaEvents: List<AgendaEventDto>,
    isOffline: Boolean,
    lastSyncedWib: String?,
    onComposerTextChange: (String) -> Unit,
    onSendQuestion: () -> Unit,
    onOpenPurchaseCheck: () -> Unit,
    onOpenTransactionForm: () -> Unit,
    onWatchdogSolve: () -> Unit,
    onWatchdogDismiss: () -> Unit,
    onSelectHorizon: (Int) -> Unit,
    onOpenChartDetails: () -> Unit,
    onSelectOption: (String) -> Unit,
    onApproveOption: (ProposalOptionModel) -> Unit,
    onRejectProposal: () -> Unit,
    onOpenCounterSheet: () -> Unit,
    onRecalculateStale: () -> Unit,
    modifier: Modifier = Modifier,
    topContent: @Composable (() -> Unit)? = null
) {
    val activeChart = workspaceState.activeChart ?: baselineChart
    val ghostChart = workspaceState.options
        .firstOrNull { it.optionId == workspaceState.selectedOptionId }
        ?.projection
    val displayQuestion = workspaceState.lastUserQuestion
    val displayAssistant = workspaceState.assistantMessage ?: summaryText

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (topContent != null) {
                topContent()
            }

            if (isOffline) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LagoonColors.DangerSurface)
                        .padding(12.dp)
                ) {
                    val offlineText = if (!lastSyncedWib.isNullOrBlank()) {
                        stringResource(R.string.error_offline, lastSyncedWib)
                    } else {
                        stringResource(R.string.error_offline_no_sync)
                    }
                    Text(
                        text = offlineText,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.DangerText
                    )
                }
            }

            if (showWatchdog && watchdogAlert != null) {
                WatchdogBanner(
                    alert = watchdogAlert,
                    onSolve = onWatchdogSolve,
                    onDismiss = onWatchdogDismiss
                )
            }

            if (workspaceState.isFallbackMode) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LagoonColors.NoticeSurface)
                        .padding(12.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.fallback_banner_message,
                            AppConfig.CLOUD_AI_LABEL
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink
                    )
                }
            }

            if (displayQuestion.isNotBlank()) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .widthIn(max = 310.dp)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 22.dp,
                                    topEnd = 22.dp,
                                    bottomStart = 22.dp,
                                    bottomEnd = 5.dp
                                )
                            )
                            .background(LagoonColors.UserBubble)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = displayQuestion,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LagoonColors.Ink
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppWaveLogo(color = LagoonColors.Primary, width = 30.dp)
                    Text(
                        text = AppConfig.APP_NAME,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink
                    )
                }
                Text(
                    text = RupiahFormatter.format(headlineAmountRp),
                    style = MaterialTheme.typography.displaySmall,
                    color = LagoonColors.Ink
                )
                Text(
                    text = displayAssistant,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Ink
                )
            }

            GlassBoxTimeline(
                traceSteps = workspaceState.traceSteps,
                isRunning = workspaceState.isRunning,
                latencyMs = workspaceState.activeRunLatencyMs
            )

            if (activeChart != null) {
                DigitalTwinChartCard(
                    chart = activeChart,
                    horizonDays = workspaceState.horizonDays,
                    riskBadge = riskBadge,
                    ghostOptionChart = ghostChart,
                    onSelectHorizon = onSelectHorizon,
                    onOpenDetails = onOpenChartDetails
                )
            }

            if (workspaceState.noSafeBreachDate != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LagoonColors.DangerSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.no_safe_options_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.DangerText
                    )
                    Text(
                        text = stringResource(
                            R.string.error_no_safe_options,
                            RupiahFormatter.formatDigits(workspaceState.noSafeShortfallRp),
                            DateFormatter.formatDisplay(workspaceState.noSafeBreachDate)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.DangerText
                    )
                }
            }

            DecisionCardsSection(
                options = workspaceState.options,
                selectedOptionId = workspaceState.selectedOptionId,
                agendaEvents = agendaEvents,
                isStaleOrExpired = workspaceState.isStaleOrExpired,
                isSubmitting = workspaceState.isSubmittingDecision,
                isOffline = isOffline,
                onSelectOption = onSelectOption,
                onApproveClick = onApproveOption,
                onRejectClick = onRejectProposal,
                onCounterClick = onOpenCounterSheet,
                onRecalculateClick = onRecalculateStale
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LagoonColors.Background)
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onOpenPurchaseCheck)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ShoppingBag,
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.quick_check_purchase),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .width(1.dp)
                        .height(19.dp)
                        .background(LagoonColors.QuickDivider)
                )

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onOpenTransactionForm)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.quick_record_money),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink
                    )
                }
            }

            val hintText = stringResource(R.string.agent_input_hint, AppConfig.APP_NAME)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(LagoonColors.CardWhite)
                    .border(1.dp, LagoonColors.ComposerBorder, RoundedCornerShape(30.dp))
                    .padding(start = 18.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (workspaceState.composerText.isEmpty()) {
                        Text(
                            text = hintText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = LagoonColors.Placeholder
                        )
                    }
                    BasicTextField(
                        value = workspaceState.composerText,
                        onValueChange = onComposerTextChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = LagoonColors.Ink),
                        cursorBrush = SolidColor(LagoonColors.Primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSendQuestion() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = hintText }
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(LagoonColors.Primary)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.action_send),
                            onClick = onSendQuestion
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.action_send),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchdogBanner(
    alert: WatchdogAlertDto,
    onSolve: () -> Unit,
    onDismiss: () -> Unit
) {
    val bodyText = if (alert.reason == "projected_reserve_breach" && alert.firstBreachDate != null) {
        stringResource(
            R.string.watchdog_dynamic_breach,
            RupiahFormatter.formatDigits(alert.maxShortfallRp),
            DateFormatter.formatDisplay(alert.firstBreachDate)
        )
    } else if (alert.overdueIncomeCount > 0 && alert.maxShortfallRp == 150_000L) {
        stringResource(R.string.watchdog_f01_message)
    } else {
        alert.message
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.DangerSurface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = LagoonColors.DangerText,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.watchdog_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.DangerText
            )
        }
        Text(
            text = bodyText,
            style = MaterialTheme.typography.bodySmall,
            color = LagoonColors.Ink
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LagoonPrimaryButton(
                text = stringResource(R.string.action_find_solution),
                onClick = onSolve,
                modifier = Modifier.weight(1f)
            )
            LagoonSecondaryButton(
                text = stringResource(R.string.action_later),
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
