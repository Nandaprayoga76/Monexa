/**
 * Tab Goals live: hanya menampilkan persentase tanpa nominal Rupiah di kartu utama maupun baris daftar.
 */
package com.cashflow.app.ui.screens.goals

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cashflow.app.R
import com.cashflow.app.ui.components.GoalMountainIllustration
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonProgressRing
import com.cashflow.app.ui.components.LagoonProgressTrack
import com.cashflow.app.ui.preview.GoalIconKind
import com.cashflow.app.ui.preview.PreviewGoal
import com.cashflow.app.ui.theme.LagoonColors

data class LiveGoalItem(
    val backendId: String,
    val priority: Int,
    val isRealized: Boolean,
    val preview: PreviewGoal
)

@Composable
fun GoalsTabScreen(
    goals: List<LiveGoalItem>,
    scrollState: ScrollState = rememberScrollState(),
    rowFocusRequesters: Map<String, FocusRequester> = emptyMap(),
    onGoalClick: (LiveGoalItem) -> Unit,
    onAddGoalClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val primaryItem = goals.firstOrNull()
    val otherItems = if (goals.size > 1) goals.drop(1) else emptyList()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 22.dp, vertical = 8.dp)
    ) {
        if (goals.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 56.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = LagoonColors.Muted,
                    modifier = Modifier.size(38.dp)
                )
                Text(
                    text = stringResource(R.string.goals_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Muted,
                    textAlign = TextAlign.Center
                )
                LagoonPrimaryButton(
                    text = stringResource(R.string.goals_add_action),
                    onClick = onAddGoalClick
                )
            }
        }
        if (primaryItem != null) {
            val primaryGoal = primaryItem.preview
            val requester = rowFocusRequesters[primaryItem.backendId]
            val a11yLabel = context.getString(
                R.string.a11y_goal_row,
                primaryGoal.title,
                primaryGoal.progressPercent
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 236.dp)
                    .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                    .focusable()
                    .clearAndSetSemantics {
                        contentDescription = a11yLabel
                        role = Role.Button
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(LagoonColors.GoalHeroStart, LagoonColors.GoalHeroEnd)
                        )
                    )
                    .clickable(role = Role.Button, onClick = { onGoalClick(primaryItem) })
            ) {
                if (primaryGoal.iconKind == GoalIconKind.PLANE) {
                    GoalMountainIllustration(modifier = Modifier.matchParentSize())
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Text(
                        text = primaryGoal.title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 25.sp,
                            lineHeight = 29.sp
                        ),
                        color = LagoonColors.Ink,
                        modifier = Modifier.fillMaxWidth(0.58f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = primaryGoal.dueMonthLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LagoonColors.GoalDeadlineText
                    )
                    Spacer(modifier = Modifier.height(34.dp))
                    Text(
                        text = "${primaryGoal.progressPercent}%",
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp),
                        color = LagoonColors.Ink
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LagoonProgressTrack(
                        progressFraction = primaryGoal.progressPercent / 100f,
                        height = 15.dp,
                        trackColor = LagoonColors.GoalHeroTrack,
                        modifier = Modifier.fillMaxWidth(0.73f)
                    )
                }
            }
        }

        if (otherItems.isNotEmpty()) {
            Spacer(modifier = Modifier.height(27.dp))
            Text(
                text = "Target lainnya",
                style = MaterialTheme.typography.titleMedium,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(13.dp))
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

            otherItems.forEach { item ->
                val goal = item.preview
                val requester = rowFocusRequesters[item.backendId]
                val a11yLabel = context.getString(
                    R.string.a11y_goal_row,
                    goal.title,
                    goal.progressPercent
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 88.dp)
                        .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                        .focusable()
                        .clearAndSetSemantics {
                            contentDescription = a11yLabel
                            role = Role.Button
                        }
                        .clickable(role = Role.Button, onClick = { onGoalClick(item) })
                        .padding(vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(15.dp)
                ) {
                    Icon(
                        imageVector = goalIcon(goal.iconKind),
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = goal.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 17.sp),
                        color = LagoonColors.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    LagoonProgressRing(percent = goal.progressPercent)
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

fun goalIcon(kind: GoalIconKind): ImageVector = when (kind) {
    GoalIconKind.PLANE -> Icons.Outlined.Flight
    GoalIconKind.LAPTOP -> Icons.Outlined.Laptop
    GoalIconKind.SHIELD -> Icons.Outlined.Shield
}
