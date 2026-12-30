/**
 * Kerangka UI Layar 2: Agent Workspace (implementasi penuh dijadwalkan pada Hari 5).
 */
package com.cashflow.app.ui.screens.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.RupiahFormatter

@Composable
fun WorkspaceScreen(
    viewModel: WorkspaceViewModel,
    onOpenExecution: (String) -> Unit,
    onOpenLedger: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "${AppConfig.APP_NAME} Workspace",
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = "Saldo aktual: ${RupiahFormatter.format(uiState.actualBalanceRp)}",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = "Cadangan minimum: ${RupiahFormatter.format(uiState.reserveRp)}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Versi state: v${uiState.version}",
                style = MaterialTheme.typography.bodySmall
            )

            uiState.pendingRunId?.let { runId ->
                Button(onClick = { onOpenExecution(runId) }) {
                    Text("Lihat Eksekusi Aktif")
                }
            }

            Button(onClick = onOpenLedger) {
                Text("Buka Buku Besar & Agenda")
            }

            uiState.errorMessage?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
