/**
 * Representasi state UI untuk alur Sambutan, Masuk, dan Daftar (Lagoon V2 · Spec v1.2).
 */
package com.cashflow.app.ui.screens.login

import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.UserDto

enum class AuthMode {
    WELCOME,
    LOGIN_FORM,
    REGISTER_FORM
}

data class AuthenticatedPayload(
    val user: UserDto,
    val initialState: StateDto? = null
)

data class LoginUiState(
    val mode: AuthMode = AuthMode.WELCOME,
    val username: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val isPasswordVisible: Boolean = false,
    val isConfirmPasswordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val showDemoSheet: Boolean = false,
    val showResetConfirmDialog: Boolean = false,
    val usernameError: String? = null,
    val passwordError: String? = null,
    val confirmPasswordError: String? = null,
    val errorMessage: String? = null,
    val sessionExpiredMessage: String? = null,
    val authenticated: AuthenticatedPayload? = null
)
