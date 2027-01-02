/**
 * Activity utama yang mengelola Splash cek sesi, Sambutan/Masuk/Daftar, dan Shell 5 tab live.
 */
package com.cashflow.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.notifications.EXTRA_TARGET_TAB
import com.cashflow.app.core.notifications.TARGET_TAB_NOTES
import com.cashflow.app.ui.components.AppWaveLogo
import com.cashflow.app.ui.components.LagoonTab
import com.cashflow.app.ui.screens.login.LoginScreen
import com.cashflow.app.ui.screens.login.LoginViewModel
import com.cashflow.app.ui.session.AppSessionViewModel
import com.cashflow.app.ui.session.SessionStage
import com.cashflow.app.ui.shell.LagoonAppShell
import com.cashflow.app.ui.theme.CashflowTheme
import com.cashflow.app.ui.theme.LagoonColors

class MainActivity : ComponentActivity() {
    private val pendingNotificationTab = mutableStateOf<LagoonTab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureTargetTab(intent)

        val appContainer = (application as CashflowApplication).container
        setContent {
            CashflowTheme {
                CashflowAppRoot(
                    appContainer = appContainer,
                    notificationTab = pendingNotificationTab.value,
                    onConsumeNotificationTab = { pendingNotificationTab.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureTargetTab(intent)
    }

    private fun captureTargetTab(intent: Intent?) {
        val target = intent?.getStringExtra(EXTRA_TARGET_TAB) ?: return
        pendingNotificationTab.value = if (target == TARGET_TAB_NOTES) {
            LagoonTab.NOTES
        } else {
            LagoonTab.DASHBOARD
        }
    }
}

@Composable
private fun CashflowAppRoot(
    appContainer: AppContainer,
    notificationTab: LagoonTab?,
    onConsumeNotificationTab: () -> Unit
) {
    val sessionViewModel: AppSessionViewModel = viewModel(
        factory = AppSessionViewModel.provideFactory(
            authRepository = appContainer.authRepository,
            cashflowRepository = appContainer.cashflowRepository
        )
    )
    val stage by sessionViewModel.stage.collectAsStateWithLifecycle()

    when (val current = stage) {
        SessionStage.Checking -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LagoonColors.Background),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AppWaveLogo(color = LagoonColors.Primary, width = 64.dp)
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = AppConfig.APP_NAME,
                    style = MaterialTheme.typography.headlineSmall,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(20.dp))
                CircularProgressIndicator(color = LagoonColors.Primary, strokeWidth = 2.5.dp)
            }
        }

        is SessionStage.Unauthenticated -> {
            val loginViewModel: LoginViewModel = viewModel(
                key = "login_${current.expiredMessage.orEmpty()}",
                factory = LoginViewModel.provideFactory(
                    authRepository = appContainer.authRepository,
                    cashflowRepository = appContainer.cashflowRepository,
                    initialExpiredMessage = current.expiredMessage
                )
            )
            LoginScreen(
                viewModel = loginViewModel,
                onAuthenticated = { user, initialState ->
                    sessionViewModel.onLoginSuccess(user = user, initialState = initialState)
                }
            )
        }

        is SessionStage.Authenticated -> {
            LagoonAppShell(
                appContainer = appContainer,
                sessionViewModel = sessionViewModel,
                sessionState = current,
                notificationTab = notificationTab,
                onConsumeNotificationTab = onConsumeNotificationTab
            )
        }
    }
}
