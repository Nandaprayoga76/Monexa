/**
 * Bottom Sheet Gerbang Persetujuan sesi/opt-in (INV-07): tepat 2 tombol (Izinkan atau Batal).
 */
package com.cashflow.app.ui.screens.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.theme.LagoonColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsentGateSheet(
    allowEnabled: Boolean = true,
    onAllow: () -> Unit,
    onCancel: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = sheetState,
        containerColor = LagoonColors.ElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.consent_title, AppConfig.CLOUD_AI_LABEL),
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )
            Text(
                text = stringResource(R.string.consent_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = LagoonColors.Ink
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LagoonColors.NoticeSurface)
                    .padding(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.consent_shared_body),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Ink
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LagoonColors.ChipSurface)
                    .padding(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.consent_excluded_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = LagoonColors.Ink
                )
            }

            Text(
                text = stringResource(R.string.consent_session_note),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = LagoonColors.Muted
            )

            Text(
                text = stringResource(R.string.consent_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted
            )

            Spacer(modifier = Modifier.height(6.dp))
            LagoonPrimaryButton(
                text = stringResource(R.string.action_allow_monexa_ai, AppConfig.APP_NAME),
                enabled = allowEnabled,
                onClick = onAllow
            )
            LagoonSecondaryButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel
            )
        }
    }
}
