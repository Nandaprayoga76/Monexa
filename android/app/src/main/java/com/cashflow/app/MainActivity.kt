/**
 * Activity utama yang menampilkan shell pratinjau antarmuka Lagoon 5 tab.
 */
package com.cashflow.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.cashflow.app.ui.shell.LagoonAppShell
import com.cashflow.app.ui.theme.CashflowTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            CashflowTheme {
                LagoonAppShell()
            }
        }
    }
}
