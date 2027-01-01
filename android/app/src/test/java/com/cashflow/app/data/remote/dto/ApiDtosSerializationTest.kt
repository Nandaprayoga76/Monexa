/**
 * Unit test serialisasi Kotlinx untuk kontrak REST API v2.0 (state, mutate, decision, dan agent).
 */
package com.cashflow.app.data.remote.dto

import com.cashflow.app.core.model.RepeatRuleModel
import com.cashflow.app.data.remote.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
            purchaseDate = "2026-12-30",
            grantSessionConsent = true,
            threadId = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
            uiContext = UiContextDto(
                activeTab = "goals",
                selectedDate = "2026-12-30",
                focusedEntityType = "goal",
                focusedEntityId = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
            )
        )
        val encoded = json.encodeToString(AgentRunCreateRequestDto.serializer(), payload)
        assertTrue(encoded.contains(""""goal_text":"Bisa belanja Rp200.000 hari ini?""""))
        assertTrue(encoded.contains(""""llm_consent":true"""))
        assertTrue(encoded.contains(""""expected_version":1"""))
        assertTrue(encoded.contains(""""horizon_days":30"""))
        assertTrue(encoded.contains(""""purchase_amount_rp":200000"""))
        assertTrue(encoded.contains(""""purchase_date":"2026-12-30""""))
        assertTrue(encoded.contains(""""grant_session_consent":true"""))
        assertTrue(encoded.contains(""""thread_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa""""))
        assertTrue(encoded.contains(""""active_tab":"goals""""))
        assertTrue(encoded.contains(""""focused_entity_type":"goal""""))
        assertTrue(encoded.contains(""""focused_entity_id":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb""""))
    }

    @Test
    fun decode_agentRunDetailResponse_parsesTraceAndProposal() {
        val raw = """
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "run_id": "11111111-1111-1111-1111-111111111111",
              "thread_id": "33333333-3333-3333-3333-333333333333",
              "parent_run_id": null,
              "state_version": 1,
              "goal_text": "Bisa belanja Rp200.000 hari ini?",
              "user_constraint": null,
              "ui_context": {"active_tab": "dashboard"},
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
                "proposal_type": "mutation_draft",
                "status": "pending",
                "expires_at": "2026-12-30T02:30:00Z",
                "options": [],
                "draft_payload": {
                  "signature": "sig_hmac_123",
                  "rationale_summary": "Catat pengeluaran makan siang.",
                  "operations": [
                    {
                      "operation": "add_transaction",
                      "preview_label": "Makan siang Rp35.000",
                      "balance_delta_rp": -35000,
                      "duplicate_warning": false,
                      "params": {"title": "Makan siang", "amount_rp": 35000}
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val decoded = json.decodeFromString(AgentRunDetailResponseDto.serializer(), raw)
        assertEquals("live", decoded.mode)
        assertEquals("completed", decoded.status)
        assertEquals("33333333-3333-3333-3333-333333333333", decoded.threadId)
        assertEquals(1, decoded.uiContext.size)
        assertEquals(1, decoded.traceJson.size)
        assertEquals("get_conflicts", decoded.traceJson[0].step)
        assertEquals(842, decoded.latencyMs)
        assertNotNull(decoded.proposal)
        assertEquals("mutation_draft", decoded.proposal?.proposalType)
        assertEquals("pending", decoded.proposal?.status)
        assertNotNull(decoded.proposal?.draftPayload)
    }

    @Test
    fun decode_stateDto_parsesCanonicalF01AndV2Fields() {
        val raw = """
            {
              "today": "2026-12-30",
              "version": 1,
              "user": {
                "id": "u-1",
                "username": "demo_f01",
                "display_name": "Nanda Pratama",
                "is_demo": true
              },
              "preferences": {
                "use_history": false,
                "behavior_period_days": 30,
                "ai_consent_granted": true
              },
              "opening_rp": 500000,
              "actual_balance_rp": 500000,
              "reserve_rp": 100000,
              "safe_to_spend_rp": 50000,
              "active_cap_rp": 50000,
              "watchdog_alert": null,
              "transactions": [
                {
                  "id": "tx-1",
                  "tx_type": "expense",
                  "title": "Tabungan Kamera",
                  "amount_rp": 50000,
                  "category": "tabungan",
                  "tx_date": "2026-12-30",
                  "tx_time": "14:25:00",
                  "note": "Setoran awal",
                  "goal_id": "goal-1",
                  "dedup_hash": "abc",
                  "created_at": "2026-12-30T07:25:00Z"
                }
              ],
              "agenda_events": [
                {
                  "id": "ag-1",
                  "kind": "bill",
                  "title": "Sewa kamar",
                  "amount_rp": 350000,
                  "due_date": "2026-12-31",
                  "priority": 5,
                  "repeat_rule": {
                    "preset": "monthly",
                    "freq": "monthly",
                    "interval": 1,
                    "by_day": [],
                    "end_type": "never"
                  },
                  "realized_dates": ["2026-11-30"],
                  "created_at": "2026-12-30T00:00:00Z"
                }
              ],
              "savings_goals": [
                {
                  "id": "goal-1",
                  "title": "Kamera",
                  "target_rp": 2000000,
                  "saved_rp": 50000,
                  "due_date": "2027-06-30",
                  "priority": 4,
                  "icon": "camera",
                  "deferred_until": null,
                  "created_at": "2026-12-30T00:00:00Z",
                  "updated_at": "2026-12-30T07:25:00Z"
                }
              ],
              "saved_plans": [
                {
                  "id": "plan-1",
                  "proposal_id": "prop-1",
                  "option_id": "opt-1",
                  "action_type": "cap",
                  "cap_rp": 50000,
                  "target_date": "2026-12-30",
                  "deferred_goals_json": [],
                  "is_active": false,
                  "applied_at": "2026-12-30T01:00:00Z"
                }
              ],
              "baseline_projection": {},
              "active_thread_id": "thread-1",
              "pending_run_id": null
            }
        """.trimIndent()

        val decoded = json.decodeFromString(StateDto.serializer(), raw)
        assertEquals(500_000L, decoded.actualBalanceRp)
        assertEquals(100_000L, decoded.reserveRp)
        assertEquals(50_000L, decoded.safeToSpendRp)
        assertEquals(50_000L, decoded.activeCapRp)
        assertEquals(1, decoded.version)
        assertEquals("Nanda Pratama", decoded.user?.displayName)
        assertFalse(decoded.preferences.useHistory)
        assertEquals(30, decoded.preferences.behaviorPeriodDays)
        assertTrue(decoded.preferences.aiConsentGranted)
        assertEquals("Tabungan Kamera", decoded.transactions[0].title)
        assertEquals("14:25:00", decoded.transactions[0].txTime)
        assertEquals("goal-1", decoded.transactions[0].goalId)
        assertEquals("monthly", decoded.agendaEvents[0].repeatRule.preset)
        assertEquals(listOf("2026-11-30"), decoded.agendaEvents[0].realizedDates)
        assertEquals("none", decoded.agendaEvents[0].recurrence)
        assertNull(decoded.agendaEvents[0].realizedTxId)
        assertEquals(1, decoded.savingsGoals.size)
        assertEquals("camera", decoded.savingsGoals[0].icon)
        assertFalse(decoded.savedPlans[0].isActive)
        assertEquals("thread-1", decoded.activeThreadId)
    }

    @Test
    fun decode_stateDto_usesBackwardCompatibleV2Defaults() {
        val raw = """
            {
              "today": "2026-12-30",
              "version": 1,
              "opening_rp": 500000,
              "actual_balance_rp": 500000,
              "reserve_rp": 100000
            }
        """.trimIndent()

        val decoded = json.decodeFromString(StateDto.serializer(), raw)
        assertNull(decoded.user)
        assertTrue(decoded.preferences.useHistory)
        assertEquals(14, decoded.preferences.behaviorPeriodDays)
        assertFalse(decoded.preferences.aiConsentGranted)
        assertEquals(0L, decoded.safeToSpendRp)
        assertNull(decoded.activeCapRp)
        assertTrue(decoded.savingsGoals.isEmpty())
        assertNull(decoded.activeThreadId)
    }

    @Test
    fun repeatRuleDto_roundTripsWithRepeatRuleModel() {
        val model = RepeatRuleModel(
            preset = "custom",
            freq = "weekly",
            interval = 2,
            byDay = listOf(1, 3, 5),
            endType = "count",
            until = null,
            count = 10
        )
        val dto = model.toDto()
        val encoded = json.encodeToString(RepeatRuleDto.serializer(), dto)
        assertTrue(encoded.contains(""""by_day":[1,3,5]"""))
        assertTrue(encoded.contains(""""end_type":"count""""))
        val decoded = json.decodeFromString(RepeatRuleDto.serializer(), encoded)
        assertEquals(model, decoded.toModel())
    }

    @Test
    fun encodeAndDecode_mutateAndDecisionAndThreadDtos_matchContractE() {
        val mutateReq = MutateRequestDto(
            operation = "contribute_goal",
            expectedVersion = 2,
            goalId = "goal-1",
            amountRp = 100_000L,
            txTime = "09:15",
            displayName = "Budi",
            targetActualBalanceRp = 400_000L,
            useHistory = true,
            behaviorPeriodDays = 7,
            aiConsentGranted = true,
            repeatRule = RepeatRuleDto(preset = "weekdays"),
            occurrenceDate = "2026-12-31",
            targetRp = 1_000_000L,
            savedRp = 200_000L,
            icon = "laptop",
            deferredUntil = "2027-01-15"
        )
        val encodedMutate = json.encodeToString(MutateRequestDto.serializer(), mutateReq)
        assertTrue(encodedMutate.contains(""""goal_id":"goal-1""""))
        assertTrue(encodedMutate.contains(""""tx_time":"09:15""""))
        assertTrue(encodedMutate.contains(""""display_name":"Budi""""))
        assertTrue(encodedMutate.contains(""""target_actual_balance_rp":400000"""))
        assertTrue(encodedMutate.contains(""""use_history":true"""))
        assertTrue(encodedMutate.contains(""""behavior_period_days":7"""))
        assertTrue(encodedMutate.contains(""""ai_consent_granted":true"""))
        assertTrue(encodedMutate.contains(""""occurrence_date":"2026-12-31""""))
        assertTrue(encodedMutate.contains(""""target_rp":1000000"""))
        assertTrue(encodedMutate.contains(""""saved_rp":200000"""))
        assertTrue(encodedMutate.contains(""""deferred_until":"2027-01-15""""))

        val rawMutateResp = """
            {
              "operation": "contribute_goal",
              "version": 3,
              "actual_balance_rp": 400000,
              "opening_rp": 500000,
              "reserve_rp": 100000,
              "safe_to_spend_rp": 30000,
              "message": "Setoran tersimpan."
            }
        """.trimIndent()
        val mutateResp = json.decodeFromString(MutateResponseDto.serializer(), rawMutateResp)
        assertEquals(30_000L, mutateResp.safeToSpendRp)

        val rawDecision = """
            {
              "decision": "approve",
              "proposal_id": "prop-2",
              "proposal_type": "mutation_draft",
              "proposal_status": "approved",
              "version": 4,
              "actual_balance_rp": 365000,
              "safe_to_spend_rp": 15000,
              "applied_operations_count": 2,
              "message": "2 perubahan disimpan."
            }
        """.trimIndent()
        val decisionResp = json.decodeFromString(DecisionResponseDto.serializer(), rawDecision)
        assertEquals("mutation_draft", decisionResp.proposalType)
        assertEquals(15_000L, decisionResp.safeToSpendRp)
        assertEquals(2, decisionResp.appliedOperationsCount)

        val rawThread = """
            {
              "id": "thread-99",
              "title": "Rencana Desember",
              "is_active": true,
              "created_at": "2026-12-30T01:00:00Z",
              "updated_at": "2026-12-30T02:00:00Z",
              "runs": []
            }
        """.trimIndent()
        val thread = json.decodeFromString(AgentThreadDto.serializer(), rawThread)
        assertEquals("thread-99", thread.id)
        assertEquals("Rencana Desember", thread.title)
        assertTrue(thread.isActive)
        assertTrue(thread.runs.isEmpty())

        val rawStart = """
            {
              "id": "run-1",
              "run_id": "run-1",
              "thread_id": "thread-99",
              "state_version": 1,
              "mode": "live",
              "status": "running",
              "created_at": "2026-12-30T02:00:00Z"
            }
        """.trimIndent()
        val startResp = json.decodeFromString(AgentRunStartResponseDto.serializer(), rawStart)
        assertEquals("thread-99", startResp.threadId)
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
