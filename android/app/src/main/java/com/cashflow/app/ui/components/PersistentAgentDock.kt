/**
 * Bilah komposer Agen persisten di atas navigasi bawah lintas 5 tab dengan konteks Cloud AI.
 */
package com.cashflow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.ui.theme.LagoonColors

private const val MAX_COMPOSER_CHARS = 300
private const val MAX_COMPOSER_LINES = 3

@Composable
fun PersistentAgentDock(
    composerText: String,
    onComposerTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenAgent: () -> Unit,
    onAiStatusClick: () -> Unit,
    modifier: Modifier = Modifier,
    hasAlert: Boolean = false,
    enabled: Boolean = true,
    isRunning: Boolean = false
) {
    val hasText = composerText.isNotBlank()
    val inputEnabled = enabled && !isRunning
    val submitEnabled = enabled && (!hasText || !isRunning)
    val placeholderText = if (isRunning) {
        "Sedang menganalisis…"
    } else {
        stringResource(R.string.agent_input_hint, AppConfig.APP_NAME)
    }
    val actionLabel = if (hasText && !isRunning) {
        stringResource(R.string.action_send)
    } else {
        stringResource(R.string.dock_open_agent)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        LagoonColors.Background.copy(alpha = 0f),
                        LagoonColors.Background.copy(alpha = 0.92f),
                        LagoonColors.Background
                    )
                )
            )
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(LagoonColors.Line)
                .border(
                    width = 1.dp,
                    color = LagoonColors.ComposerBorder,
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BasicTextField(
                value = composerText,
                onValueChange = { next ->
                    if (next.length <= MAX_COMPOSER_CHARS) {
                        onComposerTextChange(next)
                    }
                },
                enabled = inputEnabled,
                maxLines = MAX_COMPOSER_LINES,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = LagoonColors.Ink),
                cursorBrush = SolidColor(LagoonColors.Primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputEnabled && hasText) onSubmit()
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 24.dp)
                    .padding(end = 8.dp)
                    .semantics { contentDescription = placeholderText },
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (composerText.isEmpty()) {
                            Text(
                                text = placeholderText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = LagoonColors.Placeholder,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClick = onAiStatusClick
                        )
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = AppConfig.CLOUD_AI_LABEL,
                        style = MaterialTheme.typography.labelMedium,
                        color = LagoonColors.Ink.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = LagoonColors.Muted,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (submitEnabled) LagoonColors.Primary else LagoonColors.ChipSurface)
                        .clickable(
                            enabled = submitEnabled,
                            role = Role.Button,
                            onClickLabel = actionLabel,
                            onClick = {
                                if (hasText && !isRunning) onSubmit() else onOpenAgent()
                            }
                        )
                        .semantics { contentDescription = actionLabel },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (hasText && !isRunning) {
                            Icons.AutoMirrored.Outlined.Send
                        } else {
                            Icons.AutoMirrored.Outlined.Chat
                        },
                        contentDescription = null,
                        tint = if (submitEnabled) Color.White else LagoonColors.Muted,
                        modifier = Modifier.size(20.dp)
                    )
                    if (!hasText && hasAlert && submitEnabled) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-9).dp, y = 9.dp)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(LagoonColors.DangerSurface)
                                .border(1.5.dp, LagoonColors.Primary, CircleShape)
                        )
                    }
                }
            }
        }
    }
}
