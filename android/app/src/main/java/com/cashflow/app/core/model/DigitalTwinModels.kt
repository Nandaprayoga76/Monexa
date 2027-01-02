/**
 * Model dan parser murni untuk proyeksi Digital Twin 3 skenario, opsi proposal, dan error API.
 */
package com.cashflow.app.core.model

import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.core.format.RupiahFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import retrofit2.HttpException

private val ERROR_JSON = Json { ignoreUnknownKeys = true }

enum class RiskBadgeKind {
    SAFE,
    WARNING,
    DEFICIT,
    INSUFFICIENT_DATA
}

data class DailyPointModel(
    val date: String,
    val dayIndex: Int,
    val incomeRp: Long,
    val outflowRp: Long,
    val purchaseRp: Long,
    val endBalanceRp: Long,
    val belowReserve: Boolean
)

data class ScenarioProjectionModel(
    val scenario: String,
    val isSafe: Boolean,
    val minBalanceRp: Long,
    val firstBreachDate: String?,
    val firstBreachBalanceRp: Long?,
    val maxShortfallRp: Long,
    val points: List<DailyPointModel>
)

data class DigitalTwinChartModel(
    val today: String,
    val horizonDays: Int,
    val actualBalanceRp: Long,
    val reserveRp: Long,
    val scenarios: Map<String, ScenarioProjectionModel>
) {
    val conservative: ScenarioProjectionModel?
        get() = scenarios["conservative"]

    val scheduled: ScenarioProjectionModel?
        get() = scenarios["scheduled"]

    val delayed: ScenarioProjectionModel?
        get() = scenarios["delayed"]

    fun firstBreachDayIndex(): Int? {
        val breachDate = conservative?.firstBreachDate ?: return null
        return conservative?.points?.firstOrNull { it.date == breachDate }?.dayIndex
    }

    fun buildAccessibleSummary(): String {
        val cons = conservative ?: return "Data proyeksi belum tersedia untuk menampilkan ringkasan."
        return if (cons.isSafe) {
            "Aman. Proyeksi konservatif selama $horizonDays hari menjaga saldo minimal " +
                "${RupiahFormatter.format(cons.minBalanceRp)} di atas cadangan ${RupiahFormatter.format(reserveRp)}."
        } else {
            val breachDate = cons.firstBreachDate ?: today
            val dayTag = DateFormatter.formatShortDayLabel(today, breachDate)
            val breachBalance = cons.firstBreachBalanceRp ?: (reserveRp - cons.maxShortfallRp)
            "Defisit pada $dayTag (${DateFormatter.formatDisplay(breachDate)}). " +
                "Proyeksi konservatif mencapai ${RupiahFormatter.format(breachBalance)}, " +
                "kurang ${RupiahFormatter.format(cons.maxShortfallRp)} dari cadangan ${RupiahFormatter.format(reserveRp)}."
        }
    }
}

data class ProposalOptionModel(
    val optionId: String,
    val actionType: String,
    val purchaseAmountRp: Long,
    val purchaseDate: String,
    val deferredGoalIds: List<String>,
    val conservativeMinBalanceRp: Long,
    val scheduledMinBalanceRp: Long,
    val delayedMinBalanceRp: Long,
    val conditions: List<String>,
    val summary: String,
    val projection: DigitalTwinChartModel?
)

data class MutationDraftOperationModel(
    val operation: String,
    val previewLabel: String,
    val balanceDeltaRp: Long,
    val duplicateWarning: Boolean,
    val params: JsonObject
)

data class MutationDraftPayloadModel(
    val signature: String,
    val rationaleSummary: String,
    val operations: List<MutationDraftOperationModel>
)

data class ParsedApiError(
    val statusCode: Int?,
    val code: String?,
    val detail: String?,
    val firstBreachDate: String? = null,
    val maxShortfallRp: Long = 0L,
    val baseline: DigitalTwinChartModel? = null,
    val runId: String? = null
)

fun parseDigitalTwinChart(obj: JsonObject): DigitalTwinChartModel? {
    val scenariosObj = obj["scenarios"] as? JsonObject ?: return null
    val parsedScenarios = mutableMapOf<String, ScenarioProjectionModel>()
    for ((name, rawScenario) in scenariosObj) {
        val scObj = rawScenario as? JsonObject ?: continue
        val pointsArr = scObj["points"] as? JsonArray ?: JsonArray(emptyList())
        val points = pointsArr.mapNotNull { el ->
            val pObj = el as? JsonObject ?: return@mapNotNull null
            DailyPointModel(
                date = pObj.stringVal("date") ?: return@mapNotNull null,
                dayIndex = pObj.intVal("day_index") ?: return@mapNotNull null,
                incomeRp = pObj.longVal("income_rp") ?: 0L,
                outflowRp = pObj.longVal("outflow_rp") ?: 0L,
                purchaseRp = pObj.longVal("purchase_rp") ?: 0L,
                endBalanceRp = pObj.longVal("end_balance_rp") ?: return@mapNotNull null,
                belowReserve = pObj.boolVal("below_reserve") ?: false
            )
        }
        val minBal = scObj.longVal("min_balance_rp")
            ?: points.minOfOrNull { it.endBalanceRp }
            ?: 0L
        val firstBreachDate = scObj.stringVal("first_breach_date")
        val firstBreachBalance = scObj.longVal("first_breach_balance_rp")
        val maxShortfall = scObj.longVal("max_shortfall_rp") ?: 0L
        val isSafe = scObj.boolVal("is_safe") ?: (firstBreachDate == null)
        parsedScenarios[name] = ScenarioProjectionModel(
            scenario = name,
            isSafe = isSafe,
            minBalanceRp = minBal,
            firstBreachDate = firstBreachDate,
            firstBreachBalanceRp = firstBreachBalance,
            maxShortfallRp = maxShortfall,
            points = points
        )
    }
    if (parsedScenarios.isEmpty()) return null
    val today = obj.stringVal("today")
        ?: parsedScenarios.values.firstOrNull()?.points?.firstOrNull()?.date
        ?: DateFormatter.toApiDate(DateFormatter.todayJakarta())
    val horizonDays = obj.intVal("horizon_days")
        ?: parsedScenarios.values.firstOrNull()?.points?.size
        ?: 14
    return DigitalTwinChartModel(
        today = today,
        horizonDays = horizonDays,
        actualBalanceRp = obj.longVal("actual_balance_rp") ?: 0L,
        reserveRp = obj.longVal("reserve_rp") ?: 0L,
        scenarios = parsedScenarios
    )
}

fun parseProposalOptions(rawOptions: List<JsonObject>): List<ProposalOptionModel> {
    return rawOptions.mapNotNull { obj ->
        val optionId = obj.stringVal("option_id") ?: return@mapNotNull null
        val actionType = obj.stringVal("action_type") ?: "keep"
        val purchaseAmountRp = obj.longVal("purchase_amount_rp") ?: 0L
        val purchaseDate = obj.stringVal("purchase_date") ?: DateFormatter.toApiDate(DateFormatter.todayJakarta())
        val deferredIds = (obj["deferred_goal_ids"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: emptyList()
        val conditions = (obj["conditions"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: emptyList()
        val projection = (obj["projection"] as? JsonObject)?.let(::parseDigitalTwinChart)
        ProposalOptionModel(
            optionId = optionId,
            actionType = actionType,
            purchaseAmountRp = purchaseAmountRp,
            purchaseDate = purchaseDate,
            deferredGoalIds = deferredIds,
            conservativeMinBalanceRp = obj.longVal("conservative_min_balance_rp")
                ?: projection?.conservative?.minBalanceRp
                ?: 0L,
            scheduledMinBalanceRp = obj.longVal("scheduled_min_balance_rp")
                ?: projection?.scheduled?.minBalanceRp
                ?: 0L,
            delayedMinBalanceRp = obj.longVal("delayed_min_balance_rp")
                ?: projection?.delayed?.minBalanceRp
                ?: 0L,
            conditions = conditions,
            summary = obj.stringVal("summary").orEmpty(),
            projection = projection
        )
    }
}

fun parseMutationDraftPayload(obj: JsonObject?): MutationDraftPayloadModel? {
    if (obj == null) return null
    val signature = obj.stringVal("signature")?.takeIf { it.isNotBlank() } ?: return null
    val rationaleSummary = obj.stringVal("rationale_summary").orEmpty()
    val rawOperations = obj["operations"] as? JsonArray ?: return null
    val operations = rawOperations.mapNotNull { el ->
        val opObj = el as? JsonObject ?: return@mapNotNull null
        val operation = opObj.stringVal("operation")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        MutationDraftOperationModel(
            operation = operation,
            previewLabel = opObj.stringVal("preview_label")?.takeIf { it.isNotBlank() } ?: operation,
            balanceDeltaRp = opObj.longVal("balance_delta_rp") ?: 0L,
            duplicateWarning = opObj.boolVal("duplicate_warning") ?: false,
            params = (opObj["params"] as? JsonObject) ?: JsonObject(emptyMap())
        )
    }
    if (operations.isEmpty()) return null
    return MutationDraftPayloadModel(
        signature = signature,
        rationaleSummary = rationaleSummary,
        operations = operations
    )
}

fun parseApiError(error: Throwable): ParsedApiError {
    if (error !is HttpException) {
        return ParsedApiError(
            statusCode = null,
            code = null,
            detail = error.message
        )
    }
    val rawBody = runCatching { error.response()?.errorBody()?.string() }.getOrNull().orEmpty()
    if (rawBody.isBlank()) {
        return ParsedApiError(statusCode = error.code(), code = null, detail = error.message())
    }
    val obj = runCatching { ERROR_JSON.parseToJsonElement(rawBody).jsonObject }.getOrNull()
        ?: return ParsedApiError(statusCode = error.code(), code = null, detail = error.message())
    // Backend errors.py meratakan field extra di root JSON; dukung juga objek details bila ada.
    val detailsObj = obj["details"] as? JsonObject
    val baselineObj = (obj["baseline"] as? JsonObject) ?: (detailsObj?.get("baseline") as? JsonObject)
    return ParsedApiError(
        statusCode = error.code(),
        code = obj.stringVal("code"),
        detail = obj.stringVal("detail"),
        firstBreachDate = obj.stringVal("first_breach_date") ?: detailsObj?.stringVal("first_breach_date"),
        maxShortfallRp = obj.longVal("max_shortfall_rp") ?: detailsObj?.longVal("max_shortfall_rp") ?: 0L,
        baseline = baselineObj?.let(::parseDigitalTwinChart),
        runId = obj.stringVal("run_id") ?: detailsObj?.stringVal("run_id")
    )
}

fun computeRiskBadge(
    hasData: Boolean,
    chart: DigitalTwinChartModel?,
    hasWatchdogAlert: Boolean
): RiskBadgeKind {
    if (!hasData) return RiskBadgeKind.INSUFFICIENT_DATA
    val cons = chart?.conservative
    if (cons != null && !cons.isSafe) return RiskBadgeKind.DEFICIT
    if (hasWatchdogAlert) return RiskBadgeKind.WARNING
    if (cons == null) return RiskBadgeKind.INSUFFICIENT_DATA
    return RiskBadgeKind.SAFE
}

private fun JsonObject.stringVal(key: String): String? {
    val prim = this[key] as? JsonPrimitive ?: return null
    val content = prim.contentOrNull ?: return null
    return if (content == "null") null else content
}

private fun JsonObject.intVal(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.longVal(key: String): Long? =
    (this[key] as? JsonPrimitive)?.longOrNull

private fun JsonObject.boolVal(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull
