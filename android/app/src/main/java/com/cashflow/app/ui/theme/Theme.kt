/**
 * Tema Material 3 Lagoon (mode terang tunggal sesuai prototipe antarmuka).
 */
package com.cashflow.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LagoonColorScheme = lightColorScheme(
    primary = LagoonColors.Primary,
    onPrimary = Color.White,
    primaryContainer = LagoonColors.NavActivePill,
    onPrimaryContainer = LagoonColors.NavActiveIcon,
    secondary = LagoonColors.SecondaryText,
    onSecondary = Color.White,
    secondaryContainer = LagoonColors.SecondarySurface,
    onSecondaryContainer = LagoonColors.SecondaryText,
    error = LagoonColors.DangerText,
    onError = Color.White,
    errorContainer = LagoonColors.DangerSurface,
    onErrorContainer = LagoonColors.DangerText,
    background = LagoonColors.Background,
    onBackground = LagoonColors.Ink,
    surface = LagoonColors.ElevatedSurface,
    onSurface = LagoonColors.Ink,
    surfaceVariant = LagoonColors.InputSurface,
    onSurfaceVariant = LagoonColors.Muted,
    outline = LagoonColors.Line,
    outlineVariant = LagoonColors.ComposerBorder
)

@Composable
fun CashflowTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LagoonColorScheme,
        typography = AppTypography,
        content = content
    )
}
