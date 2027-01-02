/**
 * Tab Target Tabungan v2.0: kartu hero dan daftar target menampilkan persentase,
 * nominal terkumpul dari target, status penundaan, serta aksi cepat tambah tabungan.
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.unit.sp
import com.cashflow.app.R
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonProgressTrack
import com.cashflow.app.ui.preview.GoalIconKind
import com.cashflow.app.ui.preview.PreviewGoal
import com.cashflow.app.ui.theme.LagoonColors

data class LiveGoalItem(
    val backendId: String,
    val priority: Int,
    val isRealized: Boolean,
    val preview: PreviewGoal,
    val isDeferred: Boolean = false,
    val deferredUntil: String? = null,
    val iconKey: String = "target"
)

@Composable
fun GoalsTabScreen(
    goals: List<LiveGoalItem>,
    scrollState: ScrollState = rememberScrollState(),
    rowFocusRequesters: Map<String, FocusRequester> = emptyMap(),
    onGoalClick: (LiveGoalItem) -> Unit,
    onAddGoalClick: () -> Unit,
    modifier: Modifier = Modifier,
    onContributeGoalClick: ((LiveGoalItem) -> Unit)? = null
) {
    val context = LocalContext.current
    val primaryItem = goals.firstOrNull()
    val otherItems = if (goals.size > 1) goals.drop(1) else emptyList()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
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
                    imageVector = Icons.Outlined.TrackChanges,
                    contentDescription = null,
                    tint = LagoonColors.Muted,
                    modifier = Modifier.size(40.dp)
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
            val canContribute = onContributeGoalClick != null &&
                !primaryItem.isRealized &&
                primaryGoal.savedRp < primaryGoal.targetRp
            val a11yLabel = context.getString(
                R.string.a11y_goal_row_v2,
                primaryGoal.title,
                primaryGoal.progressPercent,
                RupiahFormatter.formatDigits(primaryGoal.savedRp),
                RupiahFormatter.formatDigits(primaryGoal.targetRp)
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
                shape = RoundedCornerShape(20.dp),
                color = LagoonColors.ElevatedSurface,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Area header dan progres menggunakan TalkBack AC-03 dengan nominal tersimpan/target.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusable()
                            .clearAndSetSemantics {
                                contentDescription = a11yLabel
                                role = Role.Button
                            }
                            .clickable(role = Role.Button, onClick = { onGoalClick(primaryItem) })
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            LagoonColors.HeroStart,
                                            LagoonColors.HeroMid,
                                            LagoonColors.HeroEnd
                                        )
                                    )
                                )
                                .padding(horizontal = 20.dp, vertical = 18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp)
                                ) {
                                    Text(
                                        text = primaryGoal.title,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.2f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = buildString {
                                                append("Tenggat ${primaryGoal.dueMonthLabel}")
                                                if (primaryItem.isDeferred) append(" · Ditunda")
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = "${primaryGoal.progressPercent}%",
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontSize = 32.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color.White
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = if (canContribute) 12.dp else 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Terkumpul",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LagoonColors.Muted
                                    )
                                    Text(
                                        text = RupiahFormatter.format(primaryGoal.savedRp),
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = LagoonColors.Primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Target",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LagoonColors.Muted
                                    )
                                    Text(
                                        text = RupiahFormatter.format(primaryGoal.targetRp),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = LagoonColors.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = buildString {
                                    append("${RupiahFormatter.format(primaryGoal.savedRp)} dari ${RupiahFormatter.format(primaryGoal.targetRp)}")
                                    if (primaryItem.isDeferred) append(" · Ditunda")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = LagoonColors.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            LagoonProgressTrack(
                                progressFraction = primaryGoal.progressPercent / 100f,
                                height = 9.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (canContribute) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onContributeGoalClick?.invoke(primaryItem) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LagoonColors.Primary,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Tambah",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            Button(
                                onClick = { onGoalClick(primaryItem) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LagoonColors.NavActivePill,
                                    contentColor = LagoonColors.LinkText
                                ),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = "Lihat detail",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }

        if (otherItems.isNotEmpty()) {
            Text(
                text = "Target lainnya",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink,
                modifier = Modifier.padding(top = 4.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                otherItems.forEach { item ->
                    val goal = item.preview
                    val requester = rowFocusRequesters[item.backendId]
                    val a11yLabel = context.getString(
                        R.string.a11y_goal_row_v2,
                        goal.title,
                        goal.progressPercent,
                        RupiahFormatter.formatDigits(goal.savedRp),
                        RupiahFormatter.formatDigits(goal.targetRp)
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                            .focusable()
                            .clearAndSetSemantics {
                                contentDescription = a11yLabel
                                role = Role.Button
                            }
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(role = Role.Button, onClick = { onGoalClick(item) }),
                        shape = RoundedCornerShape(20.dp),
                        color = LagoonColors.ElevatedSurface,
                        shadowElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 76.dp)
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LagoonColors.NavActivePill),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = resolveGoalItemIcon(item),
                                    contentDescription = null,
                                    tint = LagoonColors.Primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = goal.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = LagoonColors.Ink,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${goal.progressPercent}%",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = LagoonColors.Primary
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append("${RupiahFormatter.format(goal.savedRp)} dari ${RupiahFormatter.format(goal.targetRp)}")
                                        if (item.isDeferred) append(" · Ditunda")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LagoonColors.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LagoonProgressTrack(
                                    progressFraction = goal.progressPercent / 100f,
                                    height = 6.dp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

private fun resolveGoalItemIcon(item: LiveGoalItem): ImageVector {
    val normalizedKey = item.iconKey.trim().lowercase()
    return if (normalizedKey.isNotEmpty() && normalizedKey != "target") {
        goalIconByKey(normalizedKey)
    } else {
        goalIcon(item.preview.iconKind)
    }
}

fun goalIcon(kind: GoalIconKind): ImageVector = when (kind) {
    GoalIconKind.PLANE -> Icons.Outlined.Flight
    GoalIconKind.LAPTOP -> Icons.Outlined.Laptop
    GoalIconKind.SHIELD -> Icons.Outlined.Shield
}

fun goalIconByKey(key: String): ImageVector = when (key.trim().lowercase()) {
    "plane", "travel", "liburan" -> Icons.Outlined.Flight
    "laptop", "device", "gadget" -> Icons.Outlined.Laptop
    "shield", "emergency", "darurat" -> Icons.Outlined.Shield
    "camera", "kamera" -> Icons.Outlined.PhotoCamera
    "bag", "tas", "shopping", "belanja" -> Icons.Outlined.ShoppingBag
    "target" -> Icons.Outlined.TrackChanges
    else -> Icons.Outlined.TrackChanges
}
