/**
 * Definisi rute navigasi bertipe kuat (type-safe) untuk 4 layar inti aplikasi.
 */
package com.cashflow.app.ui.navigation

import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable
    data object Login : AppRoute

    @Serializable
    data object Workspace : AppRoute

    @Serializable
    data class Execution(val runId: String) : AppRoute

    @Serializable
    data object Ledger : AppRoute
}
