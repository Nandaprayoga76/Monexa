"""Definisi 8 tool agen terikat server dan penandatanganan HMAC untuk opsi rencana serta draf mutasi."""

from __future__ import annotations

import datetime
import hashlib
import hmac
import json
import re
from collections.abc import Callable
from datetime import date, timedelta
from typing import Any
from uuid import UUID, uuid4

from django.conf import settings
from django.db import transaction
from django.db.models import Count, Q, Sum

import engine
import scrubber
from core.llm.types import ToolSpec
from core.models import (
    AccountProfile,
    AgendaEvent,
    AgendaOccurrenceRealization,
    FeedbackLog,
    Proposal,
    SavedPlan,
    SavingsGoal,
    Transaction,
    User,
)
from core.schemas import BIGINT_MAX, BIGINT_MIN
from core.services import (
    DEFAULT_HORIZON_DAYS,
    PROPOSAL_TTL_MINUTES,
    _format_rp,
    _lock_profile,
    prefers_keep_purchase,
)

CORE_TOOL_NAMES: tuple[str, ...] = (
    "get_cashflow_overview",
    "query_ledger",
    "query_agenda",
    "check_goal_feasibility",
    "get_conflicts",
    "compare_alternatives",
    "prepare_proposal",
    "draft_mutation",
)
CORE_TOOL_NAME_SET = frozenset(CORE_TOOL_NAMES)

ALLOWED_MUTATION_OPERATIONS: tuple[str, ...] = (
    "add_transaction",
    "update_transaction",
    "delete_transaction",
    "add_agenda_event",
    "update_agenda_event",
    "delete_agenda_event",
    "realize_agenda_event",
    "add_goal",
    "update_goal",
    "delete_goal",
    "contribute_goal",
    "update_profile",
)
ALLOWED_MUTATION_OPERATION_SET = frozenset(ALLOWED_MUTATION_OPERATIONS)

ALLOWED_TX_TYPES = frozenset({"income", "expense"})
ALLOWED_AGENDA_KINDS = frozenset({"bill", "essential", "income_fixed", "income_uncertain"})
ALLOWED_GOAL_ICONS = frozenset({"camera", "target", "plane", "laptop", "shield", "bag"})

MAX_OVERVIEW_ITEMS = 10
MAX_LEDGER_ROWS = 25
MAX_AGENDA_OCCURRENCES = 40
MAX_TOP_CATEGORIES = 3
MAX_RATIONALE_CHARS = 300
MAX_DRAFT_OPERATIONS = 10
MAX_TITLE_CHARS = 200
MAX_CATEGORY_CHARS = 64
MAX_NOTE_CHARS = 1000
MAX_DISPLAY_NAME_CHARS = 150
MAX_ICON_CHARS = 32
DEFAULT_AGENDA_LOOKAHEAD_DAYS = 30

SIGNED_OPTION_PREFIX = "opt_"
SIGNED_DRAFT_PREFIX = "draft_"

_TIME_STR_RE = re.compile(r"^([01]\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?$")

TOOL_SPECS: tuple[ToolSpec, ...] = (
    ToolSpec(
        name="get_cashflow_overview",
        description=(
            "Return current actual balance, reserve, active daily cap, safe_to_spend_rp, "
            "3-scenario baseline projection summary, upcoming obligations/incomes, and active goals "
            "(all item titles scrubbed)."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "horizon_days": {
                    "type": "integer",
                    "enum": list(engine.ALLOWED_HORIZONS),
                    "description": "Projection horizon in days (14, 30, 60, or 90). Defaults to 14.",
                },
            },
            "required": [],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="query_ledger",
        description=(
            "Search and aggregate realized transactions by date range, type, category, keyword, "
            "or transaction_id. Keyword matching runs locally in SQL; returned titles are scrubbed "
            "and private notes are never returned."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "date_from": {
                    "type": "string",
                    "description": "Optional start date YYYY-MM-DD (inclusive).",
                },
                "date_to": {
                    "type": "string",
                    "description": "Optional end date YYYY-MM-DD (inclusive).",
                },
                "tx_type": {
                    "type": "string",
                    "enum": ["income", "expense"],
                    "description": "Optional transaction type filter.",
                },
                "category": {
                    "type": "string",
                    "description": "Optional category filter.",
                },
                "keyword": {
                    "type": "string",
                    "description": "Optional keyword matched locally in SQL across title, category, and note.",
                },
                "transaction_id": {
                    "type": "string",
                    "description": "Optional specific transaction UUID.",
                },
            },
            "required": [],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="query_agenda",
        description=(
            "List expanded recurring agenda occurrences within a date range using repeat rules "
            "and per-date realization status. Returned titles are scrubbed."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "date_from": {
                    "type": "string",
                    "description": "Optional start date YYYY-MM-DD. Defaults to today.",
                },
                "date_to": {
                    "type": "string",
                    "description": "Optional end date YYYY-MM-DD. Defaults to today + 30 days.",
                },
                "kind": {
                    "type": "string",
                    "enum": ["bill", "essential", "income_fixed", "income_uncertain"],
                    "description": "Optional agenda kind filter.",
                },
                "include_realized": {
                    "type": "boolean",
                    "description": "Whether to include already realized occurrences. Defaults to false.",
                },
            },
            "required": [],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="check_goal_feasibility",
        description=(
            "Evaluate savings goal realism from historical transaction habits using pure integer math. "
            "Pass goal_id to analyze one goal, or omit to evaluate all goals."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "goal_id": {
                    "type": "string",
                    "description": "Optional savings goal UUID.",
                },
                "lookback_days": {
                    "type": "integer",
                    "enum": list(engine.FEASIBILITY_LOOKBACK_DAYS),
                    "description": "Habit lookback window in days (7, 14, or 30).",
                },
            },
            "required": [],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="get_conflicts",
        description=(
            "Run the deterministic 3-scenario Digital Twin projection to detect whether a baseline "
            "situation (purchase_amount_rp=0) or hypothetical purchase breaches the minimum reserve."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "purchase_amount_rp": {
                    "type": "integer",
                    "description": "Non-negative Rupiah amount (0 checks baseline deficit without extra purchase).",
                },
                "purchase_date": {
                    "type": "string",
                    "description": "Planned purchase date in YYYY-MM-DD (Asia/Jakarta). Defaults to today.",
                },
                "horizon_days": {
                    "type": "integer",
                    "enum": list(engine.ALLOWED_HORIZONS),
                    "description": "Projection horizon in days (14, 30, 60, or 90). Defaults to 14.",
                },
            },
            "required": [],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="compare_alternatives",
        description=(
            "Search up to 256 flexible goal deferral combinations crossed with purchase adjustments "
            "(keep, cap, delay_7, delay_14, wait) and return up to 3 conservative-safe options with "
            "server-signed option_id values. Use purchase_amount_rp=0 for baseline deficit recovery."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "purchase_amount_rp": {
                    "type": "integer",
                    "description": "Non-negative Rupiah amount (0 runs baseline deficit recovery).",
                },
                "purchase_date": {
                    "type": "string",
                    "description": "Planned purchase date in YYYY-MM-DD (Asia/Jakarta). Defaults to today.",
                },
                "horizon_days": {
                    "type": "integer",
                    "enum": list(engine.ALLOWED_HORIZONS),
                    "description": "Projection horizon in days (14, 30, 60, or 90). Defaults to 14.",
                },
                "user_constraint": {
                    "type": "string",
                    "description": "Optional user preference constraint (will be scrubbed).",
                },
            },
            "required": [],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="prepare_proposal",
        description=(
            "Lock verified option_id values returned by compare_alternatives in this exact run "
            "into a pending human-approval plan proposal. Never modifies actual balance."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "option_ids": {
                    "type": "array",
                    "items": {"type": "string"},
                    "minItems": 1,
                    "maxItems": 3,
                    "description": "Exact server-signed option_id values from compare_alternatives.",
                },
                "rationale_summary": {
                    "type": "string",
                    "description": "Short grounded summary explaining the trade-offs (no PII, no code).",
                },
            },
            "required": ["option_ids", "rationale_summary"],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="draft_mutation",
        description=(
            "Stage 1 to 10 allowlisted local CRUD mutation drafts (transactions, agenda events, "
            "savings goals, goal contributions, or profile settings) into an HMAC-signed pending "
            "mutation_draft proposal for explicit human confirmation. Never commits financial rows."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "operations": {
                    "type": "array",
                    "minItems": 1,
                    "maxItems": MAX_DRAFT_OPERATIONS,
                    "items": {
                        "type": "object",
                        "properties": {
                            "operation": {
                                "type": "string",
                                "enum": list(ALLOWED_MUTATION_OPERATIONS),
                                "description": "Allowlisted MutateOperation name.",
                            },
                            "params": {
                                "type": "object",
                                "description": (
                                    "Operation-specific MutateIn fields (excluding operation and expected_version)."
                                ),
                            },
                        },
                        "required": ["operation", "params"],
                    },
                    "description": "List of 1..10 local mutation operations to stage for confirmation.",
                },
                "rationale_summary": {
                    "type": "string",
                    "description": "Short explanation of the staged changes (no PII, no code).",
                },
            },
            "required": ["operations", "rationale_summary"],
            "additionalProperties": False,
        },
    ),
)


class ToolGuardError(Exception):
    """Dilempar saat LLM mengirim nama tool tak dikenal, argumen cacat, akses silang akun, atau tanda tangan palsu."""

    def __init__(self, code: str, detail: str) -> None:
        super().__init__(detail)
        self.code = code
        self.detail = detail


def _require_non_bool_int(
    raw: Any,
    field: str,
    *,
    min_value: int | None = None,
    max_value: int | None = None,
) -> int:
    # bool merupakan subclass int di Python sehingga wajib ditolak secara eksplisit.
    if isinstance(raw, bool) or not isinstance(raw, int):
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be an integer.")
    if raw < BIGINT_MIN or raw > BIGINT_MAX:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} exceeds BIGINT bounds.")
    if min_value is not None and raw < min_value:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be >= {min_value}.")
    if max_value is not None and raw > max_value:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be <= {max_value}.")
    return raw


def _require_positive_int(raw: Any, field: str) -> int:
    return _require_non_bool_int(raw, field, min_value=1, max_value=BIGINT_MAX)


def _require_non_negative_int(raw: Any, field: str) -> int:
    return _require_non_bool_int(raw, field, min_value=0, max_value=BIGINT_MAX)


def _require_horizon(raw: Any) -> int:
    if isinstance(raw, bool) or not isinstance(raw, int) or raw not in engine.ALLOWED_HORIZONS:
        raise ToolGuardError(
            "INVALID_ARGUMENT",
            f"horizon_days must be one of {engine.ALLOWED_HORIZONS}.",
        )
    return raw


def _clamp_lookback_days(raw: Any, default_days: int) -> int:
    fallback = default_days if default_days in engine.FEASIBILITY_LOOKBACK_DAYS else 14
    if raw is None:
        return fallback
    val = _require_non_bool_int(raw, "lookback_days", min_value=1, max_value=365)
    if val <= 10:
        return 7
    if val <= 21:
        return 14
    return 30


def _parse_iso_date(raw: Any, field: str) -> date:
    if not isinstance(raw, str) or not raw.strip():
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a YYYY-MM-DD string.")
    try:
        return date.fromisoformat(raw.strip())
    except ValueError as exc:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a valid YYYY-MM-DD date.") from exc


def _require_future_or_today_date(raw: Any, today: date, field: str) -> date:
    parsed = _parse_iso_date(raw, field)
    if parsed < today:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} cannot be before today.")
    return parsed


def _require_past_or_today_date(raw: Any, today: date, field: str) -> date:
    parsed = _parse_iso_date(raw, field)
    if parsed > today:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} cannot be after today.")
    return parsed


def _parse_time_str(raw: Any, field: str = "tx_time") -> tuple[datetime.time, str]:
    if not isinstance(raw, str) or not raw.strip():
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be HH:MM or HH:MM:SS.")
    match = _TIME_STR_RE.match(raw.strip())
    if not match:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be HH:MM or HH:MM:SS.")
    hh, mm, ss = int(match.group(1)), int(match.group(2)), int(match.group(3) or "0")
    t = datetime.time(hh, mm, ss)
    return t, t.strftime("%H:%M:%S")


def _parse_uuid(raw: Any, field: str) -> UUID:
    if not isinstance(raw, str) or not raw.strip():
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a valid UUID string.")
    try:
        return UUID(raw.strip())
    except ValueError as exc:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a valid UUID string.") from exc


def _require_str(
    raw: Any,
    field: str,
    *,
    max_len: int,
    allow_empty: bool = False,
) -> str:
    if not isinstance(raw, str):
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a string.")
    cleaned = raw.strip()
    if not allow_empty and not cleaned:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must not be empty.")
    if len(cleaned) > max_len:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} exceeds maximum length of {max_len}.")
    return cleaned


def _require_bool(raw: Any, field: str) -> bool:
    if not isinstance(raw, bool):
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a boolean.")
    return raw


def _parse_repeat_rule_param(raw: Any) -> dict[str, Any]:
    if raw is None:
        return {"preset": "none"}
    if not isinstance(raw, dict):
        raise ToolGuardError("INVALID_ARGUMENT", "repeat_rule must be an object.")
    try:
        parsed = engine.parse_repeat_rule(raw)
    except ValueError as exc:
        raise ToolGuardError("INVALID_ARGUMENT", f"Invalid repeat_rule: {exc}") from exc
    return parsed.to_dict()


def _compute_dedup_hash(
    user_id: UUID,
    tx_type: str,
    amount_rp: int,
    category: str,
    tx_date: date,
    title: str,
    note: str,
) -> str:
    raw = (
        f"{user_id}|{tx_type}|{amount_rp}|{category.strip().lower()}|"
        f"{tx_date.isoformat()}|{title.strip().lower()}|{note.strip().lower()}"
    )
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def _to_engine_transactions(txs: list[Transaction]) -> list[engine.Transaction]:
    return [
        engine.Transaction(
            tx_type=tx.tx_type,
            amount_rp=tx.amount_rp,
            tx_date=tx.tx_date,
            category=tx.category,
        )
        for tx in txs
    ]


def _load_realized_dates_map(user: User) -> dict[UUID, tuple[date, ...]]:
    grouped: dict[UUID, list[date]] = {}
    rows = AgendaOccurrenceRealization.objects.filter(user=user).values_list(
        "agenda_event_id", "occurrence_date"
    )
    for event_id, occ_date in rows:
        grouped.setdefault(event_id, []).append(occ_date)
    return {eid: tuple(sorted(dates)) for eid, dates in grouped.items()}


def _to_engine_events(
    events: list[AgendaEvent],
    realized_map: dict[UUID, tuple[date, ...]],
) -> list[engine.AgendaEvent]:
    # Allowlist ketat: hanya field numerik/tanggal/kode/aturan pengulangan tanpa title/note/PII.
    return [
        engine.AgendaEvent(
            id=str(ev.id),
            kind=ev.kind,
            amount_rp=ev.amount_rp,
            due_date=ev.due_date,
            priority=ev.priority,
            repeat_rule=engine.parse_repeat_rule(ev.repeat_rule),
            realized_dates=realized_map.get(ev.id, ()),
        )
        for ev in events
    ]


def _to_engine_goals(
    goals: list[SavingsGoal],
    *,
    include_scrubbed_title: bool = False,
    user: User | None = None,
) -> list[engine.SavingsGoal]:
    result: list[engine.SavingsGoal] = []
    for g in goals:
        safe_title = (
            scrubber.scrub_title(g.title, username=user.username, display_name=user.display_name)
            if include_scrubbed_title and user is not None
            else ""
        )
        result.append(
            engine.SavingsGoal(
                id=str(g.id),
                target_rp=g.target_rp,
                saved_rp=g.saved_rp,
                due_date=g.due_date,
                priority=g.priority,
                deferred_until=g.deferred_until,
                title=safe_title,
            )
        )
    return result


def _get_active_cap_rp(user: User, today: date) -> int | None:
    plan = (
        SavedPlan.objects.filter(
            user=user,
            action_type="cap",
            is_active=True,
            target_date=today,
        )
        .order_by("-applied_at")
        .first()
    )
    return int(plan.cap_rp) if plan is not None and plan.cap_rp is not None else None


def _load_rejection_penalties(user: User, *, use_history: bool = True) -> dict[str, float]:
    if not use_history:
        return {}
    rows = (
        FeedbackLog.objects.filter(user=user, decision="reject")
        .values("strategy_type")
        .annotate(count=Count("id"))
    )
    return {str(row["strategy_type"]): float(row["count"]) for row in rows}


def sign_option_id(engine_option_id: str, run_id: UUID, state_version: int) -> str:
    """Hasilkan option_id bertanda tangan HMAC (<= 37 karakter, muat di SavedPlan.option_id)."""
    secret = settings.SECRET_KEY.encode("utf-8")
    message = f"{run_id}|{state_version}|{engine_option_id}".encode("utf-8")
    sig = hmac.new(secret, message, hashlib.sha256).hexdigest()[:16]
    return f"{SIGNED_OPTION_PREFIX}{engine_option_id[:16]}_{sig}"


def verify_signed_option_id(
    signed_id: str,
    engine_option_id: str,
    run_id: UUID,
    state_version: int,
) -> bool:
    if not isinstance(signed_id, str):
        return False
    expected = sign_option_id(engine_option_id, run_id, state_version)
    return hmac.compare_digest(signed_id, expected)


def sign_mutation_draft(
    operations: list[dict[str, Any]],
    user_id: UUID,
    proposal_id: UUID,
    run_id: UUID,
    state_version: int,
) -> str:
    """Hasilkan tanda tangan HMAC-SHA256 atas payload kanonis draf terikat user, proposal, run, dan versi."""
    secret = settings.SECRET_KEY.encode("utf-8")
    canonical = json.dumps(operations, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    message = f"draft|{user_id}|{proposal_id}|{run_id}|{state_version}|{canonical}".encode("utf-8")
    sig = hmac.new(secret, message, hashlib.sha256).hexdigest()[:32]
    return f"{SIGNED_DRAFT_PREFIX}{sig}"


def verify_mutation_draft(
    signature: str,
    operations: list[dict[str, Any]],
    user_id: UUID,
    proposal_id: UUID,
    run_id: UUID,
    state_version: int,
) -> bool:
    if not isinstance(signature, str):
        return False
    expected = sign_mutation_draft(operations, user_id, proposal_id, run_id, state_version)
    return hmac.compare_digest(signature, expected)


def _compact_option_summary(option_dict: dict[str, Any]) -> dict[str, Any]:
    """Kembalikan ringkasan opsi bebas PII tanpa array titik harian panjang ke konteks LLM."""
    return {
        "option_id": option_dict["option_id"],
        "action_type": option_dict["action_type"],
        "purchase_amount_rp": option_dict["purchase_amount_rp"],
        "purchase_date": option_dict["purchase_date"],
        "deferred_goal_count": len(option_dict.get("deferred_goal_ids", [])),
        "conservative_min_balance_rp": option_dict["conservative_min_balance_rp"],
        "scheduled_min_balance_rp": option_dict["scheduled_min_balance_rp"],
        "delayed_min_balance_rp": option_dict["delayed_min_balance_rp"],
        "conditions": list(option_dict.get("conditions", [])),
        "summary": option_dict["summary"],
    }


def _compact_baseline_summary(baseline: engine.DigitalTwinResult) -> dict[str, Any]:
    scenarios_summary: dict[str, dict[str, Any]] = {}
    for name, proj in baseline.scenarios.items():
        scenarios_summary[name] = {
            "is_safe": proj.is_safe,
            "min_balance_rp": proj.min_balance_rp,
            "first_breach_date": proj.first_breach_date.isoformat() if proj.first_breach_date else None,
            "first_breach_balance_rp": proj.first_breach_balance_rp,
            "max_shortfall_rp": proj.max_shortfall_rp,
        }
    return {
        "today": baseline.today.isoformat(),
        "horizon_days": baseline.horizon_days,
        "actual_balance_rp": baseline.actual_balance_rp,
        "reserve_rp": baseline.reserve_rp,
        "scenarios": scenarios_summary,
    }


class AgentToolRuntime:
    """Pelaksana 8 tool inti dengan konteks akun/versi yang disuntikkan secara ketat oleh server."""

    def __init__(
        self,
        *,
        user: User,
        run_id: UUID,
        state_version: int,
        today: date,
        on_step: Callable[[dict[str, Any], dict[str, Any] | None], None] | None = None,
    ) -> None:
        self._user = user
        self._run_id = run_id
        self._state_version = state_version
        self._today = today
        self._on_step = on_step

        self.trace_steps: list[dict[str, Any]] = []
        self.latest_chart_json: dict[str, Any] | None = None
        self.latest_resolution: engine.ResolutionResult | None = None
        self.latest_feasibility: engine.GoalFeasibilitySummary | None = None
        self.latest_purchase: tuple[int, date, int] | None = None
        self.verified_options_by_id: dict[str, tuple[str, dict[str, Any]]] = {}
        self.created_proposal: Proposal | None = None

    def _scrub_title(self, raw_title: str) -> str:
        return scrubber.scrub_title(
            raw_title or "",
            username=self._user.username,
            display_name=self._user.display_name,
        )

    def _scrub_text(self, raw_text: str) -> str:
        return scrubber.scrub_text(
            raw_text or "",
            username=self._user.username,
            display_name=self._user.display_name,
        )

    def _emit_step(
        self,
        step: str,
        status: str,
        summary: str,
        chart_json: dict[str, Any] | None = None,
    ) -> None:
        entry = {
            "step": step,
            "status": status,
            "summary": summary,
        }
        self.trace_steps.append(entry)
        if chart_json is not None:
            self.latest_chart_json = chart_json
        if self._on_step is not None:
            self._on_step(entry, chart_json)

    def _load_snapshot(
        self,
    ) -> tuple[
        AccountProfile,
        int,
        list[Transaction],
        list[AgendaEvent],
        dict[UUID, tuple[date, ...]],
        list[SavingsGoal],
    ]:
        profile = AccountProfile.objects.filter(user=self._user).first()
        if profile is None:
            profile, _ = AccountProfile.objects.get_or_create(user=self._user)
        if profile.version != self._state_version:
            raise ToolGuardError("STALE_VERSION", "Account state version changed during agent run.")
        txs = list(Transaction.objects.filter(user=self._user))
        events = list(AgendaEvent.objects.filter(user=self._user))
        realized_map = _load_realized_dates_map(self._user)
        goals = list(SavingsGoal.objects.filter(user=self._user).order_by("due_date", "priority"))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
            as_of=self._today,
        )
        return profile, actual_balance_rp, txs, events, realized_map, goals

    def execute(self, tool_name: str, arguments: dict[str, Any]) -> dict[str, Any]:
        if tool_name not in CORE_TOOL_NAME_SET:
            raise ToolGuardError("UNKNOWN_TOOL", f"Tool '{tool_name}' is not allowed.")
        if not isinstance(arguments, dict):
            raise ToolGuardError("INVALID_ARGUMENT", "Tool arguments must be a JSON object.")

        if tool_name == "get_cashflow_overview":
            return self._get_cashflow_overview(arguments)
        if tool_name == "query_ledger":
            return self._query_ledger(arguments)
        if tool_name == "query_agenda":
            return self._query_agenda(arguments)
        if tool_name == "check_goal_feasibility":
            return self._check_goal_feasibility(arguments)
        if tool_name == "get_conflicts":
            return self._get_conflicts(arguments)
        if tool_name == "compare_alternatives":
            return self._compare_alternatives(arguments)
        if tool_name == "prepare_proposal":
            return self._prepare_proposal(arguments)
        return self._draft_mutation(arguments)

    def _get_cashflow_overview(self, args: dict[str, Any]) -> dict[str, Any]:
        horizon_days = _require_horizon(args.get("horizon_days", DEFAULT_HORIZON_DAYS))
        profile, actual_balance_rp, _txs, events, realized_map, goals = self._load_snapshot()
        engine_events = _to_engine_events(events, realized_map)
        engine_goals = _to_engine_goals(goals)
        baseline = engine.project_digital_twin(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=engine_events,
            today=self._today,
            horizon_days=horizon_days,
            goals=engine_goals,
        )
        active_cap_rp = _get_active_cap_rp(self._user, self._today)
        safe_to_spend_rp = engine.compute_safe_to_spend(baseline, active_cap_rp)

        range_end = self._today + timedelta(days=horizon_days - 1)
        upcoming_items: list[dict[str, Any]] = []
        for ev, eng_ev in zip(events, engine_events):
            occs = engine.expand_agenda_occurrences(
                eng_ev,
                range_start=self._today,
                range_end=range_end,
                realized_dates=realized_map.get(ev.id, ()),
                include_overdue=True,
            )
            for occ in occs:
                if occ.realized:
                    continue
                upcoming_items.append(
                    {
                        "event_id": str(ev.id),
                        "title": self._scrub_title(ev.title),
                        "kind": ev.kind,
                        "amount_rp": ev.amount_rp,
                        "occurrence_date": occ.due_date.isoformat(),
                        "priority": ev.priority,
                        "overdue": occ.due_date < self._today,
                    }
                )
        upcoming_items.sort(key=lambda item: (item["occurrence_date"], -int(item["priority"]), item["event_id"]))
        upcoming_items = upcoming_items[:MAX_OVERVIEW_ITEMS]

        active_goals_out: list[dict[str, Any]] = []
        for g in goals:
            remaining_rp = max(0, g.target_rp - g.saved_rp)
            if remaining_rp <= 0:
                continue
            active_goals_out.append(
                {
                    "goal_id": str(g.id),
                    "title": self._scrub_title(g.title),
                    "target_rp": g.target_rp,
                    "saved_rp": g.saved_rp,
                    "remaining_rp": remaining_rp,
                    "due_date": g.due_date.isoformat(),
                    "priority": g.priority,
                    "deferred_until": g.deferred_until.isoformat() if g.deferred_until else None,
                }
            )
        active_goals_out = active_goals_out[:MAX_OVERVIEW_ITEMS]

        cons = baseline.scenarios["conservative"]
        summary = (
            f"Balance {_format_rp(actual_balance_rp)}, reserve {_format_rp(profile.reserve_rp)}, "
            f"safe to spend {_format_rp(safe_to_spend_rp)}"
            + (
                f"; conservative shortfall {_format_rp(cons.max_shortfall_rp)} on {cons.first_breach_date.isoformat()}."
                if cons.first_breach_date
                else "."
            )
        )
        self._emit_step("get_cashflow_overview", "completed", summary, chart_json=baseline.to_dict())
        return {
            "actual_balance_rp": actual_balance_rp,
            "reserve_rp": profile.reserve_rp,
            "active_cap_rp": active_cap_rp,
            "safe_to_spend_rp": safe_to_spend_rp,
            "use_history": bool(profile.use_history),
            "behavior_period_days": int(profile.behavior_period_days),
            "baseline": _compact_baseline_summary(baseline),
            "upcoming_items": upcoming_items,
            "active_goals": active_goals_out,
        }

    def _query_ledger(self, args: dict[str, Any]) -> dict[str, Any]:
        profile, _actual_balance_rp, _txs, _events, _realized_map, _goals = self._load_snapshot()
        raw_tx_id = args.get("transaction_id")
        if raw_tx_id is not None:
            tx_uuid = _parse_uuid(raw_tx_id, "transaction_id")
            target_tx = Transaction.objects.filter(id=tx_uuid).first()
            if target_tx is None:
                raise ToolGuardError("NOT_FOUND", "Transaction not found.")
            if target_tx.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot access another account's transaction.")
            qs = Transaction.objects.filter(user=self._user, id=tx_uuid)
            date_from = target_tx.tx_date
            date_to = target_tx.tx_date
            lookback_days = int(profile.behavior_period_days)
        else:
            lookback_days = _clamp_lookback_days(None, int(profile.behavior_period_days))
            date_from = (
                _parse_iso_date(args["date_from"], "date_from")
                if args.get("date_from") is not None
                else self._today - timedelta(days=lookback_days - 1)
            )
            date_to = (
                _parse_iso_date(args["date_to"], "date_to")
                if args.get("date_to") is not None
                else self._today
            )
            if date_from > date_to:
                raise ToolGuardError("INVALID_ARGUMENT", "date_from cannot be after date_to.")
            qs = Transaction.objects.filter(
                user=self._user,
                tx_date__gte=date_from,
                tx_date__lte=date_to,
            )

        raw_tx_type = args.get("tx_type")
        if raw_tx_type is not None:
            if not isinstance(raw_tx_type, str) or raw_tx_type not in ALLOWED_TX_TYPES:
                raise ToolGuardError("INVALID_ARGUMENT", "tx_type must be 'income' or 'expense'.")
            qs = qs.filter(tx_type=raw_tx_type)

        raw_category = args.get("category")
        if raw_category is not None:
            cat = _require_str(raw_category, "category", max_len=MAX_CATEGORY_CHARS)
            qs = qs.filter(category__iexact=cat)

        raw_keyword = args.get("keyword")
        if raw_keyword is not None:
            kw = _require_str(raw_keyword, "keyword", max_len=100)
            # Pencarian keyword berjalan lokal di SQL tanpa pernah mengembalikan kolom note ke LLM.
            qs = qs.filter(
                Q(title__icontains=kw) | Q(category__icontains=kw) | Q(note__icontains=kw)
            )

        matched_count = qs.count()
        total_income_rp = int(qs.filter(tx_type="income").aggregate(total=Sum("amount_rp"))["total"] or 0)
        total_expense_rp = int(qs.filter(tx_type="expense").aggregate(total=Sum("amount_rp"))["total"] or 0)

        rows_qs = qs.order_by("-tx_date", "-tx_time", "-created_at")[:MAX_LEDGER_ROWS]
        # Allowlist ketat: title dan category disamarkan, kolom note tidak pernah dikirim ke LLM.
        rows = [
            {
                "transaction_id": str(tx.id),
                "tx_type": tx.tx_type,
                "title": self._scrub_title(tx.title),
                "category": self._scrub_title(tx.category),
                "amount_rp": tx.amount_rp,
                "tx_date": tx.tx_date.isoformat(),
                "tx_time": tx.tx_time.strftime("%H:%M"),
                "goal_id": str(tx.goal_id) if tx.goal_id else None,
            }
            for tx in rows_qs
        ]

        if profile.use_history:
            top_rows = list(
                qs.filter(tx_type="expense")
                .values("category")
                .annotate(total_rp=Sum("amount_rp"))
                .order_by("-total_rp", "category")[:MAX_TOP_CATEGORIES]
            )
            top_categories = [
                {"category": self._scrub_title(str(row["category"])), "total_rp": int(row["total_rp"] or 0)}
                for row in top_rows
            ]
            penalties = _load_rejection_penalties(self._user, use_history=True)
        else:
            top_categories = []
            penalties = {}

        top_label = top_categories[0]["category"] if top_categories else "none"
        summary = (
            f"Matched {matched_count} transaction(s) ({date_from.isoformat()}..{date_to.isoformat()}); "
            f"income {_format_rp(total_income_rp)}, expense {_format_rp(total_expense_rp)}"
            + (f" (top: {top_label})." if profile.use_history else " (history disabled).")
        )
        self._emit_step("query_ledger", "completed", summary)
        return {
            "date_from": date_from.isoformat(),
            "date_to": date_to.isoformat(),
            "use_history": bool(profile.use_history),
            "behavior_period_days": lookback_days,
            "matched_count": matched_count,
            "returned_count": len(rows),
            "total_income_rp": total_income_rp,
            "total_expense_rp": total_expense_rp,
            "net_rp": total_income_rp - total_expense_rp,
            "top_expense_categories": top_categories,
            "rejection_penalties": {k: int(v) for k, v in penalties.items()},
            "transactions": rows,
        }

    def _query_agenda(self, args: dict[str, Any]) -> dict[str, Any]:
        _profile, _actual_balance_rp, _txs, events, realized_map, _goals = self._load_snapshot()
        date_from = (
            _parse_iso_date(args["date_from"], "date_from")
            if args.get("date_from") is not None
            else self._today
        )
        date_to = (
            _parse_iso_date(args["date_to"], "date_to")
            if args.get("date_to") is not None
            else self._today + timedelta(days=DEFAULT_AGENDA_LOOKAHEAD_DAYS)
        )
        if date_from > date_to:
            raise ToolGuardError("INVALID_ARGUMENT", "date_from cannot be after date_to.")

        raw_kind = args.get("kind")
        if raw_kind is not None:
            if not isinstance(raw_kind, str) or raw_kind not in ALLOWED_AGENDA_KINDS:
                raise ToolGuardError("INVALID_ARGUMENT", "Invalid agenda kind filter.")
            events = [ev for ev in events if ev.kind == raw_kind]

        raw_inc = args.get("include_realized", False)
        include_realized = _require_bool(raw_inc, "include_realized")

        engine_events = _to_engine_events(events, realized_map)
        occurrences: list[dict[str, Any]] = []
        for ev, eng_ev in zip(events, engine_events):
            rule = engine.parse_repeat_rule(ev.repeat_rule)
            occs = engine.expand_agenda_occurrences(
                eng_ev,
                range_start=date_from,
                range_end=date_to,
                realized_dates=realized_map.get(ev.id, ()),
                include_overdue=(date_from <= self._today),
            )
            for occ in occs:
                if occ.realized and not include_realized:
                    continue
                occurrences.append(
                    {
                        "event_id": str(ev.id),
                        "title": self._scrub_title(ev.title),
                        "kind": ev.kind,
                        "amount_rp": ev.amount_rp,
                        "occurrence_date": occ.due_date.isoformat(),
                        "priority": ev.priority,
                        "realized": bool(occ.realized),
                        "repeat_preset": rule.preset,
                    }
                )
        occurrences.sort(key=lambda item: (item["occurrence_date"], item["kind"], -int(item["priority"])))
        total_count = len(occurrences)
        capped = occurrences[:MAX_AGENDA_OCCURRENCES]

        summary = (
            f"Expanded {total_count} agenda occurrence(s) between "
            f"{date_from.isoformat()} and {date_to.isoformat()}."
        )
        self._emit_step("query_agenda", "completed", summary)
        return {
            "date_from": date_from.isoformat(),
            "date_to": date_to.isoformat(),
            "include_realized": include_realized,
            "total_occurrences": total_count,
            "returned_count": len(capped),
            "occurrences": capped,
        }

    def _check_goal_feasibility(self, args: dict[str, Any]) -> dict[str, Any]:
        profile, _actual_balance_rp, txs, events, realized_map, goals = self._load_snapshot()
        lookback_days = _clamp_lookback_days(
            args.get("lookback_days"),
            int(profile.behavior_period_days),
        )
        raw_goal_id = args.get("goal_id")
        if raw_goal_id is not None:
            goal_uuid = _parse_uuid(raw_goal_id, "goal_id")
            target_goal = SavingsGoal.objects.filter(id=goal_uuid).first()
            if target_goal is None:
                raise ToolGuardError("NOT_FOUND", "Savings goal not found.")
            if target_goal.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot access another account's savings goal.")
            selected_goals = [target_goal]
        else:
            selected_goals = goals

        engine_goals = _to_engine_goals(
            selected_goals,
            include_scrubbed_title=True,
            user=self._user,
        )
        feasibility = engine.evaluate_goal_feasibility(
            goals=engine_goals,
            transactions=_to_engine_transactions(txs),
            events=_to_engine_events(events, realized_map),
            today=self._today,
            lookback_days=lookback_days,
        )
        self.latest_feasibility = feasibility
        payload = feasibility.to_dict()
        # Pastikan seluruh judul target dan nama kategori yang keluar ke LLM selalu tersamarkan.
        for cat_item in payload.get("top_discretionary_categories", []):
            cat_item["category"] = self._scrub_title(str(cat_item.get("category", "")))
        for item in payload.get("items", []):
            item["title"] = self._scrub_title(str(item.get("title", "")))
            if item.get("top_cut_category"):
                item["top_cut_category"] = self._scrub_title(str(item["top_cut_category"]))

        summary = (
            f"Evaluated feasibility for {len(feasibility.items)} goal(s) "
            f"using {lookback_days}-day habit window."
        )
        self._emit_step("check_goal_feasibility", "completed", summary)
        return payload

    def _get_conflicts(self, args: dict[str, Any]) -> dict[str, Any]:
        amount_rp = _require_non_negative_int(args.get("purchase_amount_rp", 0), "purchase_amount_rp")
        raw_date = args.get("purchase_date")
        purchase_date = (
            _require_future_or_today_date(raw_date, self._today, "purchase_date")
            if raw_date is not None
            else self._today
        )
        horizon_days = _require_horizon(args.get("horizon_days", DEFAULT_HORIZON_DAYS))

        profile, actual_balance_rp, _txs, events, realized_map, goals = self._load_snapshot()
        purchase = (
            engine.PurchaseCandidate(amount_rp=amount_rp, purchase_date=purchase_date)
            if amount_rp > 0
            else None
        )
        baseline = engine.project_digital_twin(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=_to_engine_events(events, realized_map),
            today=self._today,
            horizon_days=horizon_days,
            purchase=purchase,
            goals=_to_engine_goals(goals),
        )
        if amount_rp > 0:
            self.latest_purchase = (amount_rp, purchase_date, horizon_days)
        cons = baseline.scenarios["conservative"]
        summary = (
            f"Conservative shortfall {_format_rp(cons.max_shortfall_rp)} "
            f"on {cons.first_breach_date.isoformat()}."
            if cons.first_breach_date is not None
            else "No reserve breach detected under conservative scenario."
        )
        self._emit_step("get_conflicts", "completed", summary, chart_json=baseline.to_dict())
        return _compact_baseline_summary(baseline)

    def _compare_alternatives(self, args: dict[str, Any]) -> dict[str, Any]:
        amount_rp = _require_non_negative_int(args.get("purchase_amount_rp", 0), "purchase_amount_rp")
        raw_date = args.get("purchase_date")
        purchase_date = (
            _require_future_or_today_date(raw_date, self._today, "purchase_date")
            if raw_date is not None
            else self._today
        )
        horizon_days = _require_horizon(args.get("horizon_days", DEFAULT_HORIZON_DAYS))
        raw_constraint = args.get("user_constraint")
        if raw_constraint is not None and not isinstance(raw_constraint, str):
            raise ToolGuardError("INVALID_ARGUMENT", "user_constraint must be a string.")
        scrubbed_constraint = self._scrub_text(raw_constraint) if raw_constraint else None

        profile, actual_balance_rp, _txs, events, realized_map, goals = self._load_snapshot()
        penalties = _load_rejection_penalties(self._user, use_history=bool(profile.use_history))
        purchase = (
            engine.PurchaseCandidate(amount_rp=amount_rp, purchase_date=purchase_date)
            if amount_rp > 0
            else None
        )
        engine_events = _to_engine_events(events, realized_map)
        engine_goals = _to_engine_goals(goals)

        prefer_keep = prefers_keep_purchase(scrubbed_constraint)
        resolution = engine.resolve_conflicts(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=engine_events,
            today=self._today,
            purchase=purchase,
            horizon_days=horizon_days,
            rejection_penalties=penalties,
            allowed_actions=("keep",) if (prefer_keep and purchase is not None) else None,
            goals=engine_goals,
        )
        if prefer_keep and purchase is not None and not resolution.options:
            resolution = engine.resolve_conflicts(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=self._today,
                purchase=purchase,
                horizon_days=horizon_days,
                rejection_penalties=penalties,
                goals=engine_goals,
            )

        if amount_rp > 0:
            self.latest_purchase = (amount_rp, purchase_date, horizon_days)
        self.latest_resolution = resolution
        # Bersihkan cache opsi dari pemanggilan sebelumnya agar auto-lock tidak mencampur >3 opsi.
        self.verified_options_by_id.clear()
        compact_options: list[dict[str, Any]] = []
        for opt in resolution.options:
            signed_id = sign_option_id(opt.option_id, self._run_id, self._state_version)
            serialized = opt.to_dict()
            serialized["option_id"] = signed_id
            self.verified_options_by_id[signed_id] = (opt.option_id, serialized)
            compact_options.append(_compact_option_summary(serialized))

        summary = (
            f"Evaluated {resolution.evaluated_combinations} goal combination(s) "
            f"and {resolution.evaluated_candidates} candidate(s); "
            f"{len(compact_options)} safe option(s) returned."
        )
        self._emit_step(
            "compare_alternatives",
            "completed",
            summary,
            chart_json=resolution.baseline.to_dict(),
        )
        return {
            "first_breach_date": (
                resolution.first_breach_date.isoformat() if resolution.first_breach_date else None
            ),
            "max_shortfall_rp": resolution.max_shortfall_rp,
            "evaluated_combinations": resolution.evaluated_combinations,
            "evaluated_candidates": resolution.evaluated_candidates,
            "options": compact_options,
        }

    def _prepare_proposal(self, args: dict[str, Any]) -> dict[str, Any]:
        raw_ids = args.get("option_ids")
        if not isinstance(raw_ids, list) or not raw_ids or len(raw_ids) > engine.MAX_RETURNED_OPTIONS:
            raise ToolGuardError(
                "INVALID_ARGUMENT",
                "option_ids must be a non-empty list of at most 3 signed option IDs.",
            )
        rationale = args.get("rationale_summary", "")
        if not isinstance(rationale, str):
            raise ToolGuardError("INVALID_ARGUMENT", "rationale_summary must be a string.")
        clean_rationale = self._scrub_text(rationale.strip())[:MAX_RATIONALE_CHARS]

        selected_options: list[dict[str, Any]] = []
        seen: set[str] = set()
        for raw_id in raw_ids:
            if not isinstance(raw_id, str) or not raw_id.strip():
                raise ToolGuardError("INVALID_OPTION_ID", "Each option_id must be a non-empty string.")
            signed_id = raw_id.strip()
            if signed_id in seen:
                continue
            cached = self.verified_options_by_id.get(signed_id)
            if cached is None:
                raise ToolGuardError(
                    "FORGED_OPTION_ID",
                    "option_id does not belong to compare_alternatives in this run.",
                )
            engine_id, serialized = cached
            if not verify_signed_option_id(signed_id, engine_id, self._run_id, self._state_version):
                raise ToolGuardError("INVALID_SIGNATURE", "option_id HMAC verification failed.")
            seen.add(signed_id)
            selected_options.append(serialized)

        proposal = self.persist_proposal_from_options(selected_options)
        summary = (
            f"Prepared plan proposal draft with {len(selected_options)} verified option(s) "
            f"(expires {proposal.expires_at.isoformat()})."
        )
        self._emit_step("prepare_proposal", "completed", summary)
        return {
            "proposal_id": str(proposal.id),
            "proposal_type": proposal.proposal_type,
            "status": proposal.status,
            "state_version": proposal.state_version,
            "expires_at": proposal.expires_at.isoformat(),
            "option_count": len(selected_options),
            "rationale_recorded": bool(clean_rationale),
        }

    def _validate_draft_operation(
        self,
        op_name: str,
        params: dict[str, Any],
        *,
        profile: AccountProfile,
        actual_balance_rp: int,
        staged_realizations: set[tuple[str, str]],
    ) -> dict[str, Any]:
        if op_name not in ALLOWED_MUTATION_OPERATION_SET:
            raise ToolGuardError("INVALID_OPERATION", f"Operation '{op_name}' is not allowed.")
        if not isinstance(params, dict):
            raise ToolGuardError("INVALID_ARGUMENT", f"params for '{op_name}' must be an object.")

        today = self._today
        canonical: dict[str, Any] = {}
        balance_delta_rp = 0
        duplicate_warning = False
        preview_label = op_name

        if op_name == "add_transaction":
            tx_type = params.get("tx_type")
            if tx_type not in ALLOWED_TX_TYPES:
                raise ToolGuardError("INVALID_ARGUMENT", "tx_type must be 'income' or 'expense'.")
            amount_rp = _require_positive_int(params.get("amount_rp"), "amount_rp")
            tx_date = (
                _require_past_or_today_date(params["tx_date"], today, "tx_date")
                if params.get("tx_date") is not None
                else today
            )
            tx_time_str = (
                _parse_time_str(params["tx_time"])[1]
                if params.get("tx_time") is not None
                else "00:00:00"
            )
            category = (
                _require_str(params["category"], "category", max_len=MAX_CATEGORY_CHARS, allow_empty=True)
                or "general"
                if params.get("category") is not None
                else "general"
            )
            title = (
                _require_str(params["title"], "title", max_len=MAX_TITLE_CHARS, allow_empty=True)
                if params.get("title") is not None
                else ""
            )
            note = (
                _require_str(params["note"], "note", max_len=MAX_NOTE_CHARS, allow_empty=True)
                if params.get("note") is not None
                else ""
            )
            effective_title = (title or category or "Transaksi")[:MAX_TITLE_CHARS]
            dedup_hash = _compute_dedup_hash(
                self._user.id, tx_type, amount_rp, category, tx_date, effective_title, note
            )
            duplicate_warning = Transaction.objects.filter(user=self._user, dedup_hash=dedup_hash).exists()
            balance_delta_rp = amount_rp if tx_type == "income" else -amount_rp
            canonical = {
                "tx_type": tx_type,
                "title": title,
                "amount_rp": amount_rp,
                "category": category,
                "tx_date": tx_date.isoformat(),
                "tx_time": tx_time_str,
                "note": note,
            }
            label_title = title or category
            verb = "pemasukan" if tx_type == "income" else "pengeluaran"
            preview_label = f"Tambah {verb}: {label_title} ({_format_rp(amount_rp)})"

        elif op_name == "update_transaction":
            tx_id = _parse_uuid(params.get("transaction_id"), "transaction_id")
            tx = Transaction.objects.filter(id=tx_id).first()
            if tx is None:
                raise ToolGuardError("NOT_FOUND", "Transaction not found.")
            if tx.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot modify another account's transaction.")

            canonical["transaction_id"] = str(tx.id)
            new_type = tx.tx_type
            new_amount = tx.amount_rp
            updated_any = False

            if params.get("tx_type") is not None:
                if params["tx_type"] not in ALLOWED_TX_TYPES:
                    raise ToolGuardError("INVALID_ARGUMENT", "tx_type must be 'income' or 'expense'.")
                new_type = params["tx_type"]
                canonical["tx_type"] = new_type
                updated_any = True
            if params.get("title") is not None:
                canonical["title"] = _require_str(
                    params["title"], "title", max_len=MAX_TITLE_CHARS, allow_empty=True
                )
                updated_any = True
            if params.get("amount_rp") is not None:
                new_amount = _require_positive_int(params["amount_rp"], "amount_rp")
                canonical["amount_rp"] = new_amount
                updated_any = True
            if params.get("category") is not None:
                canonical["category"] = (
                    _require_str(params["category"], "category", max_len=MAX_CATEGORY_CHARS, allow_empty=True)
                    or "general"
                )
                updated_any = True
            if params.get("tx_date") is not None:
                canonical["tx_date"] = _require_past_or_today_date(
                    params["tx_date"], today, "tx_date"
                ).isoformat()
                updated_any = True
            if params.get("tx_time") is not None:
                canonical["tx_time"] = _parse_time_str(params["tx_time"])[1]
                updated_any = True
            if params.get("note") is not None:
                canonical["note"] = _require_str(
                    params["note"], "note", max_len=MAX_NOTE_CHARS, allow_empty=True
                )
                updated_any = True
            if not updated_any:
                raise ToolGuardError("INVALID_ARGUMENT", "update_transaction requires at least one field to update.")

            if tx.goal_id is not None and new_type == "expense" and new_amount != tx.amount_rp:
                linked_goal = SavingsGoal.objects.filter(id=tx.goal_id, user=self._user).first()
                if linked_goal is not None and linked_goal.saved_rp - tx.amount_rp + new_amount > linked_goal.target_rp:
                    raise ToolGuardError(
                        "INVALID_ARGUMENT",
                        "Updated amount would exceed savings goal target_rp.",
                    )

            old_signed = tx.amount_rp if tx.tx_type == "income" else -tx.amount_rp
            new_signed = new_amount if new_type == "income" else -new_amount
            balance_delta_rp = new_signed - old_signed
            label_title = canonical.get("title") or tx.title or tx.category
            preview_label = f"Ubah transaksi: {label_title} ({_format_rp(new_amount)})"

        elif op_name == "delete_transaction":
            tx_id = _parse_uuid(params.get("transaction_id"), "transaction_id")
            tx = Transaction.objects.filter(id=tx_id).first()
            if tx is None:
                raise ToolGuardError("NOT_FOUND", "Transaction not found.")
            if tx.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot delete another account's transaction.")
            canonical = {"transaction_id": str(tx.id)}
            old_signed = tx.amount_rp if tx.tx_type == "income" else -tx.amount_rp
            balance_delta_rp = -old_signed
            label_title = tx.title or tx.category
            preview_label = f"Hapus transaksi: {label_title} ({_format_rp(tx.amount_rp)})"

        elif op_name == "add_agenda_event":
            kind = params.get("kind")
            if kind not in ALLOWED_AGENDA_KINDS:
                raise ToolGuardError("INVALID_ARGUMENT", "Invalid agenda event kind.")
            title = _require_str(params.get("title"), "title", max_len=MAX_TITLE_CHARS)
            amount_rp = _require_positive_int(params.get("amount_rp"), "amount_rp")
            due_date = _parse_iso_date(params.get("due_date"), "due_date")
            priority = _require_non_bool_int(
                params.get("priority", 3), "priority", min_value=1, max_value=5
            )
            repeat_rule = _parse_repeat_rule_param(params.get("repeat_rule"))
            if repeat_rule.get("end_type") == "until" and repeat_rule.get("until"):
                if date.fromisoformat(str(repeat_rule["until"])) < due_date:
                    raise ToolGuardError("INVALID_ARGUMENT", "repeat_rule.until cannot be before due_date.")
            canonical = {
                "kind": kind,
                "title": title,
                "amount_rp": amount_rp,
                "due_date": due_date.isoformat(),
                "priority": priority,
                "repeat_rule": repeat_rule,
            }
            preview_label = f"Tambah agenda: {title} ({_format_rp(amount_rp)})"

        elif op_name == "update_agenda_event":
            ev_id = _parse_uuid(params.get("agenda_event_id"), "agenda_event_id")
            ev = AgendaEvent.objects.filter(id=ev_id).first()
            if ev is None:
                raise ToolGuardError("NOT_FOUND", "Agenda event not found.")
            if ev.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot modify another account's agenda event.")

            canonical["agenda_event_id"] = str(ev.id)
            effective_due = ev.due_date
            updated_any = False

            if params.get("kind") is not None:
                if params["kind"] not in ALLOWED_AGENDA_KINDS:
                    raise ToolGuardError("INVALID_ARGUMENT", "Invalid agenda event kind.")
                canonical["kind"] = params["kind"]
                updated_any = True
            if params.get("title") is not None:
                canonical["title"] = _require_str(params["title"], "title", max_len=MAX_TITLE_CHARS)
                updated_any = True
            if params.get("amount_rp") is not None:
                canonical["amount_rp"] = _require_positive_int(params["amount_rp"], "amount_rp")
                updated_any = True
            if params.get("due_date") is not None:
                effective_due = _parse_iso_date(params["due_date"], "due_date")
                canonical["due_date"] = effective_due.isoformat()
                updated_any = True
            if params.get("priority") is not None:
                canonical["priority"] = _require_non_bool_int(
                    params["priority"], "priority", min_value=1, max_value=5
                )
                updated_any = True
            if params.get("repeat_rule") is not None:
                repeat_rule = _parse_repeat_rule_param(params["repeat_rule"])
                if repeat_rule.get("end_type") == "until" and repeat_rule.get("until"):
                    if date.fromisoformat(str(repeat_rule["until"])) < effective_due:
                        raise ToolGuardError("INVALID_ARGUMENT", "repeat_rule.until cannot be before due_date.")
                canonical["repeat_rule"] = repeat_rule
                updated_any = True
            if not updated_any:
                raise ToolGuardError("INVALID_ARGUMENT", "update_agenda_event requires at least one field to update.")
            preview_label = f"Ubah agenda: {canonical.get('title') or ev.title}"

        elif op_name == "delete_agenda_event":
            ev_id = _parse_uuid(params.get("agenda_event_id"), "agenda_event_id")
            ev = AgendaEvent.objects.filter(id=ev_id).first()
            if ev is None:
                raise ToolGuardError("NOT_FOUND", "Agenda event not found.")
            if ev.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot delete another account's agenda event.")
            canonical = {"agenda_event_id": str(ev.id)}
            preview_label = f"Hapus agenda: {ev.title} ({_format_rp(ev.amount_rp)})"

        elif op_name == "realize_agenda_event":
            ev_id = _parse_uuid(params.get("agenda_event_id"), "agenda_event_id")
            ev = AgendaEvent.objects.filter(id=ev_id).first()
            if ev is None:
                raise ToolGuardError("NOT_FOUND", "Agenda event not found.")
            if ev.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot realize another account's agenda event.")

            occ_date = (
                _parse_iso_date(params["occurrence_date"], "occurrence_date")
                if params.get("occurrence_date") is not None
                else ev.due_date
            )
            eng_ev = engine.AgendaEvent(
                id=str(ev.id),
                kind=ev.kind,
                amount_rp=ev.amount_rp,
                due_date=ev.due_date,
                priority=ev.priority,
                repeat_rule=engine.parse_repeat_rule(ev.repeat_rule),
            )
            if not engine.is_scheduled_occurrence(eng_ev, occ_date):
                raise ToolGuardError(
                    "INVALID_ARGUMENT",
                    f"occurrence_date {occ_date.isoformat()} does not match this agenda event's schedule.",
                )
            occ_key = (str(ev.id), occ_date.isoformat())
            if occ_key in staged_realizations or AgendaOccurrenceRealization.objects.filter(
                agenda_event=ev, occurrence_date=occ_date
            ).exists():
                raise ToolGuardError(
                    "ALREADY_REALIZED",
                    f"Agenda occurrence on {occ_date.isoformat()} has already been realized.",
                )
            staged_realizations.add(occ_key)

            tx_date = (
                _require_past_or_today_date(params["tx_date"], today, "tx_date")
                if params.get("tx_date") is not None
                else today
            )
            tx_time_str = (
                _parse_time_str(params["tx_time"])[1]
                if params.get("tx_time") is not None
                else "00:00:00"
            )
            category = (
                _require_str(params["category"], "category", max_len=MAX_CATEGORY_CHARS, allow_empty=True)
                or ev.kind
                if params.get("category") is not None
                else ev.kind
            )
            note = (
                _require_str(params["note"], "note", max_len=MAX_NOTE_CHARS, allow_empty=True)
                if params.get("note") is not None
                else f"Realized: {ev.title}"
            )
            tx_type = "income" if ev.kind in engine.INCOME_KINDS else "expense"
            dedup_hash = _compute_dedup_hash(
                self._user.id, tx_type, ev.amount_rp, category, tx_date, ev.title, note
            )
            duplicate_warning = Transaction.objects.filter(user=self._user, dedup_hash=dedup_hash).exists()
            balance_delta_rp = ev.amount_rp if tx_type == "income" else -ev.amount_rp
            canonical = {
                "agenda_event_id": str(ev.id),
                "occurrence_date": occ_date.isoformat(),
                "tx_date": tx_date.isoformat(),
                "tx_time": tx_time_str,
                "category": category,
                "note": note,
            }
            preview_label = (
                f"Catat realisasi agenda: {ev.title} ({_format_rp(ev.amount_rp)}, {occ_date.isoformat()})"
            )

        elif op_name == "add_goal":
            title = _require_str(params.get("title"), "title", max_len=MAX_TITLE_CHARS)
            target_rp = _require_positive_int(params.get("target_rp"), "target_rp")
            saved_rp = _require_non_negative_int(params.get("saved_rp", 0), "saved_rp")
            if saved_rp > target_rp:
                raise ToolGuardError("INVALID_ARGUMENT", "saved_rp cannot exceed target_rp.")
            due_date = _parse_iso_date(params.get("due_date"), "due_date")
            priority = _require_non_bool_int(
                params.get("priority", 3), "priority", min_value=1, max_value=5
            )
            icon = (
                _require_str(params["icon"], "icon", max_len=MAX_ICON_CHARS)
                if params.get("icon") is not None
                else "target"
            )
            if icon not in ALLOWED_GOAL_ICONS:
                icon = "target"
            canonical = {
                "title": title,
                "target_rp": target_rp,
                "saved_rp": saved_rp,
                "due_date": due_date.isoformat(),
                "priority": priority,
                "icon": icon,
            }
            if params.get("deferred_until") is not None:
                canonical["deferred_until"] = _parse_iso_date(
                    params["deferred_until"], "deferred_until"
                ).isoformat()
            preview_label = f"Tambah target: {title} ({_format_rp(target_rp)})"

        elif op_name == "update_goal":
            goal_id = _parse_uuid(params.get("goal_id"), "goal_id")
            goal = SavingsGoal.objects.filter(id=goal_id).first()
            if goal is None:
                raise ToolGuardError("NOT_FOUND", "Savings goal not found.")
            if goal.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot modify another account's savings goal.")

            canonical["goal_id"] = str(goal.id)
            new_target = goal.target_rp
            new_saved = goal.saved_rp
            updated_any = False

            if params.get("title") is not None:
                canonical["title"] = _require_str(params["title"], "title", max_len=MAX_TITLE_CHARS)
                updated_any = True
            if params.get("target_rp") is not None:
                new_target = _require_positive_int(params["target_rp"], "target_rp")
                canonical["target_rp"] = new_target
                updated_any = True
            if params.get("saved_rp") is not None:
                new_saved = _require_non_negative_int(params["saved_rp"], "saved_rp")
                canonical["saved_rp"] = new_saved
                updated_any = True
            if new_saved > new_target:
                raise ToolGuardError("INVALID_ARGUMENT", "saved_rp cannot exceed target_rp.")
            if params.get("due_date") is not None:
                canonical["due_date"] = _parse_iso_date(params["due_date"], "due_date").isoformat()
                updated_any = True
            if params.get("priority") is not None:
                canonical["priority"] = _require_non_bool_int(
                    params["priority"], "priority", min_value=1, max_value=5
                )
                updated_any = True
            if params.get("icon") is not None:
                icon = _require_str(params["icon"], "icon", max_len=MAX_ICON_CHARS)
                canonical["icon"] = icon if icon in ALLOWED_GOAL_ICONS else "target"
                updated_any = True
            if "deferred_until" in params:
                if params["deferred_until"] is None:
                    canonical["deferred_until"] = None
                else:
                    canonical["deferred_until"] = _parse_iso_date(
                        params["deferred_until"], "deferred_until"
                    ).isoformat()
                updated_any = True
            if not updated_any:
                raise ToolGuardError("INVALID_ARGUMENT", "update_goal requires at least one field to update.")
            preview_label = f"Ubah target: {canonical.get('title') or goal.title}"

        elif op_name == "delete_goal":
            goal_id = _parse_uuid(params.get("goal_id"), "goal_id")
            goal = SavingsGoal.objects.filter(id=goal_id).first()
            if goal is None:
                raise ToolGuardError("NOT_FOUND", "Savings goal not found.")
            if goal.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot delete another account's savings goal.")
            canonical = {"goal_id": str(goal.id)}
            preview_label = f"Hapus target: {goal.title}"

        elif op_name == "contribute_goal":
            goal_id = _parse_uuid(params.get("goal_id"), "goal_id")
            goal = SavingsGoal.objects.filter(id=goal_id).first()
            if goal is None:
                raise ToolGuardError("NOT_FOUND", "Savings goal not found.")
            if goal.user_id != self._user.id:
                raise ToolGuardError("FORBIDDEN", "Cannot contribute to another account's savings goal.")
            amount_rp = _require_positive_int(params.get("amount_rp"), "amount_rp")
            remaining_rp = max(0, goal.target_rp - goal.saved_rp)
            if amount_rp > remaining_rp:
                raise ToolGuardError(
                    "INVALID_ARGUMENT",
                    f"contribute_goal amount exceeds remaining target ({_format_rp(remaining_rp)}).",
                )
            tx_date = (
                _require_past_or_today_date(params["tx_date"], today, "tx_date")
                if params.get("tx_date") is not None
                else today
            )
            tx_time_str = (
                _parse_time_str(params["tx_time"])[1]
                if params.get("tx_time") is not None
                else "00:00:00"
            )
            note = (
                _require_str(params["note"], "note", max_len=MAX_NOTE_CHARS, allow_empty=True)
                if params.get("note") is not None
                else f"Setoran target: {goal.title}"
            )
            dedup_hash = _compute_dedup_hash(
                self._user.id,
                "expense",
                amount_rp,
                "tabungan",
                tx_date,
                f"Tabungan: {goal.title}"[:MAX_TITLE_CHARS],
                note,
            )
            duplicate_warning = Transaction.objects.filter(user=self._user, dedup_hash=dedup_hash).exists()
            balance_delta_rp = -amount_rp
            canonical = {
                "goal_id": str(goal.id),
                "amount_rp": amount_rp,
                "tx_date": tx_date.isoformat(),
                "tx_time": tx_time_str,
                "note": note,
            }
            preview_label = f"Setor target: {goal.title} ({_format_rp(amount_rp)})"

        elif op_name == "update_profile":
            updated_any = False
            if params.get("display_name") is not None:
                canonical["display_name"] = _require_str(
                    params["display_name"],
                    "display_name",
                    max_len=MAX_DISPLAY_NAME_CHARS,
                    allow_empty=True,
                )
                updated_any = True
            if params.get("opening_rp") is not None:
                new_opening = _require_non_bool_int(params["opening_rp"], "opening_rp")
                canonical["opening_rp"] = new_opening
                balance_delta_rp = new_opening - profile.opening_rp
                updated_any = True
            if params.get("target_actual_balance_rp") is not None:
                target_bal = _require_non_bool_int(
                    params["target_actual_balance_rp"], "target_actual_balance_rp"
                )
                canonical["target_actual_balance_rp"] = target_bal
                balance_delta_rp = target_bal - actual_balance_rp
                updated_any = True
            if params.get("reserve_rp") is not None:
                canonical["reserve_rp"] = _require_non_negative_int(params["reserve_rp"], "reserve_rp")
                updated_any = True
            if params.get("use_history") is not None:
                canonical["use_history"] = _require_bool(params["use_history"], "use_history")
                updated_any = True
            if params.get("behavior_period_days") is not None:
                period = _require_non_bool_int(params["behavior_period_days"], "behavior_period_days")
                if period not in engine.FEASIBILITY_LOOKBACK_DAYS:
                    raise ToolGuardError(
                        "INVALID_ARGUMENT",
                        f"behavior_period_days must be one of {engine.FEASIBILITY_LOOKBACK_DAYS}.",
                    )
                canonical["behavior_period_days"] = period
                updated_any = True
            if params.get("ai_consent_granted") is not None:
                canonical["ai_consent_granted"] = _require_bool(
                    params["ai_consent_granted"], "ai_consent_granted"
                )
                updated_any = True
            if not updated_any:
                raise ToolGuardError("INVALID_ARGUMENT", "update_profile requires at least one field to update.")
            preview_label = "Perbarui pengaturan profil"

        return {
            "operation": op_name,
            "preview_label": preview_label,
            "balance_delta_rp": balance_delta_rp,
            "duplicate_warning": duplicate_warning,
            "params": canonical,
        }

    def _draft_mutation(self, args: dict[str, Any]) -> dict[str, Any]:
        raw_ops = args.get("operations")
        if not isinstance(raw_ops, list) or not (1 <= len(raw_ops) <= MAX_DRAFT_OPERATIONS):
            raise ToolGuardError(
                "INVALID_ARGUMENT",
                f"operations must be a list of 1 to {MAX_DRAFT_OPERATIONS} items.",
            )
        rationale = args.get("rationale_summary", "")
        if not isinstance(rationale, str):
            raise ToolGuardError("INVALID_ARGUMENT", "rationale_summary must be a string.")
        clean_rationale = self._scrub_text(rationale.strip())[:MAX_RATIONALE_CHARS]

        profile, actual_balance_rp, _txs, _events, _realized_map, _goals = self._load_snapshot()
        draft_operations: list[dict[str, Any]] = []
        staged_realizations: set[tuple[str, str]] = set()
        for raw_op in raw_ops:
            if not isinstance(raw_op, dict):
                raise ToolGuardError("INVALID_ARGUMENT", "Each operation entry must be an object.")
            op_name = raw_op.get("operation")
            if not isinstance(op_name, str):
                raise ToolGuardError("INVALID_ARGUMENT", "Each operation entry must specify 'operation'.")
            params = raw_op.get("params")
            if params is None:
                params = {}
            validated = self._validate_draft_operation(
                op_name,
                params,
                profile=profile,
                actual_balance_rp=actual_balance_rp,
                staged_realizations=staged_realizations,
            )
            draft_operations.append(validated)

        if (
            self.created_proposal is not None
            and self.created_proposal.proposal_type == "mutation_draft"
        ):
            target_proposal_id = self.created_proposal.id
        else:
            target_proposal_id = uuid4()
        signature = sign_mutation_draft(
            draft_operations,
            self._user.id,
            target_proposal_id,
            self._run_id,
            self._state_version,
        )
        draft_payload: dict[str, Any] = {
            "signature": signature,
            "rationale_summary": clean_rationale,
            "operations": draft_operations,
        }
        proposal = self.persist_mutation_draft(draft_payload, proposal_id=target_proposal_id)

        total_delta_rp = sum(int(op["balance_delta_rp"]) for op in draft_operations)
        has_dup = any(bool(op["duplicate_warning"]) for op in draft_operations)
        summary = (
            f"Staged {len(draft_operations)} mutation draft operation(s) awaiting human confirmation "
            f"(balance delta {_format_rp(total_delta_rp)})."
        )
        self._emit_step("draft_mutation", "completed", summary)

        # Kembalikan ringkasan tersamarkan ke LLM tanpa membocorkan kolom note atau nama pengguna/tampilan.
        llm_ops_summary = [
            {
                "operation": op["operation"],
                "preview_label": self._scrub_title(str(op["preview_label"])),
                "balance_delta_rp": int(op["balance_delta_rp"]),
                "duplicate_warning": bool(op["duplicate_warning"]),
            }
            for op in draft_operations
        ]
        return {
            "proposal_id": str(proposal.id),
            "proposal_type": proposal.proposal_type,
            "status": proposal.status,
            "state_version": proposal.state_version,
            "expires_at": proposal.expires_at.isoformat(),
            "operation_count": len(draft_operations),
            "total_balance_delta_rp": total_delta_rp,
            "has_duplicate_warning": has_dup,
            "operations_summary": llm_ops_summary,
            "requires_human_confirmation": True,
        }

    def persist_proposal_from_options(self, selected_options: list[dict[str, Any]]) -> Proposal:
        """Kunci daftar opsi terverifikasi ke tabel proposals dalam row lock PostgreSQL."""
        if not selected_options:
            raise ToolGuardError("NO_OPTIONS", "Cannot create proposal with zero options.")

        with transaction.atomic():
            profile = _lock_profile(self._user)
            if profile.version != self._state_version:
                raise ToolGuardError("STALE_VERSION", "Account state version changed before proposal lock.")
            expires_at = engine.utc_now() + timedelta(minutes=PROPOSAL_TTL_MINUTES)
            if self.created_proposal is not None and self.created_proposal.proposal_type == "plan":
                self.created_proposal.options_json = selected_options
                self.created_proposal.draft_payload_json = None
                self.created_proposal.expires_at = expires_at
                self.created_proposal.save(
                    update_fields=["options_json", "draft_payload_json", "expires_at"]
                )
                return self.created_proposal
            proposal = Proposal.objects.create(
                run_id=self._run_id,
                user=self._user,
                state_version=self._state_version,
                proposal_type="plan",
                options_json=selected_options,
                draft_payload_json=None,
                status="pending",
                expires_at=expires_at,
            )
            self.created_proposal = proposal
            return proposal

    def persist_mutation_draft(
        self,
        draft_payload: dict[str, Any],
        *,
        proposal_id: UUID | None = None,
    ) -> Proposal:
        """Simpan draf mutasi bertanda tangan HMAC tanpa mengeksekusi perubahan finansial apa pun."""
        with transaction.atomic():
            profile = _lock_profile(self._user)
            if profile.version != self._state_version:
                raise ToolGuardError("STALE_VERSION", "Account state version changed before draft lock.")
            expires_at = engine.utc_now() + timedelta(minutes=PROPOSAL_TTL_MINUTES)
            if (
                self.created_proposal is not None
                and self.created_proposal.proposal_type == "mutation_draft"
            ):
                self.created_proposal.draft_payload_json = draft_payload
                self.created_proposal.options_json = []
                self.created_proposal.expires_at = expires_at
                self.created_proposal.save(
                    update_fields=["draft_payload_json", "options_json", "expires_at"]
                )
                return self.created_proposal
            create_kwargs: dict[str, Any] = {
                "run_id": self._run_id,
                "user": self._user,
                "state_version": self._state_version,
                "proposal_type": "mutation_draft",
                "options_json": [],
                "draft_payload_json": draft_payload,
                "status": "pending",
                "expires_at": expires_at,
            }
            if proposal_id is not None:
                create_kwargs["id"] = proposal_id
            proposal = Proposal.objects.create(**create_kwargs)
            self.created_proposal = proposal
            return proposal
