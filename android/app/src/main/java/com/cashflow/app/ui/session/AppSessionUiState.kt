/**
 * State sesi aplikasi tingkat root untuk alur Splash, Sambutan/Masuk, dan Shell Utama.
 */
package com.cashflow.app.ui.session

import com.cashflow.app.data.remote.dto.StateDto

sealed interface SessionStage {
    data object Checking : SessionStage

    data class Unauthenticated(
        val expiredMessage: String? = null
    ) : SessionStage

    data class Authenticated(
        val username: String,
        val isDemo: Boolean,
        val state: StateDto? = null,
        val isLoadingState: Boolean = false,
        val stateError: String? = null,
        val statusBanner: String? = null
    ) : SessionStage
}
