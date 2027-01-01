/**
 * Layar penuh thread analisis Agen v2.0: riwayat multi-turn persisten, Glass-Box,
 * Digital Twin 3 skenario, kartu keputusan/draf mutasi, dan komposer dock persisten.
 */
package com.cashflow.app.ui.screens.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.DigitalTwinChartModel
import com.cashflow.app.core.model.ProposalOptionModel
import com.cashflow.app.core.model.RiskBadgeKind
import com.cashflow.app.core.model.computeRiskBadge
import com.cashflow.app.core.model.parseDigitalTwinChart
import com.cashflow.app.data.remote.dto.AgendaEventDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.SavingsGoalDto
import com.cashflow.app.ui.components.AppWaveLogo
import com.cashflow.app.ui.components.LagoonTopBar
import com.cashflow.app.ui.components.PersistentAgentDock
import com.cashflow.app.ui.theme.LagoonColors
import java.time.ZoneId
import java.time.ZonedDateTime

private val WIB_ZONE: ZoneId = ZoneId.of("Asia/Jakarta")

@Composable
fun AgentTabScreen(
    workspaceState: AgentWorkspaceUiState,
    firstName: String,
    riskBadge: RiskBadgeKind,
    agendaEvents: List<AgendaEventDto>,
    savingsGoals: List<SavingsGoalDto>,
    isOffline: Boolean,
    lastSyncedWib: String?,
    onBack: () -> Unit,
    onNewChat: () -> Unit,
    onAiStatusClick: () -> Unit,
    onComposerTextChange: (String) -> Unit,
    onSendQuestion: () -> Unit,
    onSelectHorizon: (Int) -> Unit,
    onOpenChartDetails: () -> Unit,
    onSelectOption: (String) -> Unit,
    onApproveOption: (ProposalOptionModel) -> Unit,
    onApproveDraft: () -> Unit,
    onRejectProposal: () -> Unit,
    onOpenCounterSheet: () -> Unit,
    onRecalculateStale: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val hasActiveTurn = workspaceState.isRunning ||
        workspaceState.lastUserQuestion.isNotBlank() ||
        !workspaceState.assistantMessage.isNullOrBlank() ||
        workspaceState.traceSteps.isNotEmpty() ||
        workspaceState.activeChart != null ||
        workspaceState.options.isNotEmpty() ||
        workspaceState.activeDraftPayload != null

    val priorRuns = remember(workspaceState.threadRuns, workspaceState.activeRunId, workspaceState.isRunning) {
        workspaceState.threadRuns.filter { run ->
            workspaceState.isRunning || run.runId != workspaceState.activeRunId
        }
    }
    val hasAnyContent = priorRuns.isNotEmpty() || hasActiveTurn
    val ghostChart = workspaceState.options
        .firstOrNull { it.optionId == workspaceState.selectedOptionId }
        ?.projection

    LaunchedEffect(
        workspaceState.threadRuns.size,
        workspaceState.isRunning,
        workspaceState.traceSteps.size,
        workspaceState.options.size,
        workspaceState.activeDraftPayload?.signature
    ) {
        if (hasAnyContent) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .imePadding()
            .navigationBarsPadding()
    ) {
        LagoonTopBar(
            title = stringResource(R.string.nav_agen),
            onBackClick = onBack,
            trailingAction = {
                IconButton(
                    onClick = onNewChat,
                    enabled = !workspaceState.isLoadingThread && !workspaceState.isSubmittingDecision,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddComment,
                        contentDescription = stringResource(R.string.action_new_chat),
                        tint = LagoonColors.Ink
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isOffline) {
                OfflineNoticeCard(lastSyncedWib = lastSyncedWib)
            }

            if (workspaceState.isLoadingThread && !hasAnyContent) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = LagoonColors.Primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else if (!hasAnyContent) {
                EmptyAgentThreadState(firstName = firstName)
            } else {
                priorRuns.forEach { run ->
                    HistoricalTurnBlock(
                        run = run,
                        horizonDays = workspaceState.horizonDays,
                        onSelectHorizon = onSelectHorizon,
                        onOpenChartDetails = onOpenChartDetails
                    )
                }

                if (hasActiveTurn) {
                    ActiveTurnBlock(
                        workspaceState = workspaceState,
                        riskBadge = riskBadge,
                        ghostChart = ghostChart,
                        agendaEvents = agendaEvents,
                        savingsGoals = savingsGoals,
                        isOffline = isOffline,
                        onSelectHorizon = onSelectHorizon,
                        onOpenChartDetails = onOpenChartDetails,
                        onSelectOption = onSelectOption,
                        onApproveOption = onApproveOption,
                        onApproveDraft = onApproveDraft,
                        onRejectProposal = onRejectProposal,
                        onOpenCounterSheet = onOpenCounterSheet,
                        onRecalculateStale = onRecalculateStale
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }

        PersistentAgentDock(
            composerText = workspaceState.composerText,
            onComposerTextChange = onComposerTextChange,
            onSubmit = onSendQuestion,
            onOpenAgent = { if (workspaceState.composerText.isNotBlank()) onSendQuestion() },
            onAiStatusClick = onAiStatusClick,
            enabled = !workspaceState.isRunning
        )
    }
}

@Composable
private fun EmptyAgentThreadState(firstName: String) {
    val greetingPrefix = remember {
        val hour = ZonedDateTime.now(WIB_ZONE).hour
        when {
            hour in 4..10 -> "Selamat Pagi"
            hour in 11..14 -> "Selamat Siang"
            hour in 15..17 -> "Selamat Sore"
            else -> "Selamat Malam"
        }
    }
    val greeting = if (firstName.isNotBlank()) {
        "$greetingPrefix, $firstName"
    } else {
        greetingPrefix
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppWaveLogo(color = LagoonColors.Primary, width = 54.dp)
        Text(
            text = greeting,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = LagoonColors.Ink,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Tanyakan rencana belanja, cek realisme target, atau minta bantu catat transaksi dan tagihan.",
            style = MaterialTheme.typography.bodyMedium,
            color = LagoonColors.Muted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun HistoricalTurnBlock(
    run: AgentRunDetailResponseDto,
    horizonDays: Int,
    onSelectHorizon: (Int) -> Unit,
    onOpenChartDetails: () -> Unit
) {
    val parsedChart = remember(run.chartJson) { parseDigitalTwinChart(run.chartJson) }
    val histRisk = remember(parsedChart) {
        computeRiskBadge(hasData = parsedChart != null, chart = parsedChart, hasWatchdogAlert = false)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (run.goalText.isNotBlank()) {
            UserBubble(text = run.goalText)
        }

        if (run.traceJson.isNotEmpty()) {
            GlassBoxTimeline(
                traceSteps = run.traceJson,
                isRunning = false,
                latencyMs = run.latencyMs,
                collapsible = true,
                initiallyExpanded = false
            )
        }

        if (parsedChart != null) {
            DigitalTwinChartCard(
                chart = parsedChart,
                horizonDays = horizonDays,
                riskBadge = histRisk,
                ghostOptionChart = null,
                onSelectHorizon = onSelectHorizon,
                onOpenDetails = onOpenChartDetails
            )
        }

        if (run.assistantMessage.isNotBlank()) {
            AssistantBubbleHeader()
            Text(
                text = run.assistantMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.Ink
            )
        }

        val proposal = run.proposal
        if (proposal != null) {
            val statusLabel = when (proposal.status) {
                "approved" -> if (proposal.proposalType == "mutation_draft") "Perubahan disimpan" else "Rencana disetujui"
                "rejected" -> if (proposal.proposalType == "mutation_draft") "Draf dibatalkan" else "Rencana ditolak"
                "stale" -> "Sudah usang (data berubah)"
                "expired" -> "Kedaluwarsa"
                else -> "Menunggu konfirmasi"
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LagoonColors.ChipSurface)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Muted
                )
            }
        }
    }
}

@Composable
private fun ActiveTurnBlock(
    workspaceState: AgentWorkspaceUiState,
    riskBadge: RiskBadgeKind,
    ghostChart: DigitalTwinChartModel?,
    agendaEvents: List<AgendaEventDto>,
    savingsGoals: List<SavingsGoalDto>,
    isOffline: Boolean,
    onSelectHorizon: (Int) -> Unit,
    onOpenChartDetails: () -> Unit,
    onSelectOption: (String) -> Unit,
    onApproveOption: (ProposalOptionModel) -> Unit,
    onApproveDraft: () -> Unit,
    onRejectProposal: () -> Unit,
    onOpenCounterSheet: () -> Unit,
    onRecalculateStale: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

        if (workspaceState.lastUserQuestion.isNotBlank()) {
            UserBubble(text = workspaceState.lastUserQuestion)
        }

        GlassBoxTimeline(
            traceSteps = workspaceState.traceSteps,
            isRunning = workspaceState.isRunning,
            latencyMs = workspaceState.activeRunLatencyMs,
            collapsible = !workspaceState.isRunning,
            initiallyExpanded = true
        )

        if (!workspaceState.assistantMessage.isNullOrBlank()) {
            AssistantBubbleHeader()
            Text(
                text = workspaceState.assistantMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.Ink
            )
        } else if (workspaceState.isRunning) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = LagoonColors.Primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Menganalisis dengan ${AppConfig.CLOUD_AI_LABEL}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Muted
                )
            }
        }

        workspaceState.activeChart?.let { chart ->
            DigitalTwinChartCard(
                chart = chart,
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

        val draftPayload = workspaceState.activeDraftPayload
        if (workspaceState.activeProposalType == "mutation_draft" && draftPayload != null) {
            MutationDraftCardSection(
                draftPayload = draftPayload,
                isStaleOrExpired = workspaceState.isStaleOrExpired,
                isSubmitting = workspaceState.isSubmittingDecision,
                isOffline = isOffline,
                onApproveDraft = onApproveDraft,
                onRejectDraft = onRejectProposal,
                onRecalculateClick = onRecalculateStale
            )
        } else {
            DecisionCardsSection(
                options = workspaceState.options,
                selectedOptionId = workspaceState.selectedOptionId,
                agendaEvents = agendaEvents,
                savingsGoals = savingsGoals,
                isStaleOrExpired = workspaceState.isStaleOrExpired,
                isSubmitting = workspaceState.isSubmittingDecision,
                isOffline = isOffline,
                onSelectOption = onSelectOption,
                onApproveClick = onApproveOption,
                onRejectClick = onRejectProposal,
                onCounterClick = onOpenCounterSheet,
                onRecalculateClick = onRecalculateStale
            )
        }
    }
}

@Composable
private fun UserBubble(text: String) {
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
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.Ink
            )
        }
    }
}

@Composable
private fun AssistantBubbleHeader() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AppWaveLogo(color = LagoonColors.Primary, width = 26.dp)
        Text(
            text = AppConfig.APP_NAME,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = LagoonColors.Ink
        )
    }
}

@Composable
private fun OfflineNoticeCard(lastSyncedWib: String?) {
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
