/**
 * Grafik navigasi utama yang menghubungkan 4 layar (Login, Workspace, Execution, Ledger).
 */
package com.cashflow.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.cashflow.app.AppContainer
import com.cashflow.app.ui.screens.execution.ExecutionScreen
import com.cashflow.app.ui.screens.execution.ExecutionViewModel
import com.cashflow.app.ui.screens.ledger.LedgerScreen
import com.cashflow.app.ui.screens.ledger.LedgerViewModel
import com.cashflow.app.ui.screens.login.LoginScreen
import com.cashflow.app.ui.screens.login.LoginViewModel
import com.cashflow.app.ui.screens.workspace.WorkspaceScreen
import com.cashflow.app.ui.screens.workspace.WorkspaceViewModel

@Composable
fun AppNavGraph(appContainer: AppContainer) {
    val navController = rememberNavController()
    val startDestination: AppRoute = if (appContainer.authRepository.hasActiveSession()) {
        AppRoute.Workspace
    } else {
        AppRoute.Login
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable<AppRoute.Login> {
            val viewModel: LoginViewModel = viewModel(
                factory = LoginViewModel.provideFactory(
                    authRepository = appContainer.authRepository,
                    cashflowRepository = appContainer.cashflowRepository
                )
            )
            LoginScreen(
                viewModel = viewModel,
                onAuthenticated = { _, _ ->
                    navController.navigate(AppRoute.Workspace) {
                        popUpTo<AppRoute.Login> { inclusive = true }
                    }
                }
            )
        }

        composable<AppRoute.Workspace> {
            val viewModel: WorkspaceViewModel = viewModel(
                factory = WorkspaceViewModel.provideFactory(appContainer.cashflowRepository)
            )
            WorkspaceScreen(
                viewModel = viewModel,
                onOpenExecution = { runId ->
                    navController.navigate(AppRoute.Execution(runId = runId))
                },
                onOpenLedger = {
                    navController.navigate(AppRoute.Ledger)
                }
            )
        }

        composable<AppRoute.Execution> { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Execution>()
            val viewModel: ExecutionViewModel = viewModel(
                factory = ExecutionViewModel.provideFactory(
                    runId = route.runId,
                    cashflowRepository = appContainer.cashflowRepository
                )
            )
            ExecutionScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<AppRoute.Ledger> {
            val viewModel: LedgerViewModel = viewModel(
                factory = LedgerViewModel.provideFactory(appContainer.cashflowRepository)
            )
            LedgerScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
