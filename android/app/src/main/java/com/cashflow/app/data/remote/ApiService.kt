/**
 * Kontrak endpoint Retrofit yang selaras dengan router Django Ninja (backend/core/api.py).
 */
package com.cashflow.app.data.remote

import com.cashflow.app.data.remote.dto.AgentRunCreateRequestDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.AgentRunStartResponseDto
import com.cashflow.app.data.remote.dto.AgentThreadDto
import com.cashflow.app.data.remote.dto.DecisionRequestDto
import com.cashflow.app.data.remote.dto.DecisionResponseDto
import com.cashflow.app.data.remote.dto.LoginRequestDto
import com.cashflow.app.data.remote.dto.LogoutRequestDto
import com.cashflow.app.data.remote.dto.MessageDto
import com.cashflow.app.data.remote.dto.MutateRequestDto
import com.cashflow.app.data.remote.dto.MutateResponseDto
import com.cashflow.app.data.remote.dto.PlanRequestDto
import com.cashflow.app.data.remote.dto.PlanResponseDto
import com.cashflow.app.data.remote.dto.RefreshRequestDto
import com.cashflow.app.data.remote.dto.RegisterRequestDto
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.TokenPairDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

private const val DEFAULT_HORIZON_DAYS = 14

interface ApiService {
    @POST("auth/login")
    suspend fun login(@Body request: LoginRequestDto): TokenPairDto

    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequestDto): TokenPairDto

    @POST("auth/refresh")
    suspend fun refresh(@Body request: RefreshRequestDto): TokenPairDto

    @POST("auth/logout")
    suspend fun logout(@Body request: LogoutRequestDto? = null): MessageDto

    @GET("state")
    suspend fun getState(
        @Query("horizon_days") horizonDays: Int = DEFAULT_HORIZON_DAYS
    ): StateDto

    @POST("mutate")
    suspend fun mutate(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: MutateRequestDto
    ): MutateResponseDto

    // Khusus fallback otomatis saat layanan AI live tidak tersedia.
    @POST("plan")
    suspend fun simulatePlan(@Body request: PlanRequestDto): PlanResponseDto

    @POST("decision")
    suspend fun submitDecision(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: DecisionRequestDto
    ): DecisionResponseDto

    @POST("demo/reset-f01")
    suspend fun resetDemoF01(): StateDto

    @POST("agent/runs")
    suspend fun startAgentRun(@Body request: AgentRunCreateRequestDto): AgentRunStartResponseDto

    @GET("agent/runs/{run_id}")
    suspend fun getAgentRun(@Path("run_id") runId: String): AgentRunDetailResponseDto

    @GET("agent/threads/active")
    suspend fun getActiveThread(): AgentThreadDto

    @POST("agent/threads")
    suspend fun createThread(): AgentThreadDto
}
