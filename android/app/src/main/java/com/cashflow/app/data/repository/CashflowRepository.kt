/**
 * Repositori data arus kas yang menghubungkan ViewModel dengan endpoint REST backend.
 */
package com.cashflow.app.data.repository

import com.cashflow.app.data.remote.ApiService
import com.cashflow.app.data.remote.dto.AgentRunCreateRequestDto
import com.cashflow.app.data.remote.dto.AgentRunDetailResponseDto
import com.cashflow.app.data.remote.dto.AgentRunStartResponseDto
import com.cashflow.app.data.remote.dto.AgentThreadDto
import com.cashflow.app.data.remote.dto.DecisionRequestDto
import com.cashflow.app.data.remote.dto.DecisionResponseDto
import com.cashflow.app.data.remote.dto.MutateRequestDto
import com.cashflow.app.data.remote.dto.MutateResponseDto
import com.cashflow.app.data.remote.dto.PlanRequestDto
import com.cashflow.app.data.remote.dto.PlanResponseDto
import com.cashflow.app.data.remote.dto.StateDto
import java.util.UUID

private const val DEFAULT_HORIZON_DAYS = 14

class CashflowRepository(
    private val apiService: ApiService
) {
    suspend fun fetchState(horizonDays: Int = DEFAULT_HORIZON_DAYS): Result<StateDto> =
        runCatching { apiService.getState(horizonDays = horizonDays) }

    suspend fun resetDemoF01(): Result<StateDto> =
        runCatching { apiService.resetDemoF01() }

    suspend fun mutate(
        request: MutateRequestDto,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<MutateResponseDto> =
        runCatching { apiService.mutate(idempotencyKey = idempotencyKey, request = request) }

    suspend fun simulateFallbackPlan(request: PlanRequestDto): Result<PlanResponseDto> =
        runCatching { apiService.simulatePlan(request = request) }

    suspend fun submitDecision(
        request: DecisionRequestDto,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): Result<DecisionResponseDto> =
        runCatching { apiService.submitDecision(idempotencyKey = idempotencyKey, request = request) }

    suspend fun startAgentRun(request: AgentRunCreateRequestDto): Result<AgentRunStartResponseDto> =
        runCatching { apiService.startAgentRun(request = request) }

    suspend fun getAgentRun(runId: String): Result<AgentRunDetailResponseDto> =
        runCatching { apiService.getAgentRun(runId = runId) }

    suspend fun getActiveThread(): Result<AgentThreadDto> =
        runCatching { apiService.getActiveThread() }

    suspend fun createNewThread(): Result<AgentThreadDto> =
        runCatching { apiService.createThread() }
}
