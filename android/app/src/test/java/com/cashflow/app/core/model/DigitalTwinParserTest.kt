/**
 * Unit test parser proyeksi Digital Twin 3 skenario, opsi proposal, dan error 422 NO_SAFE_OPTIONS.
 */
package com.cashflow.app.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class DigitalTwinParserTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parseDigitalTwinChart_parsesCanonicalF01Breach() {
        val raw = """
            {
              "today": "2026-12-30",
              "horizon_days": 14,
              "actual_balance_rp": 500000,
              "reserve_rp": 100000,
              "scenarios": {
                "conservative": {
                  "is_safe": false,
                  "min_balance_rp": -50000,
                  "first_breach_date": "2026-12-31",
                  "first_breach_balance_rp": -50000,
                  "max_shortfall_rp": 150000,
                  "points": [
                    {"date": "2026-12-30", "day_index": 0, "income_rp": 0, "outflow_rp": 0, "purchase_rp": 200000, "end_balance_rp": 300000, "below_reserve": false},
                    {"date": "2026-12-31", "day_index": 1, "income_rp": 0, "outflow_rp": 350000, "purchase_rp": 0, "end_balance_rp": -50000, "below_reserve": true}
                  ]
                },
                "scheduled": {
                  "is_safe": false,
                  "min_balance_rp": -50000,
                  "first_breach_date": "2026-12-31",
                  "first_breach_balance_rp": -50000,
                  "max_shortfall_rp": 150000,
                  "points": [
                    {"date": "2026-12-30", "day_index": 0, "income_rp": 0, "outflow_rp": 0, "purchase_rp": 200000, "end_balance_rp": 300000, "below_reserve": false},
                    {"date": "2026-12-31", "day_index": 1, "income_rp": 0, "outflow_rp": 350000, "purchase_rp": 0, "end_balance_rp": -50000, "below_reserve": true}
                  ]
                }
              }
            }
        """.trimIndent()

        val chart = parseDigitalTwinChart(json.parseToJsonElement(raw).jsonObject)
        assertNotNull(chart)
        assertEquals(1, chart!!.firstBreachDayIndex())
        assertEquals(-50_000L, chart.conservative!!.firstBreachBalanceRp)
        assertEquals(150_000L, chart.conservative!!.maxShortfallRp)
        assertFalse(chart.conservative!!.isSafe)
        assertTrue(chart.buildAccessibleSummary().contains("H+1"))
        assertTrue(chart.buildAccessibleSummary().contains("−Rp50.000"))
    }

    @Test
    fun parseProposalOptions_parsesCap50kOption() {
        val raw = """
            {
              "option_id": "opt_abc_123",
              "action_type": "cap",
              "purchase_amount_rp": 50000,
              "purchase_date": "2026-12-30",
              "deferred_goal_ids": [],
              "conservative_min_balance_rp": 100000,
              "scheduled_min_balance_rp": 100000,
              "delayed_min_balance_rp": 100000,
              "conditions": ["Reduces purchase by Rp150.000 to preserve reserve."],
              "summary": "Cap purchase at Rp50.000"
            }
        """.trimIndent()

        val parsed = parseProposalOptions(listOf(json.parseToJsonElement(raw).jsonObject))
        assertEquals(1, parsed.size)
        assertEquals("cap", parsed[0].actionType)
        assertEquals(50_000L, parsed[0].purchaseAmountRp)
        assertEquals(100_000L, parsed[0].conservativeMinBalanceRp)
    }

    @Test
    fun parseApiError_extractsNoSafeOptionsShortfall() {
        val body = """
            {
              "code": "NO_SAFE_OPTIONS",
              "detail": "No safe option preserves reserve under conservative scenario.",
              "first_breach_date": "2026-12-31",
              "max_shortfall_rp": 150000
            }
        """.trimIndent().toResponseBody("application/json".toMediaType())
        val httpError = HttpException(Response.error<Any>(422, body))

        val parsed = parseApiError(httpError)
        assertEquals(422, parsed.statusCode)
        assertEquals("NO_SAFE_OPTIONS", parsed.code)
        assertEquals("2026-12-31", parsed.firstBreachDate)
        assertEquals(150_000L, parsed.maxShortfallRp)
    }
}
