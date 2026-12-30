/**
 * Repositori autentikasi untuk login, logout, dan pengelolaan sesi JWT lokal.
 */
package com.cashflow.app.data.repository

import com.cashflow.app.core.security.TokenStore
import com.cashflow.app.data.remote.ApiService
import com.cashflow.app.data.remote.dto.LoginRequestDto
import com.cashflow.app.data.remote.dto.LogoutRequestDto
import com.cashflow.app.data.remote.dto.RegisterRequestDto
import com.cashflow.app.data.remote.dto.UserDto

class AuthRepository(
    private val apiService: ApiService,
    private val tokenStore: TokenStore
) {
    fun hasActiveSession(): Boolean = !tokenStore.getAccessToken().isNullOrBlank()

    fun currentUsername(): String? = tokenStore.getUsername()

    fun isDemoAccount(): Boolean = tokenStore.isDemoAccount()

    fun clearLocalSession() {
        tokenStore.clear()
    }

    suspend fun login(username: String, password: String): Result<UserDto> = runCatching {
        val response = apiService.login(LoginRequestDto(username = username, password = password))
        tokenStore.saveTokens(
            accessToken = response.accessToken,
            refreshToken = response.refreshToken,
            username = response.user.username,
            isDemo = response.user.isDemo
        )
        response.user
    }

    suspend fun register(
        username: String,
        password: String,
        confirmPassword: String
    ): Result<UserDto> = runCatching {
        val response = apiService.register(
            RegisterRequestDto(
                username = username,
                password = password,
                confirmPassword = confirmPassword
            )
        )
        tokenStore.saveTokens(
            accessToken = response.accessToken,
            refreshToken = response.refreshToken,
            username = response.user.username,
            isDemo = response.user.isDemo
        )
        response.user
    }

    suspend fun logout(): Result<Unit> = runCatching {
        val refreshToken = tokenStore.getRefreshToken()
        runCatching {
            apiService.logout(LogoutRequestDto(refreshToken = refreshToken))
        }
        tokenStore.clear()
    }
}
