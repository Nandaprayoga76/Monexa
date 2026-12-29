/**
 * Interceptor Authorization Bearer JWT dan Authenticator auto-refresh untuk respons 401.
 */
package com.cashflow.app.data.remote

import com.cashflow.app.core.security.TokenStore
import com.cashflow.app.data.remote.dto.RefreshRequestDto
import com.cashflow.app.data.remote.dto.TokenPairDto
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route

private const val HEADER_AUTHORIZATION = "Authorization"
private const val BEARER_PREFIX = "Bearer "
private const val PATH_AUTH_LOGIN = "/auth/login"
private const val PATH_AUTH_REFRESH = "/auth/refresh"
private const val MAX_RETRY_COUNT = 2
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

class AuthInterceptor(
    private val tokenStore: TokenStore
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val encodedPath = original.url.encodedPath
        if (encodedPath.endsWith(PATH_AUTH_LOGIN) || encodedPath.endsWith(PATH_AUTH_REFRESH)) {
            return chain.proceed(original)
        }

        val accessToken = tokenStore.getAccessToken()
        val request = if (accessToken.isNullOrBlank()) {
            original
        } else {
            original.newBuilder()
                .header(HEADER_AUTHORIZATION, "$BEARER_PREFIX$accessToken")
                .build()
        }
        return chain.proceed(request)
    }
}

class TokenRefreshAuthenticator(
    private val baseUrl: String,
    private val tokenStore: TokenStore,
    private val json: Json,
    private val refreshClient: OkHttpClient = OkHttpClient()
) : Authenticator {
    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        val path = response.request.url.encodedPath
        if (path.endsWith(PATH_AUTH_LOGIN) || path.endsWith(PATH_AUTH_REFRESH)) {
            return null
        }
        if (responseCount(response) >= MAX_RETRY_COUNT) {
            return null
        }

        synchronized(lock) {
            val currentAccessToken = tokenStore.getAccessToken()
            val requestAuth = response.request.header(HEADER_AUTHORIZATION)
            if (!currentAccessToken.isNullOrBlank() && requestAuth != "$BEARER_PREFIX$currentAccessToken") {
                return response.request.newBuilder()
                    .header(HEADER_AUTHORIZATION, "$BEARER_PREFIX$currentAccessToken")
                    .build()
            }

            val refreshToken = tokenStore.getRefreshToken() ?: return null
            val newPair = requestTokenRefresh(refreshToken) ?: run {
                tokenStore.clear()
                return null
            }

            tokenStore.saveTokens(
                accessToken = newPair.accessToken,
                refreshToken = newPair.refreshToken,
                username = newPair.user.username
            )
            return response.request.newBuilder()
                .header(HEADER_AUTHORIZATION, "$BEARER_PREFIX${newPair.accessToken}")
                .build()
        }
    }

    private fun requestTokenRefresh(refreshToken: String): TokenPairDto? {
        val payload = json.encodeToString(
            RefreshRequestDto.serializer(),
            RefreshRequestDto(refreshToken = refreshToken)
        )
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/auth/refresh")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return runCatching {
            refreshClient.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body.string()
                json.decodeFromString(TokenPairDto.serializer(), body)
            }
        }.getOrNull()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
