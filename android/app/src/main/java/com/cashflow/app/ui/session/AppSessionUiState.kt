/**
 * State sesi aplikasi tingkat root untuk Splash, Sambutan/Masuk/Daftar, dan Shell 5 tab live.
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
        val horizonDays: Int = 14,
        val isLoadingState: Boolean = false,
        val isMutating: Boolean = false,
        val isOffline: Boolean = false,
        val lastSyncedWib: String? = null,
        val stateError: String? = null,
        val statusBanner: String? = null,
        val displayName: String = ""
    ) : SessionStage
}
