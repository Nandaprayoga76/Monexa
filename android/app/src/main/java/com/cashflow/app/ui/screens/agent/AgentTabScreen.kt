/**
 * Tab Agen bergaya Lagoon: gelembung pertanyaan, jawaban utama, aksi cepat, dan kolom composer.
 */
package com.cashflow.app.ui.screens.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.RupiahFormatter
import com.cashflow.app.ui.components.AppWaveLogo
import com.cashflow.app.ui.theme.LagoonColors

@Composable
fun AgentTabScreen(
    userQuestion: String,
    headlineAmountRp: Long,
    summaryText: String,
    composerText: String,
    onComposerTextChange: (String) -> Unit,
    onSendQuestion: () -> Unit,
    onOpenSuggestions: () -> Unit,
    onOpenPurchaseCheck: () -> Unit,
    onOpenTransactionForm: () -> Unit,
    modifier: Modifier = Modifier,
    topContent: @Composable (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp)
        ) {
            if (topContent != null) {
                topContent()
                Spacer(modifier = Modifier.height(18.dp))
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .widthIn(max = 310.dp)
                        .clip(
                            RoundedCornerShape(
                                topStart = 23.dp,
                                topEnd = 23.dp,
                                bottomStart = 23.dp,
                                bottomEnd = 5.dp
                            )
                        )
                        .background(LagoonColors.UserBubble)
                        .padding(horizontal = 17.dp, vertical = 13.dp)
                ) {
                    Text(
                        text = userQuestion,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LagoonColors.Ink
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppWaveLogo(color = LagoonColors.Primary, width = 32.dp)
                Text(
                    text = AppConfig.APP_NAME,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = LagoonColors.Ink
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = RupiahFormatter.format(headlineAmountRp),
                style = MaterialTheme.typography.displaySmall,
                color = LagoonColors.Ink
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodyLarge,
                color = LagoonColors.Ink,
                modifier = Modifier.widthIn(max = 330.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onOpenSuggestions)
                    .heightIn(min = 48.dp)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Lihat 3 saran",
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.LinkText
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = LagoonColors.LinkText,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onOpenPurchaseCheck)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ShoppingBag,
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Cek belanja",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .width(1.dp)
                        .height(19.dp)
                        .background(LagoonColors.QuickDivider)
                )

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onOpenTransactionForm)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Catat uang",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(LagoonColors.CardWhite)
                    .border(1.dp, LagoonColors.ComposerBorder, RoundedCornerShape(30.dp))
                    .padding(start = 18.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (composerText.isEmpty()) {
                        Text(
                            text = "Tanya ${AppConfig.APP_NAME}…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = LagoonColors.Placeholder
                        )
                    }
                    BasicTextField(
                        value = composerText,
                        onValueChange = onComposerTextChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = LagoonColors.Ink),
                        cursorBrush = SolidColor(LagoonColors.Primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSendQuestion() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Tanya ${AppConfig.APP_NAME}" }
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(LagoonColors.Primary)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Kirim pertanyaan",
                            onClick = onSendQuestion
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Kirim",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
