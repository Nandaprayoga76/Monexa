/**
 * Timeline eksekusi Glass-Box berbasis trace_json terverifikasi server dan preferensi Reduce Motion.
 */
package com.cashflow.app.ui.screens.agent

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.data.remote.dto.AgentTraceStepDto
import com.cashflow.app.ui.theme.LagoonColors

@Composable
fun GlassBoxTimeline(
    traceSteps: List<AgentTraceStepDto>,
    isRunning: Boolean,
    latencyMs: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        scale == 0f
    }

    if (traceSteps.isEmpty() && !isRunning) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.CardWhite)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Langkah verifikasi",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink
            )
            if (isRunning) {
                CircularProgressIndicator(
                    color = LagoonColors.Primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else if (latencyMs > 0) {
                Text(
                    text = "${latencyMs} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = LagoonColors.Muted
                )
            }
        }

        traceSteps.forEach { step ->
            val pillRow: @Composable () -> Unit = {
                TraceStepRow(step = step)
            }
            if (reduceMotion) {
                pillRow()
            } else {
                AnimatedVisibility(visible = true, enter = fadeIn()) {
                    pillRow()
                }
            }
        }
    }
}

@Composable
private fun TraceStepRow(step: AgentTraceStepDto) {
    val isBlocked = step.status == "blocked"
    val isAborted = step.status == "aborted"
    val bgColor = when {
        isBlocked || isAborted -> LagoonColors.DangerSurface
        else -> LagoonColors.NavActivePill
    }
    val fgColor = when {
        isBlocked || isAborted -> LagoonColors.DangerText
        else -> LagoonColors.NavActiveIcon
    }
    val icon = when {
        isBlocked -> Icons.Outlined.Block
        isAborted -> Icons.Outlined.ErrorOutline
        else -> Icons.Outlined.CheckCircle
    }
    val label = traceStepLabel(step.step)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = LagoonColors.Ink,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun traceStepLabel(stepKey: String): String = when (stepKey) {
    "get_conflicts" -> stringResource(R.string.tool_get_conflicts)
    "get_behavior" -> stringResource(R.string.tool_get_behavior)
    "compare_alternatives" -> stringResource(R.string.tool_compare_alternatives)
    "prepare_proposal" -> stringResource(R.string.tool_prepare_proposal)
    "scope_guard" -> stringResource(R.string.tool_scope_guard)
    "local_fallback" -> stringResource(R.string.tool_local_fallback)
    else -> stepKey
}
