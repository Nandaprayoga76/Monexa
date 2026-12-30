/**
 * ViewModel MVVM untuk alur Sambutan, Masuk, Daftar terisolasi, akun demo, dan reset F01.
 */
package com.cashflow.app.ui.screens.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.model.parseApiError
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
private const val ERROR_USERNAME_SHORT = "Nama pengguna minimal 3 karakter (huruf, angka, titik, garis bawah, atau tanda hubung)."
private const val ERROR_PASSWORD_SHORT = "Kata sandi minimal 8 karakter."
private const val ERROR_PASSWORD_MISMATCH = "Konfirmasi kata sandi tidak cocok."
private const val ERROR_USERNAME_TAKEN = "Nama pengguna sudah digunakan."
private const val MIN_USERNAME_LEN = 3
private const val MIN_PASSWORD_LEN = 8
private val USERNAME_ALLOWED_RE = Regex("^[A-Za-z0-9_.-]+$")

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
        _uiState.update {
            it.copy(
                mode = AuthMode.LOGIN_FORM,
                errorMessage = null,
                usernameError = null,
                passwordError = null,
                confirmPasswordError = null
            )
        }
    }

    fun openRegisterForm() {
        _uiState.update {
            it.copy(
                mode = AuthMode.REGISTER_FORM,
                errorMessage = null,
                sessionExpiredMessage = null,
                usernameError = null,
                passwordError = null,
                confirmPasswordError = null
            )
        }
    }

    fun backToWelcome() {
        _uiState.update {
            it.copy(
                mode = AuthMode.WELCOME,
                errorMessage = null,
                usernameError = null,
                passwordError = null,
                confirmPasswordError = null
            )
        }
    }

    fun onUsernameChange(value: String) {
        _uiState.update {
            it.copy(
                username = value,
                usernameError = null,
                errorMessage = null,
                sessionExpiredMessage = null
            )
        }
    }

    fun onPasswordChange(value: String) {
        _uiState.update {
            it.copy(
                password = value,
                passwordError = null,
                confirmPasswordError = null,
                errorMessage = null,
                sessionExpiredMessage = null
            )
        }
    }

    fun onConfirmPasswordChange(value: String) {
        _uiState.update {
            it.copy(
                confirmPassword = value,
                confirmPasswordError = null,
                errorMessage = null
            )
        }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun toggleConfirmPasswordVisibility() {
        _uiState.update { it.copy(isConfirmPasswordVisible = !it.isConfirmPasswordVisible) }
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

    fun register() {
        val current = _uiState.value
        if (current.isLoading) return
        val trimmedUser = current.username.trim()
        val usernameErr = if (trimmedUser.length < MIN_USERNAME_LEN || !USERNAME_ALLOWED_RE.matches(trimmedUser)) {
            ERROR_USERNAME_SHORT
        } else {
            null
        }
        val passwordErr = if (current.password.length < MIN_PASSWORD_LEN) {
            ERROR_PASSWORD_SHORT
        } else {
            null
        }
        val confirmErr = if (current.confirmPassword != current.password) {
            ERROR_PASSWORD_MISMATCH
        } else {
            null
        }
        if (usernameErr != null || passwordErr != null || confirmErr != null) {
            _uiState.update {
                it.copy(
                    usernameError = usernameErr,
                    passwordError = passwordErr,
                    confirmPasswordError = confirmErr,
                    errorMessage = null
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    usernameError = null,
                    passwordError = null,
                    confirmPasswordError = null,
                    errorMessage = null
                )
            }
            authRepository.register(trimmedUser, current.password, current.confirmPassword)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authenticated = AuthenticatedPayload(user = user)
                        )
                    }
                }
                .onFailure { error ->
                    val parsed = parseApiError(error)
                    when (parsed.code) {
                        "USERNAME_TAKEN" -> _uiState.update {
                            it.copy(isLoading = false, usernameError = ERROR_USERNAME_TAKEN)
                        }
                        "INVALID_USERNAME" -> _uiState.update {
                            it.copy(isLoading = false, usernameError = ERROR_USERNAME_SHORT)
                        }
                        "WEAK_PASSWORD" -> _uiState.update {
                            it.copy(isLoading = false, passwordError = ERROR_PASSWORD_SHORT)
                        }
                        "PASSWORD_MISMATCH" -> _uiState.update {
                            it.copy(isLoading = false, confirmPasswordError = ERROR_PASSWORD_MISMATCH)
                        }
                        else -> _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = if (parsed.statusCode != null) {
                                    parsed.detail ?: NETWORK_ERROR_MESSAGE
                                } else {
                                    NETWORK_ERROR_MESSAGE
                                }
                            )
                        }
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
                            // Hapus token demo agar sesi tidak tertinggal jika reset F01 gagal setelah login.
                            authRepository.clearLocalSession()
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
