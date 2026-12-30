/**
 * Grafik Digital Twin 3 skenario (Canvas) terbaca tanpa warna beserta penanda defisit dan pratinjau aman.
 */
package com.cashflow.app.ui.screens.agent

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.core.model.DigitalTwinChartModel
import com.cashflow.app.core.model.RiskBadgeKind
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.theme.LagoonColors
import kotlin.math.max
import kotlin.math.min

private val HORIZON_OPTIONS = listOf(14, 30, 60, 90)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DigitalTwinChartCard(
    chart: DigitalTwinChartModel,
    horizonDays: Int,
    riskBadge: RiskBadgeKind,
    ghostOptionChart: DigitalTwinChartModel?,
    onSelectHorizon: (Int) -> Unit,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cons = chart.conservative
    val sched = chart.scheduled
    val delayed = chart.delayed
    val ghostCons = ghostOptionChart?.conservative
    val allValues = buildList {
        add(chart.reserveRp)
        cons?.points?.forEach { add(it.endBalanceRp) }
        sched?.points?.forEach { add(it.endBalanceRp) }
        delayed?.points?.forEach { add(it.endBalanceRp) }
        ghostCons?.points?.forEach { add(it.endBalanceRp) }
    }
    val rawMin = allValues.minOrNull() ?: 0L
    val rawMax = allValues.maxOrNull() ?: chart.reserveRp.coerceAtLeast(100_000L)
    val span = max(1L, rawMax - rawMin)
    val pad = max(20_000L, span / 8L)
    val minY = rawMin - pad
    val maxY = rawMax + pad
    val breachIdx = chart.firstBreachDayIndex()
    val breachBalance = cons?.firstBreachBalanceRp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LagoonColors.CardWhite)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Proyeksi 3 skenario",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LagoonColors.Ink
            )
            RiskBadgeChip(kind = riskBadge)
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HORIZON_OPTIONS.forEach { days ->
                FilterChip(
                    selected = horizonDays == days,
                    onClick = { onSelectHorizon(days) },
                    label = { Text(stringResource(R.string.horizon_option_days, days)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LagoonColors.Primary,
                        selectedLabelColor = Color.White,
                        containerColor = LagoonColors.ChipSurface,
                        labelColor = LagoonColors.Ink
                    )
                )
            }
        }

        if (breachIdx != null && breachBalance != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LagoonColors.DangerSurface)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "! H+$breachIdx · ${RupiahFormatter.format(breachBalance)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = LagoonColors.DangerText
                )
            }
        }

        if (ghostCons != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LagoonColors.NavActivePill)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = stringResource(R.string.option_preview_active),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = LagoonColors.NavActiveIcon
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LagoonColors.Background)
                .padding(horizontal = 10.dp, vertical = 14.dp)
        ) {
            val w = size.width
            val h = size.height
            val rangeY = max(1L, maxY - minY).toFloat()

            fun yOf(value: Long): Float = h - ((value - minY).toFloat() / rangeY) * h
            fun xOf(index: Int, count: Int): Float =
                if (count <= 1) 0f else (index.toFloat() / (count - 1).toFloat()) * w

            // Garis horizontal batas cadangan minimum.
            val reserveY = yOf(chart.reserveRp)
            drawLine(
                color = LagoonColors.Muted,
                start = Offset(0f, reserveY),
                end = Offset(w, reserveY),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            )

            fun drawSeries(
                values: List<Long>,
                color: Color,
                strokeDp: Float,
                dash: PathEffect? = null
            ) {
                if (values.isEmpty()) return
                val path = Path()
                values.forEachIndexed { idx, v ->
                    val pt = Offset(xOf(idx, values.size), yOf(v))
                    if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(
                        width = strokeDp.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = dash
                    )
                )
            }

            delayed?.points?.map { it.endBalanceRp }?.let { pts ->
                drawSeries(
                    values = pts,
                    color = LagoonColors.CategoryBelanja,
                    strokeDp = 2.2f,
                    dash = PathEffect.dashPathEffect(floatArrayOf(4f, 10f), 0f)
                )
            }
            sched?.points?.map { it.endBalanceRp }?.let { pts ->
                drawSeries(
                    values = pts,
                    color = LagoonColors.CategoryTransport,
                    strokeDp = 2.4f,
                    dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                )
            }
            ghostCons?.points?.map { it.endBalanceRp }?.let { pts ->
                drawSeries(
                    values = pts,
                    color = LagoonColors.Primary.copy(alpha = 0.6f),
                    strokeDp = 3.2f,
                    dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
            }
            cons?.points?.map { it.endBalanceRp }?.let { pts ->
                drawSeries(
                    values = pts,
                    color = LagoonColors.CategoryMakan,
                    strokeDp = 2.8f,
                    dash = null
                )
                if (breachIdx != null && breachIdx in pts.indices) {
                    val bx = xOf(breachIdx, pts.size)
                    val by = yOf(pts[breachIdx])
                    drawCircle(
                        color = LagoonColors.DangerText,
                        radius = 5.dp.toPx(),
                        center = Offset(bx, by)
                    )
                }
            }
        }

        Text(
            text = stringResource(
                R.string.chart_reserve_label,
                RupiahFormatter.formatDigits(chart.reserveRp)
            ),
            style = MaterialTheme.typography.labelSmall,
            color = LagoonColors.Muted
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LegendItem(label = stringResource(R.string.scenario_conservative), color = LagoonColors.CategoryMakan, pattern = LegendPattern.SOLID)
            LegendItem(label = stringResource(R.string.scenario_scheduled), color = LagoonColors.CategoryTransport, pattern = LegendPattern.DASHED)
            LegendItem(label = stringResource(R.string.scenario_delayed), color = LagoonColors.CategoryBelanja, pattern = LegendPattern.DOTTED)
        }

        Text(
            text = chart.buildAccessibleSummary(),
            style = MaterialTheme.typography.bodySmall,
            color = LagoonColors.Ink
        )

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onOpenDetails)
                .heightIn(min = 48.dp)
                .padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.action_view_details),
                style = MaterialTheme.typography.labelLarge,
                color = LagoonColors.LinkText
            )
        }
    }
}

private enum class LegendPattern { SOLID, DASHED, DOTTED }

@Composable
private fun LegendItem(label: String, color: Color, pattern: LegendPattern) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(modifier = Modifier.width(22.dp).height(6.dp)) {
            val y = size.height / 2f
            val effect = when (pattern) {
                LegendPattern.SOLID -> null
                LegendPattern.DASHED -> PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                LegendPattern.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(3f, 6f), 0f)
            }
            drawLine(
                color = color,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = effect
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LagoonColors.Ink
        )
    }
}

@Composable
fun RiskBadgeChip(kind: RiskBadgeKind, modifier: Modifier = Modifier) {
    val (labelRes, bg, fg) = when (kind) {
        RiskBadgeKind.SAFE -> Triple(R.string.badge_safe, LagoonColors.NavActivePill, LagoonColors.NavActiveIcon)
        RiskBadgeKind.WARNING -> Triple(R.string.badge_warning, LagoonColors.NoticeSurface, LagoonColors.Ink)
        RiskBadgeKind.DEFICIT -> Triple(R.string.badge_deficit, LagoonColors.DangerSurface, LagoonColors.DangerText)
        RiskBadgeKind.INSUFFICIENT_DATA -> Triple(R.string.badge_insufficient_data, LagoonColors.ChipSurface, LagoonColors.Muted)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChartDetailsBottomSheet(
    chart: DigitalTwinChartModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val consPts = chart.conservative?.points ?: emptyList()
    val schedPts = chart.scheduled?.points ?: emptyList()
    val delayedPts = chart.delayed?.points ?: emptyList()
    val rowCount = min(consPts.size, max(schedPts.size, max(delayedPts.size, consPts.size)))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LagoonColors.ElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            Text(
                text = stringResource(R.string.chart_details_title),
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(
                    R.string.chart_reserve_label,
                    RupiahFormatter.formatDigits(chart.reserveRp)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text("Hari", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = LagoonColors.Muted, modifier = Modifier.weight(0.7f))
                Text("Konservatif", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = LagoonColors.Muted, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
                Text("Terjadwal", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = LagoonColors.Muted, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
                Text("Tertunda", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = LagoonColors.Muted, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
            }
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            for (i in 0 until rowCount) {
                val c = consPts.getOrNull(i)
                val s = schedPts.getOrNull(i)
                val d = delayedPts.getOrNull(i)
                val dayTag = c?.let { DateFormatter.formatShortDayLabel(chart.today, it.date) } ?: "H+$i"
                val isBreach = c?.belowReserve == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isBreach) LagoonColors.DangerSurface else Color.Transparent)
                        .padding(vertical = 8.dp, horizontal = 2.dp)
                ) {
                    Text(dayTag, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = if (isBreach) LagoonColors.DangerText else LagoonColors.Ink, modifier = Modifier.weight(0.7f))
                    Text(c?.let { RupiahFormatter.format(it.endBalanceRp) } ?: "—", style = MaterialTheme.typography.bodySmall, color = if (isBreach) LagoonColors.DangerText else LagoonColors.Ink, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
                    Text(s?.let { RupiahFormatter.format(it.endBalanceRp) } ?: "—", style = MaterialTheme.typography.bodySmall, color = LagoonColors.Ink, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
                    Text(d?.let { RupiahFormatter.format(it.endBalanceRp) } ?: "—", style = MaterialTheme.typography.bodySmall, color = LagoonColors.Ink, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            LagoonPrimaryButton(text = stringResource(R.string.action_close), onClick = onDismiss)
        }
    }
}
