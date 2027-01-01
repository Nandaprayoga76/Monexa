/**
 * Bilah navigasi bawah 5 tab (Dasbor, Catatan, Target, Academy, Kalender) bergaya Lagoon v2.0.
 */
package com.cashflow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.ui.theme.LagoonColors

enum class LagoonTab(val label: String) {
    DASHBOARD("Dasbor"),
    NOTES("Catatan"),
    GOALS("Target"),
    ACADEMY("Academy"),
    CALENDAR("Kalender")
}

@Composable
fun LagoonBottomBar(
    selectedTab: LagoonTab,
    onSelectTab: (LagoonTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(LagoonColors.ElevatedSurface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LagoonTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val contentColor = if (isSelected) LagoonColors.NavActiveIcon else LagoonColors.NavInactive
                val labelColor = if (isSelected) LagoonColors.NavActiveText else LagoonColors.NavInactive

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .semantics { selected = isSelected }
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelectTab(tab) }
                        )
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(55.dp)
                            .height(31.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (isSelected) LagoonColors.NavActivePill else LagoonColors.ElevatedSurface
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val icon = when (tab) {
                            LagoonTab.DASHBOARD -> Icons.Outlined.GridView
                            LagoonTab.NOTES -> Icons.AutoMirrored.Outlined.ReceiptLong
                            LagoonTab.GOALS -> Icons.Outlined.TrackChanges
                            LagoonTab.ACADEMY -> Icons.AutoMirrored.Outlined.MenuBook
                            LagoonTab.CALENDAR -> Icons.Outlined.CalendarMonth
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
