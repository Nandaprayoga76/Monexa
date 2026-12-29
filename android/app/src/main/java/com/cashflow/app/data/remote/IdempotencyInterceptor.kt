/**
 * Interceptor untuk memastikan endpoint mutasi selalu membawa header UUID Idempotency-Key.
 */
package com.cashflow.app.data.remote

import java.util.UUID
import okhttp3.Interceptor
import okhttp3.Response

private const val HEADER_IDEMPOTENCY_KEY = "Idempotency-Key"
private val IDEMPOTENT_PATHS = setOf("/mutate", "/decision")

class IdempotencyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val requiresKey = original.method == "POST" &&
            IDEMPOTENT_PATHS.any { suffix -> original.url.encodedPath.endsWith(suffix) }

        val request = if (requiresKey && original.header(HEADER_IDEMPOTENCY_KEY).isNullOrBlank()) {
            original.newBuilder()
                .header(HEADER_IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .build()
        } else {
            original
        }
        return chain.proceed(request)
    }
}
