/**
 * ViewModel sesi tingkat aplikasi: cek token, sinkronisasi /api/state, mutasi atomik, reset F01, dan logout.
 */
package com.cashflow.app.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.model.parseApiError
import com.cashflow.app.data.remote.dto.MutateRequestDto
import com.cashflow.app.data.remote.dto.MutateResponseDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.UserDto
import com.cashflow.app.data.repository.AuthRepository
import com.cashflow.app.data.repository.CashflowRepository
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

private const val SESSION_EXPIRED_MESSAGE = "Sesi berakhir. Silakan masuk kembali."
private const val GENERIC_STATE_ERROR = "Gagal memuat status dari server. Periksa koneksi lalu coba lagi."
private const val RESET_F01_SUCCESS_MESSAGE = "Data sintetis F01 direset ke versi v1."
private const val DUPLICATE_TX_WARNING = "Transaksi serupa sudah tercatat hari ini. Pastikan tidak ganda."
private const val STALE_VERSION_MESSAGE = "Rencana sudah berubah. Hitung ulang sebelum menyetujui."
private const val ALREADY_REALIZED_MESSAGE = "Agenda ini sudah direalisasikan."

class AppSessionViewModel(
    private val authRepository: AuthRepository,
    private val cashflowRepository: CashflowRepository
) : ViewModel() {
    private val _stage = MutableStateFlow<SessionStage>(SessionStage.Checking)
    val stage: StateFlow<SessionStage> = _stage.asStateFlow()

    init {
        checkSession()
    }

    fun checkSession() {
        if (!authRepository.hasActiveSession()) {
            _stage.value = SessionStage.Unauthenticated()
            return
        }

        val username = authRepository.currentUsername().orEmpty()
        val isDemo = authRepository.isDemoAccount()
        viewModelScope.launch {
            cashflowRepository.fetchState()
                .onSuccess { dto ->
                    _stage.value = SessionStage.Authenticated(
                        username = username,
                        isDemo = isDemo,
                        state = dto,
                        isOffline = false,
                        lastSyncedWib = DateFormatter.formatNowWibTime(),
                        displayName = dto.user?.displayName.orEmpty()
                    )
                }
                .onFailure { error ->
                    if (isUnauthorized(error)) {
                        authRepository.clearLocalSession()
                        _stage.value = SessionStage.Unauthenticated(
                            expiredMessage = SESSION_EXPIRED_MESSAGE
                        )
                    } else {
                        // Pertahankan token valid saat offline agar pengguna bisa mencoba ulang.
                        _stage.value = SessionStage.Authenticated(
                            username = username,
                            isDemo = isDemo,
                            state = null,
                            isOffline = error is IOException,
                            stateError = GENERIC_STATE_ERROR
                        )
                    }
                }
        }
    }

    fun onLoginSuccess(user: UserDto, initialState: StateDto? = null) {
        _stage.value = SessionStage.Authenticated(
            username = user.username,
            isDemo = user.isDemo,
            state = initialState,
            isLoadingState = initialState == null,
            lastSyncedWib = initialState?.let { DateFormatter.formatNowWibTime() },
            displayName = initialState?.user?.displayName?.ifBlank { user.displayName } ?: user.displayName
        )
        if (initialState == null) {
            refreshState()
        }
    }

    fun refreshState(horizonDays: Int? = null) {
        val current = _stage.value as? SessionStage.Authenticated ?: return
        val targetHorizon = horizonDays ?: current.horizonDays
        _stage.update {
            (it as? SessionStage.Authenticated)?.copy(
                horizonDays = targetHorizon,
                isLoadingState = true,
                stateError = null
            ) ?: it
        }
        viewModelScope.launch {
            cashflowRepository.fetchState(horizonDays = targetHorizon)
                .onSuccess { dto ->
                    _stage.update {
                        (it as? SessionStage.Authenticated)?.let { currentState ->
                            currentState.copy(
                                state = dto,
                                horizonDays = targetHorizon,
                                isLoadingState = false,
                                isOffline = false,
                                lastSyncedWib = DateFormatter.formatNowWibTime(),
                                stateError = null,
                                displayName = dto.user?.displayName ?: currentState.displayName
                            )
                        } ?: it
                    }
                }
                .onFailure { error ->
                    if (isUnauthorized(error)) {
                        authRepository.clearLocalSession()
                        _stage.value = SessionStage.Unauthenticated(
                            expiredMessage = SESSION_EXPIRED_MESSAGE
                        )
                    } else {
                        _stage.update {
                            (it as? SessionStage.Authenticated)?.copy(
                                isLoadingState = false,
                                isOffline = error is IOException,
                                stateError = GENERIC_STATE_ERROR
                            ) ?: it
                        }
                    }
                }
        }
    }

    fun executeMutation(
        request: MutateRequestDto,
        successMessage: String,
        idempotencyKey: String = UUID.randomUUID().toString(),
        onComplete: ((Result<MutateResponseDto>) -> Unit)? = null
    ) {
        val current = _stage.value as? SessionStage.Authenticated ?: return
        if (current.isMutating) return
        _stage.update {
            (it as? SessionStage.Authenticated)?.copy(isMutating = true) ?: it
        }
        viewModelScope.launch {
            val result = cashflowRepository.mutate(
                request = request,
                idempotencyKey = idempotencyKey
            )
            result
                .onSuccess { response ->
                    val banner = if (response.duplicateWarning) {
                        DUPLICATE_TX_WARNING
                    } else {
                        successMessage
                    }
                    _stage.update {
                        (it as? SessionStage.Authenticated)?.copy(
                            isMutating = false,
                            isOffline = false,
                            statusBanner = banner
                        ) ?: it
                    }
                    refreshState(current.horizonDays)
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    when {
                        parsed.statusCode == 401 -> {
                            authRepository.clearLocalSession()
                            _stage.value = SessionStage.Unauthenticated(
                                expiredMessage = SESSION_EXPIRED_MESSAGE
                            )
                        }
                        parsed.code == "STALE_VERSION" -> {
                            _stage.update {
                                (it as? SessionStage.Authenticated)?.copy(
                                    isMutating = false,
                                    statusBanner = STALE_VERSION_MESSAGE
                                ) ?: it
                            }
                            refreshState(current.horizonDays)
                        }
                        parsed.code == "ALREADY_REALIZED" -> {
                            _stage.update {
                                (it as? SessionStage.Authenticated)?.copy(
                                    isMutating = false,
                                    statusBanner = ALREADY_REALIZED_MESSAGE
                                ) ?: it
                            }
                            refreshState(current.horizonDays)
                        }
                        else -> {
                            _stage.update {
                                (it as? SessionStage.Authenticated)?.copy(
                                    isMutating = false,
                                    isOffline = error is IOException,
                                    statusBanner = parsed.detail ?: "Belum tersimpan. Coba lagi."
                                ) ?: it
                            }
                        }
                    }
                }
            onComplete?.invoke(result)
        }
    }

    fun resetDemoF01() {
        val current = _stage.value as? SessionStage.Authenticated ?: return
        if (!current.isDemo || current.isLoadingState) return
        _stage.update {
            (it as? SessionStage.Authenticated)?.copy(
                isLoadingState = true,
                stateError = null,
                statusBanner = null
            ) ?: it
        }
        viewModelScope.launch {
            cashflowRepository.resetDemoF01()
                .onSuccess { dto ->
                    _stage.update {
                        (it as? SessionStage.Authenticated)?.let { currentState ->
                            currentState.copy(
                                state = dto,
                                horizonDays = 14,
                                isLoadingState = false,
                                isOffline = false,
                                lastSyncedWib = DateFormatter.formatNowWibTime(),
                                stateError = null,
                                statusBanner = RESET_F01_SUCCESS_MESSAGE,
                                displayName = dto.user?.displayName ?: currentState.displayName
                            )
                        } ?: it
                    }
                }
                .onFailure { error ->
                    if (isUnauthorized(error)) {
                        authRepository.clearLocalSession()
                        _stage.value = SessionStage.Unauthenticated(
                            expiredMessage = SESSION_EXPIRED_MESSAGE
                        )
                    } else {
                        _stage.update {
                            (it as? SessionStage.Authenticated)?.copy(
                                isLoadingState = false,
                                isOffline = error is IOException,
                                stateError = "Gagal mereset data F01. Periksa koneksi lalu coba lagi."
                            ) ?: it
                        }
                    }
                }
        }
    }

    fun handleUnauthorized() {
        authRepository.clearLocalSession()
        _stage.value = SessionStage.Unauthenticated(expiredMessage = SESSION_EXPIRED_MESSAGE)
    }

    fun updateDisplayName(name: String) {
        val cleaned = name.trim()
        _stage.update { stage ->
            val current = stage as? SessionStage.Authenticated ?: return@update stage
            val updatedState = current.state?.let { st ->
                st.copy(user = st.user?.copy(displayName = cleaned))
            }
            current.copy(displayName = cleaned, state = updatedState)
        }
    }

    fun updateLocalConsent(granted: Boolean) {
        _stage.update { stage ->
            val current = stage as? SessionStage.Authenticated ?: return@update stage
            val updatedState = current.state?.let { st ->
                st.copy(preferences = st.preferences.copy(aiConsentGranted = granted))
            }
            current.copy(state = updatedState)
        }
    }

    fun postBanner(message: String) {
        _stage.update {
            (it as? SessionStage.Authenticated)?.copy(statusBanner = message) ?: it
        }
    }

    fun consumeStatusBanner() {
        _stage.update {
            (it as? SessionStage.Authenticated)?.copy(statusBanner = null) ?: it
        }
    }

    fun logout() {
        viewModelScope.launch {
            authRepository.logout()
            _stage.value = SessionStage.Unauthenticated()
        }
    }

    private fun isUnauthorized(error: Throwable): Boolean =
        error is HttpException && error.code() == 401

    companion object {
        fun provideFactory(
            authRepository: AuthRepository,
            cashflowRepository: CashflowRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AppSessionViewModel(authRepository, cashflowRepository) as T
            }
        }
    }
}
