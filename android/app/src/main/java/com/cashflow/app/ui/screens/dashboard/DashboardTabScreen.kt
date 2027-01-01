/**
 * Layar tab Dasbor Lagoon V2: saldo aktual, KPI tagihan/target, banner defisit, dan 3 transaksi terbaru.
 */
package com.cashflow.app.ui.screens.dashboard

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.ui.components.LagoonProgressTrack
import com.cashflow.app.ui.theme.LagoonColors

private const val MAX_RECENT_TRANSACTIONS = 3
private const val MINUS_SIGN = "−"

data class DashboardBillKpi(
    val eventId: String,
    val title: String,
    val amountRp: Long,
    val dueDateIso: String
)

data class DashboardGoalKpi(
    val goalId: String,
    val title: String,
    val savedRp: Long,
    val targetRp: Long,
    val progressPercent: Int
)

data class DashboardRecentTx(
    val txId: String,
    val title: String,
    val category: String,
    val dateLabel: String,
    val amountRp: Long,
    val isIncome: Boolean
)

private data class CategoryBadgeVisual(
    val color: Color,
    val icon: ImageVector
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardTabScreen(
    wibDateLabel: String,
    actualBalanceRp: Long,
    safeToSpendRp: Long,
    netCashflowRp: Long,
    showDeficitBanner: Boolean,
    alertMessage: String,
    nextBill: DashboardBillKpi?,
    topGoal: DashboardGoalKpi?,
    recentTransactions: List<DashboardRecentTx>,
    onDeficitAction: () -> Unit,
    onDismissDeficit: () -> Unit,
    onBalanceClick: () -> Unit,
    onBillsClick: () -> Unit,
    onGoalsClick: () -> Unit,
    onSeeAllTransactions: () -> Unit,
    onTransactionClick: (DashboardRecentTx) -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState()
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (showDeficitBanner) {
            DeficitAlertBanner(
                message = alertMessage.ifBlank { stringResource(R.string.dashboard_deficit_banner) },
                onActionClick = onDeficitAction,
                onDismissClick = onDismissDeficit
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .clickable(role = Role.Button, onClick = onBalanceClick),
            shape = RoundedCornerShape(20.dp),
            color = LagoonColors.ElevatedSurface,
            shadowElevation = 1.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Text(
                    text = "${stringResource(R.string.dashboard_balance_label)} • $wibDateLabel",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = RupiahFormatter.format(actualBalanceRp),
                    style = MaterialTheme.typography.headlineLarge,
                    color = LagoonColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.dashboard_safe_to_spend),
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = RupiahFormatter.format(safeToSpendRp),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (safeToSpendRp > 0L) LagoonColors.HeroMid else LagoonColors.DangerText
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_net_cashflow),
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted,
                            textAlign = TextAlign.End
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = formatSignedNet(netCashflowRp),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = when {
                                netCashflowRp > 0L -> LagoonColors.Primary
                                netCashflowRp < 0L -> LagoonColors.DangerText
                                else -> LagoonColors.Ink
                            },
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BillKpiCard(
                bill = nextBill,
                onClick = onBillsClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            GoalKpiCard(
                goal = topGoal,
                onClick = onGoalsClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.dashboard_recent_title),
                style = MaterialTheme.typography.titleMedium,
                color = LagoonColors.Ink,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onSeeAllTransactions)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.dashboard_see_all),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = LagoonColors.LinkText
                )
            }
        }

        val visibleRecent = recentTransactions.take(MAX_RECENT_TRANSACTIONS)
        if (visibleRecent.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LagoonColors.ElevatedSurface)
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.dashboard_recent_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Muted
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleRecent.forEach { tx ->
                    RecentTransactionRow(
                        tx = tx,
                        onClick = { onTransactionClick(tx) }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeficitAlertBanner(
    message: String,
    onActionClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LagoonColors.DangerSurface)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = stringResource(R.string.watchdog_title),
                tint = LagoonColors.DangerText,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.DangerText,
                modifier = Modifier.weight(1f)
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onDismissClick)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.action_later),
                    style = MaterialTheme.typography.labelMedium,
                    color = LagoonColors.Muted
                )
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onActionClick)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.dashboard_see_detail),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = LagoonColors.Ink
                )
            }
        }
    }
}

@Composable
private fun BillKpiCard(
    bill: DashboardBillKpi?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 140.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = LagoonColors.ElevatedSurface,
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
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
                    text = stringResource(R.string.dashboard_kpi_bill_title),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = LagoonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (bill != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = RupiahFormatter.format(bill.amountRp),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.DangerText
                    )
                    Text(
                        text = "${stringResource(R.string.dashboard_kpi_due_prefix)} ${DateFormatter.formatDisplay(bill.dueDateIso)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                }
                Text(
                    text = bill.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = stringResource(R.string.dashboard_kpi_no_bill),
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Muted
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun GoalKpiCard(
    goal: DashboardGoalKpi?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 140.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = LagoonColors.ElevatedSurface,
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.TrackChanges,
                    contentDescription = null,
                    tint = LagoonColors.Primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.dashboard_kpi_goal_title),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = LagoonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (goal != null) {
                val fraction = if (goal.targetRp > 0L) {
                    (goal.savedRp.toFloat() / goal.targetRp.toFloat()).coerceIn(0f, 1f)
                } else {
                    (goal.progressPercent / 100f).coerceIn(0f, 1f)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = RupiahFormatter.format(goal.savedRp),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Primary
                    )
                    Text(
                        text = stringResource(
                            R.string.dashboard_kpi_goal_of,
                            RupiahFormatter.format(goal.targetRp)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                }
                LagoonProgressTrack(
                    progressFraction = fraction,
                    height = 8.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = goal.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = stringResource(R.string.dashboard_kpi_no_goal),
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Muted
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun RecentTransactionRow(
    tx: DashboardRecentTx,
    onClick: () -> Unit
) {
    val badge = resolveCategoryVisual(category = tx.category, isIncome = tx.isIncome)
    val signedAmount = if (tx.isIncome) {
        "+${RupiahFormatter.format(tx.amountRp)}"
    } else {
        "$MINUS_SIGN${RupiahFormatter.format(tx.amountRp)}"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(badge.color),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = badge.icon,
                contentDescription = null,
                tint = Color.White,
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
            Text(
                text = "${tx.category} • ${tx.dateLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = signedAmount,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = if (tx.isIncome) LagoonColors.Primary else LagoonColors.DangerText
        )
    }
}

private fun formatSignedNet(netRp: Long): String = when {
    netRp > 0L -> "+${RupiahFormatter.format(netRp)}"
    netRp < 0L -> RupiahFormatter.format(netRp)
    else -> RupiahFormatter.format(0L)
}

private fun resolveCategoryVisual(category: String, isIncome: Boolean): CategoryBadgeVisual {
    if (isIncome) return CategoryBadgeVisual(LagoonColors.CategoryIncome, Icons.Outlined.Payments)
    return when (category.trim().lowercase()) {
        "makan", "makanan", "minuman", "kopi" -> CategoryBadgeVisual(LagoonColors.CategoryMakan, Icons.Outlined.Restaurant)
        "transport", "transportasi", "bensin" -> CategoryBadgeVisual(LagoonColors.CategoryTransport, Icons.Outlined.TwoWheeler)
        "belanja" -> CategoryBadgeVisual(LagoonColors.CategoryBelanja, Icons.Outlined.ShoppingBag)
        "tagihan", "sewa", "listrik", "internet" -> CategoryBadgeVisual(LagoonColors.CategoryTagihan, Icons.AutoMirrored.Outlined.ReceiptLong)
        "hiburan" -> CategoryBadgeVisual(LagoonColors.CategoryHiburan, Icons.Outlined.Movie)
        "pendidikan", "ukt", "buku" -> CategoryBadgeVisual(LagoonColors.CategoryPendidikan, Icons.Outlined.School)
        "kesehatan" -> CategoryBadgeVisual(LagoonColors.CategoryKesehatan, Icons.Outlined.FavoriteBorder)
        "tabungan" -> CategoryBadgeVisual(LagoonColors.Primary, Icons.Outlined.Savings)
        else -> CategoryBadgeVisual(LagoonColors.CategoryLainnya, Icons.AutoMirrored.Outlined.ReceiptLong)
    }
}
