/**
 * Unit test serialisasi Kotlinx untuk kontrak REST API /state dan /agent/runs.
 */
package com.cashflow.app.data.remote.dto

import com.cashflow.app.data.remote.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiDtosSerializationTest {
    private val json = NetworkModule.json

    @Test
    fun encode_agentRunCreateRequest_usesExpectedSnakeCaseFields() {
        val payload = AgentRunCreateRequestDto(
            goalText = "Bisa belanja Rp200.000 hari ini?",
            llmConsent = true,
            expectedVersion = 1,
            horizonDays = 30,
            purchaseAmountRp = 200_000L,
            purchaseDate = "2026-12-30"
        )
        val encoded = json.encodeToString(AgentRunCreateRequestDto.serializer(), payload)
        assertTrue(encoded.contains(""""goal_text":"Bisa belanja Rp200.000 hari ini?""""))
        assertTrue(encoded.contains(""""llm_consent":true"""))
        assertTrue(encoded.contains(""""expected_version":1"""))
        assertTrue(encoded.contains(""""horizon_days":30"""))
        assertTrue(encoded.contains(""""purchase_amount_rp":200000"""))
        assertTrue(encoded.contains(""""purchase_date":"2026-12-30""""))
    }

    @Test
    fun decode_agentRunDetailResponse_parsesTraceAndProposal() {
        val raw = """
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "run_id": "11111111-1111-1111-1111-111111111111",
              "parent_run_id": null,
              "state_version": 1,
              "goal_text": "Bisa belanja Rp200.000 hari ini?",
              "user_constraint": null,
              "mode": "live",
              "status": "completed",
              "trace_json": [
                {"step": "get_conflicts", "status": "completed", "summary": "Conservative shortfall Rp150.000."}
              ],
              "chart_json": {"horizon_days": 14},
              "assistant_message": "Batas aman Rp50.000 hari ini.",
              "latency_ms": 842,
              "created_at": "2026-12-30T02:00:00Z",
              "proposal": {
                "id": "22222222-2222-2222-2222-222222222222",
                "run_id": "11111111-1111-1111-1111-111111111111",
                "state_version": 1,
                "status": "pending",
                "expires_at": "2026-12-30T02:30:00Z",
                "options": [{"option_id": "opt_cap_123"}]
              }
            }
        """.trimIndent()

        val decoded = json.decodeFromString(AgentRunDetailResponseDto.serializer(), raw)
        assertEquals("live", decoded.mode)
        assertEquals("completed", decoded.status)
        assertEquals(1, decoded.traceJson.size)
        assertEquals("get_conflicts", decoded.traceJson[0].step)
        assertEquals(842, decoded.latencyMs)
        assertNotNull(decoded.proposal)
        assertEquals("pending", decoded.proposal?.status)
        assertEquals(1, decoded.proposal?.options?.size)
    }

    @Test
    fun decode_stateDto_parsesCanonicalF01Balance() {
        val raw = """
            {
              "today": "2026-12-30",
              "version": 1,
              "opening_rp": 500000,
              "actual_balance_rp": 500000,
              "reserve_rp": 100000,
              "watchdog_alert": null,
              "transactions": [],
              "agenda_events": [],
              "saved_plans": [],
              "baseline_projection": {},
              "pending_run_id": null
            }
        """.trimIndent()

        val decoded = json.decodeFromString(StateDto.serializer(), raw)
        assertEquals(500_000L, decoded.actualBalanceRp)
        assertEquals(100_000L, decoded.reserveRp)
        assertEquals(1, decoded.version)
    }

    @Test
    fun encode_registerRequest_usesConfirmPasswordSnakeCase() {
        val payload = RegisterRequestDto(
            username = "mahasiswa_ipb",
            password = "StrongPassword123",
            confirmPassword = "StrongPassword123"
        )
        val encoded = json.encodeToString(RegisterRequestDto.serializer(), payload)
        assertTrue(encoded.contains(""""username":"mahasiswa_ipb""""))
        assertTrue(encoded.contains(""""confirm_password":"StrongPassword123""""))
    }
}
