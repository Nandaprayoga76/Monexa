/**
 * Layar Profil v2.0: kartu identitas, preferensi saldo/cadangan, pengingat & notifikasi opt-in,
 * kendali privasi agen (termasuk sakelar izin Cloud AI bila disediakan), simulasi defisit demo, dan keluar.
 */
package com.cashflow.app.ui.screens.profile

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    modifier: Modifier = Modifier,
    username: String = "",
    aiConsentGranted: Boolean = false,
    onToggleAiConsent: (() -> Unit)? = null,
    deficitModeActive: Boolean = false,
    onToggleDeficitMode: (() -> Unit)? = null,
    reserveSummaryLabel: String? = null
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = LagoonColors.ElevatedSurface,
            shadowElevation = 1.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ProfileAvatar(size = 60.dp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = profileName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (username.isNotBlank()) {
                        Text(
                            text = "@$username",
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (!isDemo) {
                        Text(
                            text = AppConfig.APP_NAME,
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted
                        )
                    }
                    if (isDemo) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LagoonColors.NavActivePill)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.demo_badge_label),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = LagoonColors.NavActiveIcon
                            )
                        }
                    }
                }
            }
        }

        SectionHeading("Preferensi")
        SettingsGroupCard {
            SettingRow(
                icon = Icons.Outlined.Payments,
                label = "Saldo dan cadangan",
                value = reserveSummaryLabel,
                onClick = onOpenCashSettings
            )
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            SettingRow(
                icon = Icons.Outlined.LocalOffer,
                label = "Kategori transaksi",
                onClick = onOpenCategories
            )
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            SettingRow(
                icon = Icons.Outlined.Alarm,
                label = "Pengingat harian",
                value = reminderStatusLabel,
                onClick = onOpenReminder
            )
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            SettingRow(
                icon = Icons.Outlined.NotificationsNone,
                label = stringResource(R.string.notifications_title),
                value = if (notificationCount > 0) notificationCount.toString() else null,
                onClick = onOpenNotifications
            )
        }

        SectionHeading(stringResource(R.string.profile_privacy_agent_section))
        SettingsGroupCard {
            SwitchSettingRow(
                icon = Icons.Outlined.Storage,
                iconTint = LagoonColors.Primary,
                label = stringResource(R.string.profile_use_history),
                subtitle = "Untuk perbandingan kebiasaan belanja.",
                checked = historyEnabled,
                onToggle = onToggleHistory
            )
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            SettingRow(
                icon = Icons.Outlined.CalendarToday,
                label = stringResource(R.string.profile_behavior_period),
                value = "$periodDays hari",
                onClick = onOpenPeriod
            )
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            if (onToggleAiConsent != null) {
                SwitchSettingRow(
                    icon = Icons.Outlined.VerifiedUser,
                    iconTint = LagoonColors.Primary,
                    label = stringResource(R.string.profile_ai_consent_toggle, AppConfig.APP_NAME),
                    subtitle = if (aiConsentGranted) {
                        "Aktif untuk sesi ini. Ketuk untuk mencabut."
                    } else {
                        "Minta izin sebelum setiap analisis AI."
                    },
                    checked = aiConsentGranted,
                    onToggle = onToggleAiConsent
                )
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                SettingRow(
                    icon = Icons.Outlined.Shield,
                    label = "Privasi data",
                    onClick = onOpenPrivacy
                )
            } else {
                // Fallback statis bila pemanggil belum mengaktifkan sakelar izin sesi.
                SettingRow(
                    icon = Icons.Outlined.Shield,
                    label = "Privasi data",
                    value = stringResource(R.string.profile_ai_consent_info),
                    onClick = onOpenPrivacy
                )
            }
        }

        SectionHeading("Mode Demo & Aplikasi")
        SettingsGroupCard {
            if (isDemo && onToggleDeficitMode != null) {
                SwitchSettingRow(
                    icon = Icons.Outlined.ErrorOutline,
                    iconTint = LagoonColors.DangerText,
                    label = "Simulasi Mode Defisit",
                    subtitle = "Aktifkan contoh peringatan tagihan berisiko.",
                    checked = deficitModeActive,
                    onToggle = onToggleDeficitMode
                )
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
            if (isDemo) {
                SettingRow(
                    icon = Icons.Outlined.RestartAlt,
                    iconTint = LagoonColors.DangerText,
                    label = stringResource(R.string.action_reset_f01),
                    onClick = onOpenResetDemo
                )
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
            SettingRow(
                icon = Icons.AutoMirrored.Outlined.Logout,
                iconTint = LagoonColors.Muted,
                label = stringResource(R.string.action_logout),
                onClick = onLogout
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = if (onToggleAiConsent != null) {
                "${AppConfig.APP_NAME}\n${stringResource(R.string.consent_session_note)}"
            } else {
                "${AppConfig.APP_NAME}\n${stringResource(R.string.profile_ai_consent_info)}."
            },
            style = MaterialTheme.typography.bodySmall,
            color = LagoonColors.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SectionHeading(text: String) {
    Spacer(modifier = Modifier.height(20.dp))
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = LagoonColors.Muted,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = LagoonColors.ElevatedSurface,
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun SwitchSettingRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .clickable(role = Role.Switch, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = LagoonColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        LagoonSwitch(checked = checked)
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    iconTint: Color = LagoonColors.Primary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = LagoonColors.Ink,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!value.isNullOrEmpty()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = LagoonColors.Muted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun LagoonSwitch(checked: Boolean) {
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (checked) LagoonColors.Primary else LagoonColors.SwitchOff)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = if (checked) 18.dp else 0.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}
