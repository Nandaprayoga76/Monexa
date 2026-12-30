"""Definisi 4 tool inti terikat server dan penandatanganan HMAC option_id untuk orkestrator agen."""

from __future__ import annotations

import hashlib
import hmac
import re
from collections.abc import Callable
from datetime import date, timedelta
from typing import Any
from uuid import UUID

from django.conf import settings
from django.db import transaction
from django.db.models import Sum

import engine
import scrubber
from core.llm.types import ToolSpec
from core.models import (
    AccountProfile,
    AgendaEvent,
    FeedbackLog,
    Proposal,
    Transaction,
    User,
)
from core.services import (
    DEFAULT_HORIZON_DAYS,
    PROPOSAL_TTL_MINUTES,
    _build_rejection_penalties,
    _format_rp,
    _lock_profile,
    _to_engine_events,
    _to_engine_transactions,
)

CORE_TOOL_NAMES: tuple[str, ...] = (
    "get_conflicts",
    "get_behavior",
    "compare_alternatives",
    "prepare_proposal",
)
CORE_TOOL_NAME_SET = frozenset(CORE_TOOL_NAMES)
BEHAVIOR_LOOKBACK_DAYS = 7
MAX_TOP_CATEGORIES = 3
MAX_RATIONALE_CHARS = 300
SIGNED_OPTION_PREFIX = "opt_"

_KEEP_PURCHASE_HINT_RE = re.compile(
    r"(?i)\b(?:keep\s+(?:the\s+)?purchase|pertahankan\s+pembelian|jangan\s+(?:kurangi|batasi|tunda)\s+pembelian|"
    r"tetap\s+beli|defer\s+(?:my\s+)?(?:flexible\s+)?goals?|tunda\s+(?:target|tujuan))\b"
)

TOOL_SPECS: tuple[ToolSpec, ...] = (
    ToolSpec(
        name="get_conflicts",
        description=(
            "Run the deterministic 3-scenario Digital Twin projection to detect whether a "
            "hypothetical purchase breaches the minimum reserve."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "purchase_amount_rp": {
                    "type": "integer",
                    "description": "Positive Rupiah amount (no decimals).",
                },
                "purchase_date": {
                    "type": "string",
                    "description": "Planned purchase date in YYYY-MM-DD (Asia/Jakarta).",
                },
                "horizon_days": {
                    "type": "integer",
                    "enum": list(engine.ALLOWED_HORIZONS),
                    "description": "Projection horizon in days (14, 30, 60, or 90).",
                },
            },
            "required": ["purchase_amount_rp", "purchase_date", "horizon_days"],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="get_behavior",
        description=(
            "Fetch aggregated 7-day realized spending totals, top category codes, "
            "and historical strategy rejection penalties. Contains zero PII."
        ),
        parameters_schema={
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="compare_alternatives",
        description=(
            "Search up to 256 flexible goal deferral combinations crossed with purchase adjustments "
            "and return up to 3 conservative-safe options with server-signed option_id values."
        ),
        parameters_schema={
            "type": "object",
            "properties": {
                "purchase_amount_rp": {
                    "type": "integer",
                    "description": "Positive Rupiah amount (no decimals).",
                },
                "purchase_date": {
                    "type": "string",
                    "description": "Planned purchase date in YYYY-MM-DD (Asia/Jakarta).",
                },
                "horizon_days": {
                    "type": "integer",
                    "enum": list(engine.ALLOWED_HORIZONS),
                    "description": "Projection horizon in days (14, 30, 60, or 90).",
                },
                "user_constraint": {
                    "type": "string",
                    "description": "Optional user preference constraint (will be scrubbed).",
                },
            },
            "required": ["purchase_amount_rp", "purchase_date", "horizon_days"],
            "additionalProperties": False,
        },
    ),
    ToolSpec(
        name="prepare_proposal",
        description=(
            "Lock verified option_id values returned by compare_alternatives in this exact run "
            "into a pending human-approval proposal draft. Never modifies actual balance."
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
)


class ToolGuardError(Exception):
    """Dilempar saat LLM mengirim nama tool tak dikenal, argumen cacat, atau option_id palsu."""

    def __init__(self, code: str, detail: str) -> None:
        super().__init__(detail)
        self.code = code
        self.detail = detail


def _require_positive_int(raw: Any, field: str) -> int:
    # bool merupakan subclass int di Python sehingga wajib ditolak secara eksplisit.
    if isinstance(raw, bool) or not isinstance(raw, int) or raw <= 0:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a positive integer.")
    return raw


def _require_horizon(raw: Any) -> int:
    if isinstance(raw, bool) or not isinstance(raw, int) or raw not in engine.ALLOWED_HORIZONS:
        raise ToolGuardError(
            "INVALID_ARGUMENT",
            f"horizon_days must be one of {engine.ALLOWED_HORIZONS}.",
        )
    return raw


def _require_future_or_today_date(raw: Any, today: date, field: str) -> date:
    if not isinstance(raw, str) or not raw.strip():
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a YYYY-MM-DD string.")
    try:
        parsed = date.fromisoformat(raw.strip())
    except ValueError as exc:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} must be a valid YYYY-MM-DD date.") from exc
    if parsed < today:
        raise ToolGuardError("INVALID_ARGUMENT", f"{field} cannot be before today.")
    return parsed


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
    expected = sign_option_id(engine_option_id, run_id, state_version)
    return hmac.compare_digest(signed_id, expected)


def _compact_option_summary(option_dict: dict[str, Any]) -> dict[str, Any]:
    """Kembalikan ringkasan opsi bebas PII/tanpa array titik harian panjang ke konteks LLM."""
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
    """Pelaksana 4 tool inti dengan konteks akun/versi yang disuntikkan secara ketat oleh server."""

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
        self.latest_purchase: tuple[int, date, int] | None = None
        self.verified_options_by_id: dict[str, tuple[str, dict[str, Any]]] = {}
        self.created_proposal: Proposal | None = None

    def _emit_step(self, step: str, status: str, summary: str, chart_json: dict[str, Any] | None = None) -> None:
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

    def _load_snapshot(self) -> tuple[AccountProfile, int, list[AgendaEvent]]:
        profile = AccountProfile.objects.filter(user=self._user).first()
        if profile is None:
            profile, _ = AccountProfile.objects.get_or_create(user=self._user)
        if profile.version != self._state_version:
            raise ToolGuardError("STALE_VERSION", "Account state version changed during agent run.")
        txs = list(Transaction.objects.filter(user=self._user))
        events = list(AgendaEvent.objects.filter(user=self._user))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
        )
        return profile, actual_balance_rp, events

    def execute(self, tool_name: str, arguments: dict[str, Any]) -> dict[str, Any]:
        if tool_name not in CORE_TOOL_NAME_SET:
            raise ToolGuardError("UNKNOWN_TOOL", f"Tool '{tool_name}' is not allowed.")
        if not isinstance(arguments, dict):
            raise ToolGuardError("INVALID_ARGUMENT", "Tool arguments must be a JSON object.")

        if tool_name == "get_conflicts":
            return self._get_conflicts(arguments)
        if tool_name == "get_behavior":
            return self._get_behavior(arguments)
        if tool_name == "compare_alternatives":
            return self._compare_alternatives(arguments)
        return self._prepare_proposal(arguments)

    def _get_conflicts(self, args: dict[str, Any]) -> dict[str, Any]:
        amount_rp = _require_positive_int(args.get("purchase_amount_rp"), "purchase_amount_rp")
        purchase_date = _require_future_or_today_date(args.get("purchase_date"), self._today, "purchase_date")
        horizon_days = _require_horizon(args.get("horizon_days", DEFAULT_HORIZON_DAYS))

        profile, actual_balance_rp, events = self._load_snapshot()
        baseline = engine.project_digital_twin(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=_to_engine_events(events),
            today=self._today,
            horizon_days=horizon_days,
            purchase=engine.PurchaseCandidate(amount_rp=amount_rp, purchase_date=purchase_date),
        )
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

    def _get_behavior(self, args: dict[str, Any]) -> dict[str, Any]:
        if args:
            raise ToolGuardError("INVALID_ARGUMENT", "get_behavior does not accept arguments.")
        since = self._today - timedelta(days=BEHAVIOR_LOOKBACK_DAYS - 1)
        recent_qs = Transaction.objects.filter(
            user=self._user,
            tx_date__gte=since,
            tx_date__lte=self._today,
        )
        income_7d = int(recent_qs.filter(tx_type="income").aggregate(total=Sum("amount_rp"))["total"] or 0)
        expense_7d = int(recent_qs.filter(tx_type="expense").aggregate(total=Sum("amount_rp"))["total"] or 0)

        # Allowlist ketat: hanya agregat kategori dan total angka tanpa note/title/PII.
        top_rows = list(
            recent_qs.filter(tx_type="expense")
            .values("category")
            .annotate(total_rp=Sum("amount_rp"))
            .order_by("-total_rp", "category")[:MAX_TOP_CATEGORIES]
        )
        top_categories = [
            {"category": str(row["category"]), "total_rp": int(row["total_rp"] or 0)}
            for row in top_rows
        ]
        penalties = _build_rejection_penalties(self._user)
        rejection_counts = {k: int(v) for k, v in penalties.items()}

        top_label = top_categories[0]["category"] if top_categories else "none"
        summary = (
            f"7d spending {_format_rp(expense_7d)} (top category: {top_label}); "
            f"rejection penalties: {sum(rejection_counts.values())}."
        )
        self._emit_step("get_behavior", "completed", summary)
        return {
            "window_days": BEHAVIOR_LOOKBACK_DAYS,
            "realized_income_7d_rp": income_7d,
            "realized_expense_7d_rp": expense_7d,
            "top_expense_categories": top_categories,
            "rejection_penalties": rejection_counts,
        }

    def _compare_alternatives(self, args: dict[str, Any]) -> dict[str, Any]:
        amount_rp = _require_positive_int(args.get("purchase_amount_rp"), "purchase_amount_rp")
        purchase_date = _require_future_or_today_date(args.get("purchase_date"), self._today, "purchase_date")
        horizon_days = _require_horizon(args.get("horizon_days", DEFAULT_HORIZON_DAYS))
        raw_constraint = args.get("user_constraint")
        if raw_constraint is not None and not isinstance(raw_constraint, str):
            raise ToolGuardError("INVALID_ARGUMENT", "user_constraint must be a string.")
        scrubbed_constraint = (
            scrubber.scrub_text(raw_constraint, username=self._user.username)
            if raw_constraint
            else None
        )

        profile, actual_balance_rp, events = self._load_snapshot()
        penalties = _build_rejection_penalties(self._user)
        purchase = engine.PurchaseCandidate(amount_rp=amount_rp, purchase_date=purchase_date)
        engine_events = _to_engine_events(events)

        prefer_keep = bool(scrubbed_constraint and _KEEP_PURCHASE_HINT_RE.search(scrubbed_constraint))
        resolution = engine.resolve_conflicts(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=engine_events,
            today=self._today,
            purchase=purchase,
            horizon_days=horizon_days,
            rejection_penalties=penalties,
            allowed_actions=("keep",) if prefer_keep else None,
        )
        if prefer_keep and not resolution.options:
            resolution = engine.resolve_conflicts(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=self._today,
                purchase=purchase,
                horizon_days=horizon_days,
                rejection_penalties=penalties,
            )

        self.latest_purchase = (amount_rp, purchase_date, horizon_days)
        self.latest_resolution = resolution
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
        self._emit_step("compare_alternatives", "completed", summary, chart_json=resolution.baseline.to_dict())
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
        clean_rationale = scrubber.scrub_text(rationale.strip(), username=self._user.username)[
            :MAX_RATIONALE_CHARS
        ]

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
            f"Prepared proposal draft with {len(selected_options)} verified option(s) "
            f"(expires {proposal.expires_at.isoformat()})."
        )
        self._emit_step("prepare_proposal", "completed", summary)
        return {
            "proposal_id": str(proposal.id),
            "status": proposal.status,
            "state_version": proposal.state_version,
            "expires_at": proposal.expires_at.isoformat(),
            "option_count": len(selected_options),
            "rationale_recorded": bool(clean_rationale),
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
            if self.created_proposal is not None:
                self.created_proposal.options_json = selected_options
                self.created_proposal.expires_at = expires_at
                self.created_proposal.save(update_fields=["options_json", "expires_at"])
                return self.created_proposal
            proposal = Proposal.objects.create(
                run_id=self._run_id,
                user=self._user,
                state_version=self._state_version,
                options_json=selected_options,
                status="pending",
                expires_at=expires_at,
            )
            self.created_proposal = proposal
            return proposal
