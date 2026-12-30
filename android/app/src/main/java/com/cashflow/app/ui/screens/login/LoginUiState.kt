/**
 * Representasi state UI untuk layar Login dan Sandbox Demo.
 */
package com.cashflow.app.ui.screens.login

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val isLoggedIn: Boolean = false
)
