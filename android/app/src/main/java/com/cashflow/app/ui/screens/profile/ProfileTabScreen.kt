/**
 * Tab Profil (P01): identitas, preferensi, pengingat & notifikasi opt-in, privasi agen statis, dan keluar.
 */
package com.cashflow.app.ui.screens.profile

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.ui.components.ProfileAvatar
import com.cashflow.app.ui.theme.LagoonColors

@Composable
fun ProfileTabScreen(
    profileName: String,
    isDemo: Boolean,
    reminderStatusLabel: String,
    notificationCount: Int,
    historyEnabled: Boolean,
    periodDays: Int,
    scrollState: ScrollState = rememberScrollState(),
    onOpenCashSettings: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenReminder: () -> Unit,
    onOpenNotifications: () -> Unit,
    onToggleHistory: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenResetDemo: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 22.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(17.dp)
        ) {
            ProfileAvatar(size = 74.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profileName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isDemo) {
                        stringResource(R.string.demo_badge_label)
                    } else {
                        AppConfig.APP_NAME
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Muted
                )
            }
        }
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

        SectionHeading("Preferensi")
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
        SettingRow(Icons.Outlined.Payments, "Saldo dan cadangan", onClick = onOpenCashSettings)
        SettingRow(Icons.Outlined.LocalOffer, "Kategori transaksi", onClick = onOpenCategories)
        SettingRow(
            icon = Icons.Outlined.Alarm,
            label = "Pengingat harian",
            value = reminderStatusLabel,
            onClick = onOpenReminder
        )
        SettingRow(
            icon = Icons.Outlined.NotificationsNone,
            label = stringResource(R.string.notifications_title),
            value = if (notificationCount > 0) notificationCount.toString() else null,
            onClick = onOpenNotifications
        )

        SectionHeading("Privasi Agen")
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp)
                .semantics {
                    toggleableState = if (historyEnabled) ToggleableState.On else ToggleableState.Off
                }
                .clickable(role = Role.Switch, onClick = onToggleHistory)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Storage,
                contentDescription = null,
                tint = LagoonColors.Ink,
                modifier = Modifier.size(23.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Gunakan riwayat",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "Untuk perbandingan kebiasaan belanja.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Muted
                )
            }
            LagoonSwitch(checked = historyEnabled)
        }
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
        SettingRow(
            icon = Icons.Outlined.CalendarToday,
            label = "Periode acuan",
            value = "$periodDays hari",
            onClick = onOpenPeriod
        )
        // Pernyataan statis tanpa sakelar agar izin AI per-eksekusi tidak pernah dapat dimatikan.
        SettingRow(
            icon = Icons.Outlined.Shield,
            label = "Privasi data",
            value = stringResource(R.string.profile_ai_consent_info),
            onClick = onOpenPrivacy
        )

        SectionHeading("Aplikasi")
        HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
        if (isDemo) {
            SettingRow(
                Icons.Outlined.RestartAlt,
                stringResource(R.string.action_reset_f01),
                onClick = onOpenResetDemo
            )
        }
        SettingRow(
            icon = Icons.AutoMirrored.Outlined.Logout,
            label = stringResource(R.string.action_logout),
            onClick = onLogout
        )

        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = "${AppConfig.APP_NAME}\n${stringResource(R.string.profile_ai_consent_info)}.",
            style = MaterialTheme.typography.bodySmall,
            color = LagoonColors.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun SectionHeading(text: String) {
    Spacer(modifier = Modifier.height(25.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = LagoonColors.Ink
    )
    Spacer(modifier = Modifier.height(12.dp))
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = LagoonColors.Ink,
            modifier = Modifier.size(23.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = LagoonColors.Ink,
            modifier = Modifier.weight(1f)
        )
        if (!value.isNullOrEmpty()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = LagoonColors.Muted,
            modifier = Modifier.size(20.dp)
        )
    }
    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
}

@Composable
private fun LagoonSwitch(checked: Boolean) {
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(25.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (checked) LagoonColors.Primary else LagoonColors.SwitchOff)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = if (checked) 19.dp else 0.dp)
                .size(19.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}
