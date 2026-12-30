/**
 * ViewModel sesi tingkat aplikasi: cek token saat launch, sinkronisasi /api/state, reset F01, dan logout.
 */
package com.cashflow.app.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.UserDto
import com.cashflow.app.data.repository.AuthRepository
import com.cashflow.app.data.repository.CashflowRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

private const val SESSION_EXPIRED_MESSAGE = "Sesi berakhir. Silakan masuk kembali."
private const val GENERIC_STATE_ERROR = "Gagal memuat status dari server. Periksa koneksi lalu coba lagi."
private const val RESET_F01_SUCCESS_MESSAGE = "Data sintetis F01 direset ke versi v1."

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
                        state = dto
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
            isLoadingState = initialState == null
        )
        if (initialState == null) {
            refreshState()
        }
    }

    fun refreshState() {
        val current = _stage.value as? SessionStage.Authenticated ?: return
        if (current.isLoadingState) return
        _stage.update {
            (it as? SessionStage.Authenticated)?.copy(
                isLoadingState = true,
                stateError = null
            ) ?: it
        }
        viewModelScope.launch {
            cashflowRepository.fetchState()
                .onSuccess { dto ->
                    _stage.update {
                        (it as? SessionStage.Authenticated)?.copy(
                            state = dto,
                            isLoadingState = false,
                            stateError = null
                        ) ?: it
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
                                stateError = GENERIC_STATE_ERROR
                            ) ?: it
                        }
                    }
                }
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
                        (it as? SessionStage.Authenticated)?.copy(
                            state = dto,
                            isLoadingState = false,
                            stateError = null,
                            statusBanner = RESET_F01_SUCCESS_MESSAGE
                        ) ?: it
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
                                stateError = "Gagal mereset data F01. Periksa koneksi lalu coba lagi."
                            ) ?: it
                        }
                    }
                }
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
