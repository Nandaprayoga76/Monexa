/**
 * ViewModel MVVM untuk alur Sambutan, Masuk, akun demo terisolasi, dan reset F01.
 */
package com.cashflow.app.ui.screens.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.data.repository.AuthRepository
import com.cashflow.app.data.repository.CashflowRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

private const val INVALID_CREDENTIALS_MESSAGE = "Periksa nama pengguna dan kata sandi."
private const val NETWORK_ERROR_MESSAGE = "Tidak dapat terhubung ke server. Periksa koneksi lalu coba lagi."
private const val RESET_DEMO_FAILED_MESSAGE = "Gagal mereset data sintetis F01. Periksa koneksi lalu coba lagi."

class LoginViewModel(
    private val authRepository: AuthRepository,
    private val cashflowRepository: CashflowRepository,
    initialExpiredMessage: String? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        LoginUiState(
            mode = if (initialExpiredMessage.isNullOrBlank()) AuthMode.WELCOME else AuthMode.LOGIN_FORM,
            sessionExpiredMessage = initialExpiredMessage
        )
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun openLoginForm() {
        _uiState.update { it.copy(mode = AuthMode.LOGIN_FORM, errorMessage = null) }
    }

    fun backToWelcome() {
        _uiState.update { it.copy(mode = AuthMode.WELCOME, errorMessage = null) }
    }

    fun onUsernameChange(value: String) {
        _uiState.update { it.copy(username = value, errorMessage = null, sessionExpiredMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null, sessionExpiredMessage = null) }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun openDemoSheet() {
        _uiState.update { it.copy(showDemoSheet = true) }
    }

    fun dismissDemoSheet() {
        _uiState.update { it.copy(showDemoSheet = false) }
    }

    fun openResetConfirmDialog() {
        _uiState.update { it.copy(showResetConfirmDialog = true) }
    }

    fun dismissResetConfirmDialog() {
        _uiState.update { it.copy(showResetConfirmDialog = false) }
    }

    fun login() {
        val current = _uiState.value
        if (current.isLoading) return
        val trimmedUser = current.username.trim()
        if (trimmedUser.isBlank() || current.password.isBlank()) {
            _uiState.update { it.copy(errorMessage = INVALID_CREDENTIALS_MESSAGE) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    sessionExpiredMessage = null
                )
            }
            authRepository.login(trimmedUser, current.password)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authenticated = AuthenticatedPayload(user = user)
                        )
                    }
                }
                .onFailure { error ->
                    val isAuthError = error is HttpException && error.code() in listOf(401, 403)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            // Pertahankan username dan kosongkan kata sandi saat autentikasi gagal (A02).
                            password = if (isAuthError) "" else it.password,
                            errorMessage = if (isAuthError) {
                                INVALID_CREDENTIALS_MESSAGE
                            } else {
                                NETWORK_ERROR_MESSAGE
                            }
                        )
                    }
                }
        }
    }

    fun loginAsDemo(username: String) {
        if (_uiState.value.isLoading) return
        val password = if (username == AppConfig.DEMO_B_USERNAME) {
            AppConfig.DEMO_B_PASSWORD
        } else {
            AppConfig.DEMO_F01_PASSWORD
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    showDemoSheet = false,
                    errorMessage = null,
                    sessionExpiredMessage = null
                )
            }
            authRepository.login(username, password)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authenticated = AuthenticatedPayload(user = user)
                        )
                    }
                }
                .onFailure { error ->
                    val isAuthError = error is HttpException && error.code() in listOf(401, 403)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            mode = AuthMode.LOGIN_FORM,
                            username = username,
                            password = "",
                            errorMessage = if (isAuthError) {
                                INVALID_CREDENTIALS_MESSAGE
                            } else {
                                NETWORK_ERROR_MESSAGE
                            }
                        )
                    }
                }
        }
    }

    fun resetDemoF01FromAuth() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    showResetConfirmDialog = false,
                    showDemoSheet = false,
                    errorMessage = null,
                    sessionExpiredMessage = null
                )
            }
            val loginResult = authRepository.login(
                AppConfig.DEMO_F01_USERNAME,
                AppConfig.DEMO_F01_PASSWORD
            )
            loginResult
                .onFailure { error ->
                    val isAuthError = error is HttpException && error.code() in listOf(401, 403)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            mode = AuthMode.LOGIN_FORM,
                            username = AppConfig.DEMO_F01_USERNAME,
                            password = "",
                            errorMessage = if (isAuthError) {
                                INVALID_CREDENTIALS_MESSAGE
                            } else {
                                NETWORK_ERROR_MESSAGE
                            }
                        )
                    }
                }
                .onSuccess { user ->
                    cashflowRepository.resetDemoF01()
                        .onSuccess { resetState ->
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    authenticated = AuthenticatedPayload(
                                        user = user,
                                        initialState = resetState
                                    )
                                )
                            }
                        }
                        .onFailure {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = RESET_DEMO_FAILED_MESSAGE
                                )
                            }
                        }
                }
        }
    }

    companion object {
        fun provideFactory(
            authRepository: AuthRepository,
            cashflowRepository: CashflowRepository,
            initialExpiredMessage: String? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LoginViewModel(
                    authRepository = authRepository,
                    cashflowRepository = cashflowRepository,
                    initialExpiredMessage = initialExpiredMessage
                ) as T
            }
        }
    }
}
