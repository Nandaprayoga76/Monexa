/**
 * Kerangka UI Layar 3: Eksekusi Glass-Box dan Grafik Digital Twin (Hari 6).
 */
package com.cashflow.app.ui.screens.execution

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

@Composable
fun ExecutionScreen(
    viewModel: ExecutionViewModel,
    onNavigateBack: () -> Unit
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
                text = "Eksekusi Glass-Box",
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = "Run ID: ${uiState.runId}",
                style = MaterialTheme.typography.bodyMedium
            )
            Button(onClick = onNavigateBack) {
                Text("Kembali")
            }
        }
    }
}
