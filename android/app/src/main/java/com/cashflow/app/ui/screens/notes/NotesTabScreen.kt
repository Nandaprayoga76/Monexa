/**
 * Tab Catatan bergaya Lagoon: navigasi tanggal, total harian, bar kategori, dan daftar transaksi.
 */
package com.cashflow.app.ui.screens.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.ui.preview.LagoonSampleData
import com.cashflow.app.ui.preview.PreviewCategory
import com.cashflow.app.ui.preview.PreviewTransaction
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesTabScreen(
    selectedDate: LocalDate,
    allTransactionsForDate: List<PreviewTransaction>,
    selectedFilter: PreviewCategory?,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onToggleCategoryFilter: (PreviewCategory) -> Unit,
    onClearFilter: () -> Unit,
    onOpenFilterSheet: () -> Unit,
    onTransactionClick: (PreviewTransaction) -> Unit,
    onAddTransactionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalRp = allTransactionsForDate.sumOf { it.amountRp }
    val filteredList = if (selectedFilter == null) {
        allTransactionsForDate
    } else {
        allTransactionsForDate.filter { it.category == selectedFilter }
    }
    val categoryTotals = allTransactionsForDate
        .groupBy { it.category }
        .mapValues { (_, list) -> list.sumOf { it.amountRp } }
        .entries
        .sortedByDescending { it.value }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 8.dp)
    ) {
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
                IconButton(
                    onClick = onPreviousDay,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = "Hari sebelumnya",
                        tint = LagoonColors.Ink
                    )
                }
                IconButton(
                    onClick = onNextDay,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Hari berikutnya",
                        tint = LagoonColors.Ink
                    )
                }
            }
        }

        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = "Total pengeluaran",
            style = MaterialTheme.typography.bodyMedium,
            color = LagoonColors.Muted
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = RupiahFormatter.format(totalRp),
            style = MaterialTheme.typography.displaySmall,
            color = LagoonColors.Ink
        )

        if (totalRp > 0L) {
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(19.dp)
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

            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                categoryTotals.forEach { (category, amount) ->
                    val pct = ((amount.toDouble() / totalRp.toDouble()) * 100.0).roundToInt()
                    val isSelected = selectedFilter == category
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
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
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

        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = buildString {
                    append("${filteredList.size} transaksi")
                    if (selectedFilter != null) append(" · ${selectedFilter.label}")
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink
            )
            IconButton(
                onClick = onOpenFilterSheet,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Filter transaksi",
                    tint = LagoonColors.Ink
                )
            }
        }
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

        if (selectedFilter != null) {
            Text(
                text = "Tampilkan semua",
                style = MaterialTheme.typography.labelLarge,
                color = LagoonColors.LinkText,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onClearFilter)
                    .padding(vertical = 12.dp)
            )
        }

        if (filteredList.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp, horizontal = 12.dp),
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
                    text = "Belum ada transaksi pada tanggal ini.",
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
        } else {
            filteredList.forEach { tx ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .clickable(role = Role.Button, onClick = { onTransactionClick(tx) })
                        .padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(15.dp)
                ) {
                    Icon(
                        imageVector = transactionIcon(tx),
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(25.dp)
                    )
                    Text(
                        text = tx.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = LagoonColors.Ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = (if (tx.isIncome) "+" else "") + RupiahFormatter.format(tx.amountRp),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (tx.isIncome) LagoonColors.Primary else LagoonColors.Ink
                    )
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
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
