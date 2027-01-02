"""Layanan bisnis atomik v2.0 dengan penguncian baris PostgreSQL, idempotensi, dan isolasi tenant."""

from __future__ import annotations

import re
import time
from datetime import date, datetime, time as dt_time, timedelta
from hashlib import sha256
from typing import Any
from uuid import UUID

from django.conf import settings
from django.db import IntegrityError, transaction
from django.db.models import Count

import engine
import scrubber
from core.auth import create_token_pair
from core.errors import ApiError
from core.models import (
    AccountProfile,
    AgendaEvent,
    AgendaOccurrenceRealization,
    AgentRun,
    AgentThread,
    FeedbackLog,
    IdempotencyRecord,
    Proposal,
    SavedPlan,
    SavingsGoal,
    Transaction,
    User,
)
from core.schemas import (
    BIGINT_MAX,
    BIGINT_MIN,
    MAX_CATEGORY_CHARS,
    MAX_DISPLAY_NAME_CHARS,
    MAX_ICON_CHARS,
    MAX_NOTE_CHARS,
    MAX_TITLE_CHARS,
    DecisionIn,
    MutateIn,
    PlanIn,
    RegisterIn,
)

F01_OPENING_RP = 500_000
F01_RESERVE_RP = 100_000
F01_RENT_AMOUNT_RP = 350_000
F01_HONOR_AMOUNT_RP = 300_000
PROPOSAL_TTL_MINUTES = 30
DEFAULT_HORIZON_DAYS = 14
WATCHDOG_LOOKAHEAD_DAYS = 3
MIN_USERNAME_LENGTH = 3
MIN_PASSWORD_LENGTH = 8
MAX_DRAFT_OPERATIONS = 10

VALID_AGENDA_EVENT_KINDS: tuple[str, ...] = (
    "bill",
    "essential",
    "income_fixed",
    "income_uncertain",
)
VALID_BEHAVIOR_PERIOD_DAYS: tuple[int, ...] = (7, 14, 30)
VALID_MUTATE_OPERATIONS: frozenset[str] = frozenset({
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
})

ENDPOINT_MUTATE = "/api/mutate"
ENDPOINT_DECISION = "/api/decision"

USERNAME_ALLOWED_RE = re.compile(r"^[A-Za-z0-9_.-]+$")
TX_TIME_RE = re.compile(r"^(\d{2}):(\d{2})(?::(\d{2}))?$")
KEEP_PURCHASE_HINT_RE = re.compile(
    r"(?i)\b(?:keep\s+(?:the\s+)?purchase|pertahankan\s+pembelian|jangan\s+(?:kurangi|batasi|tunda)\s+pembelian|"
    r"tetap\s+beli|defer\s+(?:my\s+)?(?:flexible\s+)?goals?|tunda\s+(?:target|tujuan))\b"
)


def prefers_keep_purchase(constraint: str | None) -> bool:
    """Deteksi apakah kendala pengguna meminta pembelian dipertahankan lewat penundaan target."""
    return bool(constraint and KEEP_PURCHASE_HINT_RE.search(constraint))


def _format_rp(amount_rp: int) -> str:
    sign = "-" if amount_rp < 0 else ""
    return f"{sign}Rp{abs(amount_rp):,}".replace(",", ".")


def _format_tx_time(value: dt_time) -> str:
    return value.strftime("%H:%M")


def _parse_tx_time(raw: str | dt_time | None, *, default_now: bool = False) -> dt_time:
    if raw is None or (isinstance(raw, str) and not raw.strip()):
        if default_now:
            return datetime.now(engine.JAKARTA_TZ).time().replace(second=0, microsecond=0)
        return dt_time(0, 0)
    if isinstance(raw, dt_time):
        return raw.replace(microsecond=0)
    if not isinstance(raw, str):
        raise ApiError(422, "VALIDATION_ERROR", "tx_time must be formatted as HH:MM or HH:MM:SS.")
    match = TX_TIME_RE.match(raw.strip())
    if not match:
        raise ApiError(422, "VALIDATION_ERROR", "tx_time must be formatted as HH:MM or HH:MM:SS.")
    hour = int(match.group(1))
    minute = int(match.group(2))
    second = int(match.group(3)) if match.group(3) is not None else 0
    if not (0 <= hour <= 23 and 0 <= minute <= 59 and 0 <= second <= 59):
        raise ApiError(422, "VALIDATION_ERROR", "tx_time contains an out-of-range clock value.")
    return dt_time(hour, minute, second)


def _lock_profile(user: User) -> AccountProfile:
    profile = AccountProfile.objects.select_for_update().filter(user=user).first()
    if profile is not None:
        return profile
    # Savepoint mencegah race condition saat inisialisasi profil pertama kali di PostgreSQL.
    try:
        with transaction.atomic():
            AccountProfile.objects.create(user=user)
    except IntegrityError:
        pass
    return AccountProfile.objects.select_for_update().get(user=user)


def _get_or_create_profile(user: User) -> AccountProfile:
    profile, _ = AccountProfile.objects.get_or_create(user=user)
    return profile


def _get_or_create_active_thread(user: User) -> AgentThread:
    thread = (
        AgentThread.objects.filter(user=user, is_active=True)
        .order_by("-updated_at", "-created_at")
        .first()
    )
    if thread is not None:
        return thread
    return AgentThread.objects.create(user=user, title="", is_active=True)


def _normalize_idempotency_key(raw_key: str | None) -> str:
    key = (raw_key or "").strip()
    if not key:
        raise ApiError(422, "MISSING_IDEMPOTENCY_KEY", "Idempotency-Key header is required.")
    if len(key) > 128:
        raise ApiError(422, "INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must be at most 128 characters.")
    return key


def _get_idempotency(user: User, key: str, endpoint: str) -> tuple[int, dict[str, Any]] | None:
    record = IdempotencyRecord.objects.filter(user=user, key=key, endpoint=endpoint).first()
    if record is None:
        return None
    return record.status_code, dict(record.response_json)


def _save_idempotency(
    user: User,
    key: str,
    endpoint: str,
    status_code: int,
    response_json: dict[str, Any],
) -> None:
    IdempotencyRecord.objects.create(
        user=user,
        key=key,
        endpoint=endpoint,
        status_code=status_code,
        response_json=response_json,
    )


def _mark_open_proposals_stale(user: User, exclude_id: UUID | None = None) -> int:
    qs = Proposal.objects.filter(user=user, status="pending")
    if exclude_id is not None:
        qs = qs.exclude(id=exclude_id)
    return qs.update(status="stale")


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
    return sha256(raw.encode("utf-8")).hexdigest()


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


def _to_engine_events(events: list[AgendaEvent]) -> list[engine.AgendaEvent]:
    # Allowlist skema ketat: hanya field numerik/tanggal/kode tanpa title/note/PII.
    return [
        engine.AgendaEvent(
            id=str(ev.id),
            kind=ev.kind,
            amount_rp=ev.amount_rp,
            due_date=ev.due_date,
            priority=ev.priority,
            repeat_rule=engine.parse_repeat_rule(ev.repeat_rule),
            realized_dates=tuple(r.occurrence_date for r in ev.realizations.all()),
        )
        for ev in events
    ]


def _to_engine_goals(goals: list[SavingsGoal]) -> list[engine.SavingsGoal]:
    return [
        engine.SavingsGoal(
            id=str(g.id),
            target_rp=g.target_rp,
            saved_rp=g.saved_rp,
            due_date=g.due_date,
            priority=g.priority,
            deferred_until=g.deferred_until,
            title=g.title,
        )
        for g in goals
    ]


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
    return plan.cap_rp if plan is not None else None


def _deactivate_active_caps(user: User) -> int:
    return SavedPlan.objects.filter(
        user=user,
        action_type="cap",
        is_active=True,
    ).update(is_active=False)


def _compute_safe_to_spend_for_state(
    user: User,
    profile: AccountProfile,
    today: date,
    *,
    txs: list[Transaction] | None = None,
    events: list[AgendaEvent] | None = None,
    goals: list[SavingsGoal] | None = None,
    horizon_days: int = DEFAULT_HORIZON_DAYS,
) -> int:
    loaded_txs = txs if txs is not None else list(Transaction.objects.filter(user=user))
    loaded_events = (
        events
        if events is not None
        else list(AgendaEvent.objects.filter(user=user).prefetch_related("realizations"))
    )
    loaded_goals = goals if goals is not None else list(SavingsGoal.objects.filter(user=user))
    actual_balance_rp = engine.calculate_actual_balance(
        profile.opening_rp,
        _to_engine_transactions(loaded_txs),
        as_of=today,
    )
    baseline = engine.project_digital_twin(
        actual_balance_rp=actual_balance_rp,
        reserve_rp=profile.reserve_rp,
        events=_to_engine_events(loaded_events),
        today=today,
        horizon_days=horizon_days,
        goals=_to_engine_goals(loaded_goals),
    )
    active_cap_rp = _get_active_cap_rp(user, today)
    return engine.compute_safe_to_spend(baseline, active_cap_rp=active_cap_rp)


def _build_rejection_penalties(user: User, *, use_history: bool = True) -> dict[str, float]:
    if not use_history:
        return {}
    rows = (
        FeedbackLog.objects.filter(user=user, decision="reject")
        .values("strategy_type")
        .annotate(count=Count("id"))
    )
    return {row["strategy_type"]: float(row["count"]) for row in rows}


def _compute_watchdog_alert(
    today: date,
    events: list[AgendaEvent],
    baseline: engine.DigitalTwinResult,
) -> dict[str, Any] | None:
    cons = baseline.scenarios["conservative"]
    overdue_income_count = 0
    upcoming_obligation = False
    lookahead_end = today + timedelta(days=WATCHDOG_LOOKAHEAD_DAYS)

    for ev in events:
        realized_dates = {r.occurrence_date for r in ev.realizations.all()}
        eng_ev = engine.AgendaEvent(
            id=str(ev.id),
            kind=ev.kind,
            amount_rp=ev.amount_rp,
            due_date=ev.due_date,
            priority=ev.priority,
            repeat_rule=engine.parse_repeat_rule(ev.repeat_rule),
            realized_dates=tuple(realized_dates),
        )
        if ev.kind == "income_uncertain" and engine.has_overdue_unpaid_occurrence(eng_ev, today):
            overdue_income_count += 1
        elif ev.kind in ("bill", "essential") and not upcoming_obligation:
            occs = engine.expand_agenda_occurrences(
                eng_ev,
                range_start=today,
                range_end=lookahead_end,
                include_overdue=False,
            )
            if any(not occ.realized for occ in occs):
                upcoming_obligation = True

    if not cons.is_safe and cons.first_breach_date is not None:
        reason = "overdue_income_and_breach" if overdue_income_count > 0 else "projected_reserve_breach"
        message = (
            f"Projected balance falls {_format_rp(cons.max_shortfall_rp)} below reserve "
            f"on {cons.first_breach_date.isoformat()}. Run a recovery plan?"
        )
        if overdue_income_count > 0:
            message = (
                f"{overdue_income_count} uncertain income item(s) are overdue and "
                f"projected balance breaches reserve on {cons.first_breach_date.isoformat()} "
                f"by {_format_rp(cons.max_shortfall_rp)}. Run a recovery plan?"
            )
        return {
            "severity": "critical",
            "reason": reason,
            "message": message,
            "first_breach_date": cons.first_breach_date,
            "max_shortfall_rp": cons.max_shortfall_rp,
            "overdue_income_count": overdue_income_count,
        }

    if overdue_income_count > 0 and upcoming_obligation:
        return {
            "severity": "warning",
            "reason": "overdue_income_upcoming_obligation",
            "message": (
                f"{overdue_income_count} uncertain income item(s) are overdue with "
                "upcoming obligations due soon. Check your recovery options?"
            ),
            "first_breach_date": None,
            "max_shortfall_rp": 0,
            "overdue_income_count": overdue_income_count,
        }
    return None


def _serialize_transaction(tx: Transaction) -> dict[str, Any]:
    return {
        "id": tx.id,
        "tx_type": tx.tx_type,
        "title": tx.title,
        "amount_rp": tx.amount_rp,
        "category": tx.category,
        "tx_date": tx.tx_date,
        "tx_time": _format_tx_time(tx.tx_time),
        "note": tx.note,
        "goal_id": str(tx.goal_id) if tx.goal_id else None,
        "dedup_hash": tx.dedup_hash,
        "created_at": tx.created_at,
    }


def _serialize_event(ev: AgendaEvent) -> dict[str, Any]:
    return {
        "id": ev.id,
        "kind": ev.kind,
        "title": ev.title,
        "amount_rp": ev.amount_rp,
        "due_date": ev.due_date,
        "priority": ev.priority,
        "repeat_rule": engine.parse_repeat_rule(ev.repeat_rule).to_dict(),
        "realized_dates": sorted(r.occurrence_date.isoformat() for r in ev.realizations.all()),
        "created_at": ev.created_at,
    }


def _serialize_goal(goal: SavingsGoal) -> dict[str, Any]:
    return {
        "id": goal.id,
        "title": goal.title,
        "target_rp": goal.target_rp,
        "saved_rp": goal.saved_rp,
        "due_date": goal.due_date,
        "priority": goal.priority,
        "icon": goal.icon,
        "deferred_until": goal.deferred_until,
        "created_at": goal.created_at,
        "updated_at": goal.updated_at,
    }


def _serialize_saved_plan(plan: SavedPlan) -> dict[str, Any]:
    return {
        "id": plan.id,
        "proposal_id": plan.proposal_id,
        "option_id": plan.option_id,
        "action_type": plan.action_type,
        "cap_rp": plan.cap_rp,
        "target_date": plan.target_date,
        "deferred_goals_json": list(plan.deferred_goals_json),
        "is_active": plan.is_active,
        "applied_at": plan.applied_at,
    }


def _require_positive_int(value: Any, field: str) -> int:
    if value is None:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} is required.")
    if isinstance(value, bool) or not isinstance(value, int) or value <= 0:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a positive integer.")
    if value > BIGINT_MAX:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} exceeds maximum supported Rupiah amount.")
    return value


def _require_nonneg_int(value: Any, field: str) -> int:
    if value is None:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} is required.")
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a non-negative integer.")
    if value > BIGINT_MAX:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} exceeds maximum supported Rupiah amount.")
    return value


def _require_int_bounds(
    value: Any,
    field: str,
    *,
    min_value: int,
    max_value: int,
) -> int:
    if value is None or isinstance(value, bool) or not isinstance(value, int):
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be an integer.")
    if not (min_value <= value <= max_value):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"{field} must be between {min_value} and {max_value}.",
        )
    return value


def _parse_uuid_param(raw: Any, field: str) -> UUID:
    if raw is None:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} is required.")
    if isinstance(raw, UUID):
        return raw
    try:
        return UUID(str(raw))
    except (ValueError, TypeError) as exc:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a valid UUID.") from exc


def _parse_date_param(raw: Any, field: str, *, allow_none: bool = False) -> date | None:
    if raw is None or (isinstance(raw, str) and not raw.strip()):
        if allow_none:
            return None
        raise ApiError(422, "VALIDATION_ERROR", f"{field} is required.")
    if isinstance(raw, datetime):
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a YYYY-MM-DD date.")
    if isinstance(raw, date):
        return raw
    if isinstance(raw, str):
        try:
            return date.fromisoformat(raw.strip())
        except ValueError as exc:
            raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a valid YYYY-MM-DD date.") from exc
    raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a valid YYYY-MM-DD date.")


def _parse_repeat_rule_param(raw: Any, *, due_date: date | None = None) -> dict[str, Any]:
    if raw is None:
        return engine.RepeatRule().to_dict()
    if hasattr(raw, "model_dump"):
        raw_value = raw.model_dump(mode="python")
    else:
        raw_value = raw
    try:
        rule = engine.parse_repeat_rule(raw_value)
    except ValueError as exc:
        raise ApiError(422, "VALIDATION_ERROR", f"Invalid repeat_rule: {exc}") from exc
    if rule.end_type == "until" and rule.until is not None and due_date is not None and rule.until < due_date:
        raise ApiError(422, "VALIDATION_ERROR", "repeat_rule.until cannot be before due_date.")
    return rule.to_dict()


def _validate_max_len(value: str, field: str, max_len: int) -> str:
    if len(value) > max_len:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be at most {max_len} characters.")
    return value


def _apply_single_mutation(
    user: User,
    profile: AccountProfile,
    op: str,
    params: dict[str, Any],
    today: date,
) -> tuple[bool, str | None, str]:
    """Terapkan satu operasi mutasi tervalidasi di dalam transaksi dan row lock yang sama."""
    if op == "add_transaction":
        tx_type = params.get("tx_type")
        if tx_type not in ("income", "expense"):
            raise ApiError(422, "VALIDATION_ERROR", "tx_type must be 'income' or 'expense'.")
        amount_rp = _require_positive_int(params.get("amount_rp"), "amount_rp")
        tx_date = _parse_date_param(params.get("tx_date"), "tx_date", allow_none=True) or today
        if tx_date > today:
            raise ApiError(
                422,
                "VALIDATION_ERROR",
                "tx_date cannot be in the future; use agenda events for scheduled items.",
            )
        raw_category = params.get("category")
        category = _validate_max_len(
            (str(raw_category).strip() if raw_category is not None else "") or "general",
            "category",
            MAX_CATEGORY_CHARS,
        )
        raw_note = params.get("note")
        note = _validate_max_len(
            str(raw_note).strip() if raw_note is not None else "",
            "note",
            MAX_NOTE_CHARS,
        )
        raw_title = params.get("title")
        title_text = str(raw_title).strip() if raw_title is not None else ""
        if title_text:
            title = _validate_max_len(title_text, "title", MAX_TITLE_CHARS)
        else:
            # Jangan pernah memakai note privat sebagai fallback judul transaksi (cegah kebocoran PII).
            title = (category or "Transaksi")[:MAX_TITLE_CHARS]
        tx_time = _parse_tx_time(params.get("tx_time"), default_now=True)
        dedup_hash = _compute_dedup_hash(user.id, tx_type, amount_rp, category, tx_date, title, note)
        duplicate_warning = Transaction.objects.filter(user=user, dedup_hash=dedup_hash).exists()
        tx = Transaction.objects.create(
            user=user,
            tx_type=tx_type,
            title=title,
            amount_rp=amount_rp,
            category=category,
            tx_date=tx_date,
            tx_time=tx_time,
            note=note,
            dedup_hash=dedup_hash,
        )
        _deactivate_active_caps(user)
        return duplicate_warning, str(tx.id), "Transaction recorded."

    if op == "update_transaction":
        tx_id = _parse_uuid_param(params.get("transaction_id"), "transaction_id")
        tx = Transaction.objects.select_for_update().filter(id=tx_id).first()
        if tx is None:
            raise ApiError(404, "NOT_FOUND", "Transaction not found.")
        if tx.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot modify another account's transaction.")

        old_amount = tx.amount_rp
        if "tx_type" in params and params["tx_type"] is not None:
            if params["tx_type"] not in ("income", "expense"):
                raise ApiError(422, "VALIDATION_ERROR", "tx_type must be 'income' or 'expense'.")
            tx.tx_type = params["tx_type"]
        if "amount_rp" in params and params["amount_rp"] is not None:
            tx.amount_rp = _require_positive_int(params["amount_rp"], "amount_rp")
        if "category" in params and params["category"] is not None:
            tx.category = _validate_max_len(
                str(params["category"]).strip() or "general",
                "category",
                MAX_CATEGORY_CHARS,
            )
        if "tx_date" in params and params["tx_date"] is not None:
            new_date = _parse_date_param(params["tx_date"], "tx_date", allow_none=False)
            assert new_date is not None
            if new_date > today:
                raise ApiError(
                    422,
                    "VALIDATION_ERROR",
                    "tx_date cannot be in the future; use agenda events for scheduled items.",
                )
            tx.tx_date = new_date
        if "tx_time" in params and params["tx_time"] is not None:
            tx.tx_time = _parse_tx_time(params["tx_time"], default_now=False)
        if "note" in params and params["note"] is not None:
            tx.note = _validate_max_len(str(params["note"]).strip(), "note", MAX_NOTE_CHARS)
        if "title" in params and params["title"] is not None:
            tx.title = _validate_max_len(str(params["title"]).strip(), "title", MAX_TITLE_CHARS)

        update_fields = [
            "tx_type",
            "title",
            "amount_rp",
            "category",
            "tx_date",
            "tx_time",
            "note",
            "dedup_hash",
        ]
        # Sinkronkan SavingsGoal.saved_rp saat transaksi kontribusi target diubah nominal/jenisnya.
        if tx.goal_id is not None:
            goal = SavingsGoal.objects.select_for_update().filter(id=tx.goal_id, user=user).first()
            if goal is not None:
                if tx.tx_type != "expense":
                    goal.saved_rp = max(0, goal.saved_rp - old_amount)
                    goal.save(update_fields=["saved_rp", "updated_at"])
                    tx.goal = None
                    update_fields.append("goal")
                elif tx.amount_rp != old_amount:
                    new_saved = goal.saved_rp - old_amount + tx.amount_rp
                    if new_saved > goal.target_rp:
                        raise ApiError(
                            422,
                            "VALIDATION_ERROR",
                            "Updated amount would exceed savings goal target_rp.",
                        )
                    goal.saved_rp = max(0, new_saved)
                    goal.save(update_fields=["saved_rp", "updated_at"])

        tx.dedup_hash = _compute_dedup_hash(
            user.id, tx.tx_type, tx.amount_rp, tx.category, tx.tx_date, tx.title, tx.note
        )
        tx.save(update_fields=update_fields)
        _deactivate_active_caps(user)
        return False, str(tx.id), "Transaction updated."

    if op == "delete_transaction":
        tx_id = _parse_uuid_param(params.get("transaction_id"), "transaction_id")
        tx = Transaction.objects.select_for_update().filter(id=tx_id).first()
        if tx is None:
            raise ApiError(404, "NOT_FOUND", "Transaction not found.")
        if tx.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot delete another account's transaction.")
        if tx.goal_id is not None:
            goal = SavingsGoal.objects.select_for_update().filter(id=tx.goal_id, user=user).first()
            if goal is not None:
                goal.saved_rp = max(0, goal.saved_rp - tx.amount_rp)
                goal.save(update_fields=["saved_rp", "updated_at"])
        AgendaOccurrenceRealization.objects.filter(user=user, realized_tx=tx).delete()
        tx.delete()
        _deactivate_active_caps(user)
        return False, None, "Transaction deleted."

    if op == "add_agenda_event":
        kind = params.get("kind")
        if kind not in VALID_AGENDA_EVENT_KINDS:
            raise ApiError(422, "VALIDATION_ERROR", "Invalid agenda event kind.")
        amount_rp = _require_positive_int(params.get("amount_rp"), "amount_rp")
        due_date = _parse_date_param(params.get("due_date"), "due_date", allow_none=False)
        assert due_date is not None
        title = _validate_max_len(str(params.get("title") or "").strip(), "title", MAX_TITLE_CHARS)
        if not title:
            raise ApiError(422, "VALIDATION_ERROR", "title is required.")
        raw_priority = params.get("priority")
        priority = (
            3
            if raw_priority is None
            else _require_int_bounds(raw_priority, "priority", min_value=1, max_value=5)
        )
        repeat_rule = _parse_repeat_rule_param(params.get("repeat_rule"), due_date=due_date)
        ev = AgendaEvent.objects.create(
            user=user,
            kind=kind,
            title=title,
            amount_rp=amount_rp,
            due_date=due_date,
            priority=priority,
            repeat_rule=repeat_rule,
        )
        return False, str(ev.id), "Agenda event created."

    if op == "update_agenda_event":
        ev_id = _parse_uuid_param(params.get("agenda_event_id"), "agenda_event_id")
        ev = AgendaEvent.objects.select_for_update().filter(id=ev_id).first()
        if ev is None:
            raise ApiError(404, "NOT_FOUND", "Agenda event not found.")
        if ev.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot modify another account's agenda event.")

        if "kind" in params and params["kind"] is not None:
            if params["kind"] not in VALID_AGENDA_EVENT_KINDS:
                raise ApiError(422, "VALIDATION_ERROR", "Invalid agenda event kind.")
            ev.kind = params["kind"]
        if "title" in params and params["title"] is not None:
            new_title = _validate_max_len(str(params["title"]).strip(), "title", MAX_TITLE_CHARS)
            if not new_title:
                raise ApiError(422, "VALIDATION_ERROR", "title cannot be empty.")
            ev.title = new_title
        if "amount_rp" in params and params["amount_rp"] is not None:
            ev.amount_rp = _require_positive_int(params["amount_rp"], "amount_rp")
        if "due_date" in params and params["due_date"] is not None:
            new_due = _parse_date_param(params["due_date"], "due_date", allow_none=False)
            assert new_due is not None
            ev.due_date = new_due
        if "priority" in params and params["priority"] is not None:
            ev.priority = _require_int_bounds(params["priority"], "priority", min_value=1, max_value=5)
        if "repeat_rule" in params and params["repeat_rule"] is not None:
            ev.repeat_rule = _parse_repeat_rule_param(params["repeat_rule"], due_date=ev.due_date)
        else:
            ev.repeat_rule = _parse_repeat_rule_param(ev.repeat_rule, due_date=ev.due_date)

        ev.save(update_fields=["kind", "title", "amount_rp", "due_date", "priority", "repeat_rule"])
        return False, str(ev.id), "Agenda event updated."

    if op == "delete_agenda_event":
        ev_id = _parse_uuid_param(params.get("agenda_event_id"), "agenda_event_id")
        ev = AgendaEvent.objects.filter(id=ev_id).first()
        if ev is None:
            raise ApiError(404, "NOT_FOUND", "Agenda event not found.")
        if ev.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot delete another account's agenda event.")
        ev.delete()
        return False, None, "Agenda event deleted."

    if op == "realize_agenda_event":
        ev_id = _parse_uuid_param(params.get("agenda_event_id"), "agenda_event_id")
        ev = AgendaEvent.objects.select_for_update().filter(id=ev_id).first()
        if ev is None:
            raise ApiError(404, "NOT_FOUND", "Agenda event not found.")
        if ev.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot realize another account's agenda event.")

        occ_date = _parse_date_param(params.get("occurrence_date"), "occurrence_date", allow_none=True) or ev.due_date
        eng_ev = engine.AgendaEvent(
            id=str(ev.id),
            kind=ev.kind,
            amount_rp=ev.amount_rp,
            due_date=ev.due_date,
            priority=ev.priority,
            repeat_rule=engine.parse_repeat_rule(ev.repeat_rule),
        )
        if not engine.is_scheduled_occurrence(eng_ev, occ_date):
            raise ApiError(
                422,
                "INVALID_OCCURRENCE_DATE",
                f"occurrence_date {occ_date.isoformat()} does not match this agenda event's schedule.",
            )
        if AgendaOccurrenceRealization.objects.filter(agenda_event=ev, occurrence_date=occ_date).exists():
            raise ApiError(409, "ALREADY_REALIZED", "Agenda occurrence has already been realized.")

        tx_type = "income" if ev.kind in engine.INCOME_KINDS else "expense"
        tx_date = _parse_date_param(params.get("tx_date"), "tx_date", allow_none=True) or today
        if tx_date > today:
            raise ApiError(422, "VALIDATION_ERROR", "tx_date cannot be in the future.")
        tx_time = _parse_tx_time(params.get("tx_time"), default_now=True)
        raw_category = params.get("category")
        category = _validate_max_len(
            (str(raw_category).strip() if raw_category is not None else "") or ev.kind,
            "category",
            MAX_CATEGORY_CHARS,
        )
        raw_note = params.get("note")
        note_text = str(raw_note).strip() if raw_note is not None else ""
        note = _validate_max_len(
            note_text or f"Realized: {ev.title} ({occ_date.isoformat()})",
            "note",
            MAX_NOTE_CHARS,
        )
        title = ev.title[:MAX_TITLE_CHARS]
        dedup_hash = _compute_dedup_hash(user.id, tx_type, ev.amount_rp, category, tx_date, title, note)
        duplicate_warning = Transaction.objects.filter(user=user, dedup_hash=dedup_hash).exists()
        try:
            with transaction.atomic():
                tx = Transaction.objects.create(
                    user=user,
                    tx_type=tx_type,
                    title=title,
                    amount_rp=ev.amount_rp,
                    category=category,
                    tx_date=tx_date,
                    tx_time=tx_time,
                    note=note,
                    dedup_hash=dedup_hash,
                )
                AgendaOccurrenceRealization.objects.create(
                    user=user,
                    agenda_event=ev,
                    occurrence_date=occ_date,
                    realized_tx=tx,
                )
        except IntegrityError as exc:
            raise ApiError(
                409,
                "ALREADY_REALIZED",
                "Agenda occurrence has already been realized.",
            ) from exc
        _deactivate_active_caps(user)
        return duplicate_warning, str(tx.id), "Agenda event realized into transaction."

    if op == "add_goal":
        title = _validate_max_len(str(params.get("title") or "").strip(), "title", MAX_TITLE_CHARS)
        if not title:
            raise ApiError(422, "VALIDATION_ERROR", "title is required.")
        target_rp = _require_positive_int(params.get("target_rp"), "target_rp")
        due_date = _parse_date_param(params.get("due_date"), "due_date", allow_none=False)
        assert due_date is not None
        raw_saved = params.get("saved_rp")
        saved_rp = 0 if raw_saved is None else _require_nonneg_int(raw_saved, "saved_rp")
        if saved_rp > target_rp:
            raise ApiError(422, "VALIDATION_ERROR", "saved_rp cannot exceed target_rp.")
        raw_priority = params.get("priority")
        priority = (
            3
            if raw_priority is None
            else _require_int_bounds(raw_priority, "priority", min_value=1, max_value=5)
        )
        raw_icon = params.get("icon")
        icon = _validate_max_len(
            (str(raw_icon).strip() if raw_icon is not None else "") or "target",
            "icon",
            MAX_ICON_CHARS,
        )
        deferred_until = _parse_date_param(params.get("deferred_until"), "deferred_until", allow_none=True)
        goal = SavingsGoal.objects.create(
            user=user,
            title=title,
            target_rp=target_rp,
            saved_rp=saved_rp,
            due_date=due_date,
            priority=priority,
            icon=icon,
            deferred_until=deferred_until,
        )
        return False, str(goal.id), "Savings goal created."

    if op == "update_goal":
        goal_id = _parse_uuid_param(params.get("goal_id"), "goal_id")
        goal = SavingsGoal.objects.select_for_update().filter(id=goal_id).first()
        if goal is None:
            raise ApiError(404, "NOT_FOUND", "Savings goal not found.")
        if goal.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot modify another account's savings goal.")

        if "title" in params and params["title"] is not None:
            new_title = _validate_max_len(str(params["title"]).strip(), "title", MAX_TITLE_CHARS)
            if not new_title:
                raise ApiError(422, "VALIDATION_ERROR", "title cannot be empty.")
            goal.title = new_title
        if "target_rp" in params and params["target_rp"] is not None:
            goal.target_rp = _require_positive_int(params["target_rp"], "target_rp")
        if "saved_rp" in params and params["saved_rp"] is not None:
            goal.saved_rp = _require_nonneg_int(params["saved_rp"], "saved_rp")
        if "due_date" in params and params["due_date"] is not None:
            new_due = _parse_date_param(params["due_date"], "due_date", allow_none=False)
            assert new_due is not None
            goal.due_date = new_due
        if "priority" in params and params["priority"] is not None:
            goal.priority = _require_int_bounds(params["priority"], "priority", min_value=1, max_value=5)
        if "icon" in params and params["icon"] is not None:
            goal.icon = _validate_max_len(
                str(params["icon"]).strip() or "target",
                "icon",
                MAX_ICON_CHARS,
            )
        if "deferred_until" in params:
            goal.deferred_until = _parse_date_param(
                params["deferred_until"],
                "deferred_until",
                allow_none=True,
            )

        if goal.saved_rp > goal.target_rp:
            raise ApiError(422, "VALIDATION_ERROR", "saved_rp cannot exceed target_rp.")
        goal.save(
            update_fields=[
                "title",
                "target_rp",
                "saved_rp",
                "due_date",
                "priority",
                "icon",
                "deferred_until",
                "updated_at",
            ]
        )
        return False, str(goal.id), "Savings goal updated."

    if op == "delete_goal":
        goal_id = _parse_uuid_param(params.get("goal_id"), "goal_id")
        goal = SavingsGoal.objects.filter(id=goal_id).first()
        if goal is None:
            raise ApiError(404, "NOT_FOUND", "Savings goal not found.")
        if goal.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot delete another account's savings goal.")
        goal.delete()
        return False, None, "Savings goal deleted."

    if op == "contribute_goal":
        goal_id = _parse_uuid_param(params.get("goal_id"), "goal_id")
        amount_rp = _require_positive_int(params.get("amount_rp"), "amount_rp")
        goal = SavingsGoal.objects.select_for_update().filter(id=goal_id).first()
        if goal is None:
            raise ApiError(404, "NOT_FOUND", "Savings goal not found.")
        if goal.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot contribute to another account's savings goal.")
        remaining_rp = goal.target_rp - goal.saved_rp
        if amount_rp > remaining_rp:
            raise ApiError(
                422,
                "VALIDATION_ERROR",
                f"amount_rp exceeds remaining goal target ({_format_rp(remaining_rp)}).",
            )
        tx_date = _parse_date_param(params.get("tx_date"), "tx_date", allow_none=True) or today
        if tx_date > today:
            raise ApiError(422, "VALIDATION_ERROR", "tx_date cannot be in the future.")
        tx_time = _parse_tx_time(params.get("tx_time"), default_now=True)
        raw_note = params.get("note")
        note = _validate_max_len(
            str(raw_note).strip() if raw_note is not None else "",
            "note",
            MAX_NOTE_CHARS,
        )
        title = f"Tabungan: {goal.title}"[:MAX_TITLE_CHARS]
        category = "tabungan"
        dedup_hash = _compute_dedup_hash(user.id, "expense", amount_rp, category, tx_date, title, note)
        duplicate_warning = Transaction.objects.filter(user=user, dedup_hash=dedup_hash).exists()
        goal.saved_rp += amount_rp
        goal.save(update_fields=["saved_rp", "updated_at"])
        tx = Transaction.objects.create(
            user=user,
            tx_type="expense",
            title=title,
            amount_rp=amount_rp,
            category=category,
            tx_date=tx_date,
            tx_time=tx_time,
            note=note,
            goal=goal,
            dedup_hash=dedup_hash,
        )
        _deactivate_active_caps(user)
        return duplicate_warning, str(tx.id), "Goal contribution recorded."

    if op == "update_profile":
        profile_fields = (
            "display_name",
            "opening_rp",
            "target_actual_balance_rp",
            "reserve_rp",
            "use_history",
            "behavior_period_days",
            "ai_consent_granted",
        )
        if not any(params.get(field) is not None for field in profile_fields):
            raise ApiError(
                422,
                "VALIDATION_ERROR",
                "At least one profile field is required.",
            )

        updated_profile_fields: list[str] = []
        balance_or_reserve_changed = False

        if params.get("display_name") is not None:
            if not isinstance(params["display_name"], str):
                raise ApiError(422, "VALIDATION_ERROR", "display_name must be a string.")
            user.display_name = _validate_max_len(
                params["display_name"].strip(),
                "display_name",
                MAX_DISPLAY_NAME_CHARS,
            )
            user.save(update_fields=["display_name"])

        if params.get("target_actual_balance_rp") is not None:
            target_balance = _require_int_bounds(
                params["target_actual_balance_rp"],
                "target_actual_balance_rp",
                min_value=BIGINT_MIN,
                max_value=BIGINT_MAX,
            )
            txs = list(Transaction.objects.filter(user=user))
            current_balance = engine.calculate_actual_balance(
                profile.opening_rp,
                _to_engine_transactions(txs),
                as_of=today,
            )
            new_opening = profile.opening_rp + (target_balance - current_balance)
            if not (BIGINT_MIN <= new_opening <= BIGINT_MAX):
                raise ApiError(
                    422,
                    "VALIDATION_ERROR",
                    "Adjusted opening_rp exceeds PostgreSQL BIGINT bounds.",
                )
            profile.opening_rp = new_opening
            updated_profile_fields.append("opening_rp")
            balance_or_reserve_changed = True
        elif params.get("opening_rp") is not None:
            profile.opening_rp = _require_int_bounds(
                params["opening_rp"],
                "opening_rp",
                min_value=BIGINT_MIN,
                max_value=BIGINT_MAX,
            )
            updated_profile_fields.append("opening_rp")
            balance_or_reserve_changed = True

        if params.get("reserve_rp") is not None:
            profile.reserve_rp = _require_nonneg_int(params["reserve_rp"], "reserve_rp")
            updated_profile_fields.append("reserve_rp")
            balance_or_reserve_changed = True

        if params.get("use_history") is not None:
            if not isinstance(params["use_history"], bool):
                raise ApiError(422, "VALIDATION_ERROR", "use_history must be a boolean.")
            profile.use_history = params["use_history"]
            updated_profile_fields.append("use_history")

        if params.get("behavior_period_days") is not None:
            period = params["behavior_period_days"]
            if isinstance(period, bool) or not isinstance(period, int) or period not in VALID_BEHAVIOR_PERIOD_DAYS:
                raise ApiError(
                    422,
                    "VALIDATION_ERROR",
                    f"behavior_period_days must be one of {VALID_BEHAVIOR_PERIOD_DAYS}.",
                )
            profile.behavior_period_days = period
            updated_profile_fields.append("behavior_period_days")

        if params.get("ai_consent_granted") is not None:
            if not isinstance(params["ai_consent_granted"], bool):
                raise ApiError(422, "VALIDATION_ERROR", "ai_consent_granted must be a boolean.")
            profile.ai_consent_granted = params["ai_consent_granted"]
            profile.ai_consent_updated_at = engine.utc_now()
            updated_profile_fields.extend(["ai_consent_granted", "ai_consent_updated_at"])

        if updated_profile_fields:
            updated_profile_fields.append("updated_at")
            profile.save(update_fields=updated_profile_fields)
        if balance_or_reserve_changed:
            _deactivate_active_caps(user)
        return False, None, "Profile updated."

    raise ApiError(422, "VALIDATION_ERROR", f"Unsupported operation: {op}")


def register_user(payload: RegisterIn) -> tuple[User, dict[str, object]]:
    """Daftarkan akun non-demo baru yang terisolasi beserta profil dan pasangan token PyJWT."""
    username = payload.username.strip()
    if len(username) < MIN_USERNAME_LENGTH or not USERNAME_ALLOWED_RE.match(username):
        raise ApiError(
            422,
            "INVALID_USERNAME",
            "Username must be 3-150 characters using letters, numbers, '.', '_', or '-'.",
        )
    if len(payload.password) < MIN_PASSWORD_LENGTH or not payload.password.strip():
        raise ApiError(
            422,
            "WEAK_PASSWORD",
            "Password must be at least 8 characters.",
        )
    if payload.password != payload.confirm_password:
        raise ApiError(
            422,
            "PASSWORD_MISMATCH",
            "Password confirmation does not match.",
        )

    try:
        with transaction.atomic():
            if User.objects.filter(username__iexact=username).exists():
                raise ApiError(409, "USERNAME_TAKEN", "Username is already registered.")
            user = User.objects.create_user(
                username=username,
                display_name="",
                password=payload.password,
                is_demo=False,
            )
            AccountProfile.objects.create(
                user=user,
                opening_rp=0,
                reserve_rp=0,
                version=1,
            )
            tokens = create_token_pair(user)
    except IntegrityError as exc:
        raise ApiError(409, "USERNAME_TAKEN", "Username is already registered.") from exc
    return user, tokens


def reset_demo_f01(user: User) -> dict[str, Any]:
    """Reset akun demo terautentikasi ke skenario kanonis F01 dengan version=1."""
    if not user.is_demo:
        raise ApiError(403, "FORBIDDEN", "Demo reset is restricted strictly to demo accounts.")

    today = engine.today_jakarta()
    with transaction.atomic():
        profile = _lock_profile(user)
        AgendaOccurrenceRealization.objects.filter(user=user).delete()
        SavingsGoal.objects.filter(user=user).delete()
        SavedPlan.objects.filter(user=user).delete()
        FeedbackLog.objects.filter(user=user).delete()
        Proposal.objects.filter(user=user).delete()
        AgentRun.objects.filter(user=user).delete()
        AgentThread.objects.filter(user=user).delete()
        AgendaEvent.objects.filter(user=user).delete()
        Transaction.objects.filter(user=user).delete()
        IdempotencyRecord.objects.filter(user=user).delete()

        profile.opening_rp = F01_OPENING_RP
        profile.reserve_rp = F01_RESERVE_RP
        profile.version = 1
        profile.use_history = True
        profile.behavior_period_days = 14
        profile.ai_consent_granted = False
        profile.ai_consent_updated_at = None
        profile.save(
            update_fields=[
                "opening_rp",
                "reserve_rp",
                "version",
                "use_history",
                "behavior_period_days",
                "ai_consent_granted",
                "ai_consent_updated_at",
                "updated_at",
            ]
        )

        AgendaEvent.objects.create(
            user=user,
            kind="bill",
            title="Rent Bill (F01)",
            amount_rp=F01_RENT_AMOUNT_RP,
            due_date=today + timedelta(days=1),
            priority=5,
            repeat_rule={"preset": "none"},
        )
        AgendaEvent.objects.create(
            user=user,
            kind="income_uncertain",
            title="Uncertain Honor (F01)",
            amount_rp=F01_HONOR_AMOUNT_RP,
            due_date=today + timedelta(days=2),
            priority=3,
            repeat_rule={"preset": "none"},
        )

    state = get_user_state(user)
    state["message"] = "Demo account reset to canonical F01 state."
    return state


def get_user_state(user: User, horizon_days: int = DEFAULT_HORIZON_DAYS) -> dict[str, Any]:
    if horizon_days not in engine.ALLOWED_HORIZONS:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"horizon_days must be one of {engine.ALLOWED_HORIZONS}.",
        )

    today = engine.today_jakarta()
    profile = _get_or_create_profile(user)
    txs = list(Transaction.objects.filter(user=user).order_by("-tx_date", "-tx_time", "-created_at"))
    events = list(
        AgendaEvent.objects.filter(user=user)
        .prefetch_related("realizations")
        .order_by("due_date", "created_at")
    )
    goals = list(SavingsGoal.objects.filter(user=user).order_by("due_date", "priority", "created_at"))
    saved_plans = list(SavedPlan.objects.filter(user=user).order_by("-applied_at"))

    actual_balance_rp = engine.calculate_actual_balance(
        profile.opening_rp,
        _to_engine_transactions(txs),
        as_of=today,
    )
    baseline = engine.project_digital_twin(
        actual_balance_rp=actual_balance_rp,
        reserve_rp=profile.reserve_rp,
        events=_to_engine_events(events),
        today=today,
        horizon_days=horizon_days,
        goals=_to_engine_goals(goals),
    )
    active_cap_rp = _get_active_cap_rp(user, today)
    safe_to_spend_rp = engine.compute_safe_to_spend(baseline, active_cap_rp=active_cap_rp)
    watchdog_alert = _compute_watchdog_alert(today, events, baseline)

    active_thread = (
        AgentThread.objects.filter(user=user, is_active=True)
        .order_by("-updated_at", "-created_at")
        .first()
    )
    pending_proposal = (
        Proposal.objects.filter(
            user=user,
            status="pending",
            state_version=profile.version,
            expires_at__gt=engine.utc_now(),
        )
        .order_by("-created_at")
        .first()
    )

    return {
        "today": today,
        "version": profile.version,
        "user": {
            "id": user.id,
            "username": user.username,
            "display_name": user.display_name,
            "is_demo": user.is_demo,
        },
        "preferences": {
            "use_history": profile.use_history,
            "behavior_period_days": profile.behavior_period_days,
            "ai_consent_granted": profile.ai_consent_granted,
        },
        "opening_rp": profile.opening_rp,
        "actual_balance_rp": actual_balance_rp,
        "reserve_rp": profile.reserve_rp,
        "safe_to_spend_rp": safe_to_spend_rp,
        "active_cap_rp": active_cap_rp,
        "watchdog_alert": watchdog_alert,
        "transactions": [_serialize_transaction(tx) for tx in txs],
        "agenda_events": [_serialize_event(ev) for ev in events],
        "savings_goals": [_serialize_goal(goal) for goal in goals],
        "saved_plans": [_serialize_saved_plan(plan) for plan in saved_plans],
        "baseline_projection": baseline.to_dict(),
        "active_thread_id": active_thread.id if active_thread else None,
        "pending_run_id": pending_proposal.run_id if pending_proposal else None,
    }


def execute_mutation(
    user: User,
    payload: MutateIn,
    idempotency_key: str | None,
) -> tuple[int, dict[str, Any]]:
    key = _normalize_idempotency_key(idempotency_key)
    today = engine.today_jakarta()
    params = payload.model_dump(exclude={"operation", "expected_version"}, exclude_unset=True)

    with transaction.atomic():
        profile = _lock_profile(user)
        cached = _get_idempotency(user, key, ENDPOINT_MUTATE)
        if cached is not None:
            return cached

        if payload.expected_version != profile.version:
            raise ApiError(
                409,
                "STALE_VERSION",
                "Plan has changed. Recalculate before approving.",
                {"current_version": profile.version},
            )

        duplicate_warning, created_id, message = _apply_single_mutation(
            user,
            profile,
            payload.operation,
            params,
            today,
        )

        profile.version += 1
        profile.save(update_fields=["version", "updated_at"])
        stale_count = _mark_open_proposals_stale(user)

        txs = list(Transaction.objects.filter(user=user))
        events = list(AgendaEvent.objects.filter(user=user).prefetch_related("realizations"))
        goals = list(SavingsGoal.objects.filter(user=user))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
            as_of=today,
        )
        safe_to_spend_rp = _compute_safe_to_spend_for_state(
            user,
            profile,
            today,
            txs=txs,
            events=events,
            goals=goals,
        )

        response_json: dict[str, Any] = {
            "operation": payload.operation,
            "version": profile.version,
            "actual_balance_rp": actual_balance_rp,
            "opening_rp": profile.opening_rp,
            "reserve_rp": profile.reserve_rp,
            "safe_to_spend_rp": safe_to_spend_rp,
            "duplicate_warning": duplicate_warning,
            "created_id": created_id,
            "stale_proposals_marked": stale_count,
            "message": message,
        }
        _save_idempotency(user, key, ENDPOINT_MUTATE, 200, response_json)
        return 200, response_json


def execute_fallback_plan(user: User, payload: PlanIn) -> dict[str, Any]:
    """Jalankan simulasi deterministik lokal sebagai fallback otomatis tanpa mengubah saldo."""
    started = time.perf_counter()
    amount_rp = _require_nonneg_int(payload.amount_rp, "amount_rp")
    if payload.horizon_days not in engine.ALLOWED_HORIZONS:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"horizon_days must be one of {engine.ALLOWED_HORIZONS}.",
        )

    today = engine.today_jakarta()
    if payload.purchase_date < today:
        raise ApiError(422, "VALIDATION_ERROR", "purchase_date cannot be before today.")

    scrubbed_constraint = (
        scrubber.scrub_text(
            payload.user_constraint,
            username=user.username,
            display_name=user.display_name,
        )
        if payload.user_constraint
        else None
    )

    deferred_error: ApiError | None = None
    result_payload: dict[str, Any] | None = None
    with transaction.atomic():
        profile = _lock_profile(user)
        if payload.expected_version != profile.version:
            raise ApiError(
                409,
                "STALE_VERSION",
                "Plan has changed. Recalculate before approving.",
                {"current_version": profile.version},
            )

        txs = list(Transaction.objects.filter(user=user))
        events = list(AgendaEvent.objects.filter(user=user).prefetch_related("realizations"))
        goals = list(SavingsGoal.objects.filter(user=user))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
            as_of=today,
        )
        penalties = _build_rejection_penalties(user, use_history=profile.use_history)

        prefer_keep = prefers_keep_purchase(scrubbed_constraint)
        purchase_candidate = (
            engine.PurchaseCandidate(
                amount_rp=amount_rp,
                purchase_date=payload.purchase_date,
            )
            if amount_rp > 0
            else None
        )
        engine_events = _to_engine_events(events)
        engine_goals = _to_engine_goals(goals)
        resolution = engine.resolve_conflicts(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=engine_events,
            today=today,
            purchase=purchase_candidate,
            horizon_days=payload.horizon_days,
            rejection_penalties=penalties,
            allowed_actions=("keep",) if (prefer_keep and purchase_candidate is not None) else None,
            goals=engine_goals,
            include_safe_cap=(amount_rp > 0),
        )
        if prefer_keep and purchase_candidate is not None and not resolution.options:
            resolution = engine.resolve_conflicts(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=today,
                purchase=purchase_candidate,
                horizon_days=payload.horizon_days,
                rejection_penalties=penalties,
                goals=engine_goals,
                include_safe_cap=(amount_rp > 0),
            )

        latency_ms = max(0, int((time.perf_counter() - started) * 1000))
        trace = [
            {
                "step": "get_conflicts",
                "status": "completed",
                "summary": (
                    f"Conservative shortfall {_format_rp(resolution.max_shortfall_rp)} "
                    f"on {resolution.first_breach_date.isoformat()}"
                    if resolution.first_breach_date
                    else "No reserve breach detected under conservative scenario."
                ),
            },
            {
                "step": "compare_alternatives",
                "status": "completed",
                "summary": (
                    f"Evaluated {resolution.evaluated_combinations} goal combination(s) "
                    f"and {resolution.evaluated_candidates} candidate(s); "
                    f"{len(resolution.options)} safe option(s) returned."
                ),
            },
        ]
        notice = (
            f"{settings.APP_NAME} AI is temporarily unavailable — "
            "showing deterministic local simulation."
        )
        if amount_rp > 0:
            goal_text = (
                f"Evaluate purchase {_format_rp(amount_rp)} on "
                f"{payload.purchase_date.isoformat()} ({payload.horizon_days}d)"
            )
        else:
            goal_text = f"Evaluate baseline deficit recovery ({payload.horizon_days}d)"

        thread = _get_or_create_active_thread(user)
        run = AgentRun.objects.create(
            user=user,
            thread=thread,
            state_version=profile.version,
            goal_text=goal_text,
            user_constraint=scrubbed_constraint,
            mode="local_fallback",
            status="completed",
            assistant_message=notice,
            trace_json=trace,
            chart_json=resolution.baseline.to_dict(),
            latency_ms=latency_ms,
        )
        thread.save(update_fields=["updated_at"])

        if not resolution.options:
            # Simpan error dan lempar di luar blok atomic agar baris AgentRun tetap ter-commit.
            deferred_error = ApiError(
                422,
                "NO_SAFE_OPTIONS",
                "No safe option preserves reserve under conservative scenario.",
                {
                    "run_id": str(run.id),
                    "first_breach_date": (
                        resolution.first_breach_date.isoformat() if resolution.first_breach_date else None
                    ),
                    "max_shortfall_rp": resolution.max_shortfall_rp,
                    "baseline": resolution.baseline.to_dict(),
                    "options": [],
                },
            )
        else:
            from core.agent_tools import sign_option_id

            expires_at = engine.utc_now() + timedelta(minutes=PROPOSAL_TTL_MINUTES)
            serialized_options = []
            for opt in resolution.options:
                opt_dict = opt.to_dict()
                opt_dict["option_id"] = sign_option_id(opt.option_id, run.id, profile.version)
                serialized_options.append(opt_dict)
            proposal = Proposal.objects.create(
                run=run,
                user=user,
                state_version=profile.version,
                proposal_type="plan",
                options_json=serialized_options,
                status="pending",
                expires_at=expires_at,
            )

            result_payload = {
                "mode": "local_fallback",
                "run_id": run.id,
                "proposal_id": proposal.id,
                "state_version": profile.version,
                "expires_at": expires_at,
                "first_breach_date": resolution.first_breach_date,
                "max_shortfall_rp": resolution.max_shortfall_rp,
                "baseline": resolution.baseline.to_dict(),
                "options": serialized_options,
                "notice": notice,
            }

    if deferred_error is not None:
        raise deferred_error
    assert result_payload is not None
    return result_payload


def execute_decision(
    user: User,
    payload: DecisionIn,
    idempotency_key: str | None,
) -> tuple[int, dict[str, Any]]:
    """Komit keputusan manusia atas proposal rencana atau draf mutasi bertanda tangan HMAC."""
    key = _normalize_idempotency_key(idempotency_key)
    today = engine.today_jakarta()

    expired_error: ApiError | None = None
    with transaction.atomic():
        profile = _lock_profile(user)
        cached = _get_idempotency(user, key, ENDPOINT_DECISION)
        if cached is not None:
            return cached

        proposal = Proposal.objects.select_for_update().filter(id=payload.proposal_id).first()
        if proposal is None:
            raise ApiError(404, "NOT_FOUND", "Proposal not found.")
        if proposal.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot decide on another account's proposal.")

        if (
            payload.expected_version != profile.version
            or payload.proposal_version != proposal.state_version
            or proposal.state_version != profile.version
            or proposal.status == "stale"
        ):
            raise ApiError(
                409,
                "STALE_VERSION",
                "Plan has changed. Recalculate before approving.",
                {"current_version": profile.version},
            )

        if proposal.expires_at <= engine.utc_now():
            proposal.status = "expired"
            proposal.save(update_fields=["status"])
            # Simpan status expired sebelum melempar error agar tidak di-rollback.
            expired_error = ApiError(
                409,
                "PROPOSAL_EXPIRED",
                "Proposal has expired. Recalculate before approving.",
            )

        if expired_error is None:
            if proposal.status != "pending":
                raise ApiError(
                    409,
                    "PROPOSAL_ALREADY_DECIDED",
                    f"Proposal is already '{proposal.status}'.",
                )

            if proposal.proposal_type == "mutation_draft":
                txs = list(Transaction.objects.filter(user=user))
                events = list(AgendaEvent.objects.filter(user=user).prefetch_related("realizations"))
                goals = list(SavingsGoal.objects.filter(user=user))
                actual_balance_rp = engine.calculate_actual_balance(
                    profile.opening_rp,
                    _to_engine_transactions(txs),
                    as_of=today,
                )

                if payload.decision == "reject":
                    proposal.status = "rejected"
                    proposal.save(update_fields=["status"])
                    FeedbackLog.objects.create(
                        user=user,
                        proposal=proposal,
                        strategy_type="mutation_draft",
                        decision="reject",
                    )
                    safe_to_spend_rp = _compute_safe_to_spend_for_state(
                        user,
                        profile,
                        today,
                        txs=txs,
                        events=events,
                        goals=goals,
                    )
                    response_json: dict[str, Any] = {
                        "decision": "reject",
                        "proposal_id": str(proposal.id),
                        "proposal_type": "mutation_draft",
                        "proposal_status": "rejected",
                        "version": profile.version,
                        "actual_balance_rp": actual_balance_rp,
                        "safe_to_spend_rp": safe_to_spend_rp,
                        "saved_plan_id": None,
                        "cap_rp": None,
                        "target_date": None,
                        "deferred_goals": [],
                        "applied_operations_count": 0,
                        "message": "Mutation draft rejected.",
                    }
                    _save_idempotency(user, key, ENDPOINT_DECISION, 200, response_json)
                    return 200, response_json

                # Lazy import mencegah dependensi siklik antara core.services dan core.agent_tools.
                from core.agent_tools import verify_mutation_draft

                draft_payload = proposal.draft_payload_json
                if not isinstance(draft_payload, dict):
                    raise ApiError(
                        422,
                        "INVALID_DRAFT_SIGNATURE",
                        "Draft payload is missing or corrupted.",
                    )
                signature = draft_payload.get("signature")
                operations = draft_payload.get("operations")
                if (
                    not isinstance(signature, str)
                    or not signature
                    or not isinstance(operations, list)
                    or not (1 <= len(operations) <= MAX_DRAFT_OPERATIONS)
                ):
                    raise ApiError(
                        422,
                        "INVALID_DRAFT_SIGNATURE",
                        "Draft signature verification failed.",
                    )
                if not verify_mutation_draft(
                    signature,
                    operations,
                    proposal.user_id,
                    proposal.id,
                    proposal.run_id,
                    proposal.state_version,
                ):
                    raise ApiError(
                        422,
                        "INVALID_DRAFT_SIGNATURE",
                        "Draft signature verification failed.",
                    )

                for item in operations:
                    if not isinstance(item, dict):
                        raise ApiError(422, "VALIDATION_ERROR", "Draft operation entry must be an object.")
                    op_name = item.get("operation")
                    if not isinstance(op_name, str) or op_name not in VALID_MUTATE_OPERATIONS:
                        raise ApiError(422, "VALIDATION_ERROR", f"Unsupported draft operation: {op_name}")
                    raw_params = item.get("params", {})
                    if not isinstance(raw_params, dict):
                        raise ApiError(422, "VALIDATION_ERROR", "Draft operation params must be an object.")
                    _apply_single_mutation(user, profile, op_name, dict(raw_params), today)

                proposal.status = "approved"
                proposal.save(update_fields=["status"])
                FeedbackLog.objects.create(
                    user=user,
                    proposal=proposal,
                    strategy_type="mutation_draft",
                    decision="approve",
                )
                profile.version += 1
                profile.save(update_fields=["version", "updated_at"])
                _mark_open_proposals_stale(user, exclude_id=proposal.id)

                updated_txs = list(Transaction.objects.filter(user=user))
                updated_events = list(AgendaEvent.objects.filter(user=user).prefetch_related("realizations"))
                updated_goals = list(SavingsGoal.objects.filter(user=user))
                updated_balance_rp = engine.calculate_actual_balance(
                    profile.opening_rp,
                    _to_engine_transactions(updated_txs),
                    as_of=today,
                )
                safe_to_spend_rp = _compute_safe_to_spend_for_state(
                    user,
                    profile,
                    today,
                    txs=updated_txs,
                    events=updated_events,
                    goals=updated_goals,
                )
                response_json = {
                    "decision": "approve",
                    "proposal_id": str(proposal.id),
                    "proposal_type": "mutation_draft",
                    "proposal_status": "approved",
                    "version": profile.version,
                    "actual_balance_rp": updated_balance_rp,
                    "safe_to_spend_rp": safe_to_spend_rp,
                    "saved_plan_id": None,
                    "cap_rp": None,
                    "target_date": None,
                    "deferred_goals": [],
                    "applied_operations_count": len(operations),
                    "message": f"Applied {len(operations)} draft mutation operation(s).",
                }
                _save_idempotency(user, key, ENDPOINT_DECISION, 200, response_json)
                return 200, response_json

            if payload.decision == "approve" and not payload.option_id:
                raise ApiError(
                    422,
                    "VALIDATION_ERROR",
                    "option_id is required when approving a proposal.",
                )

            txs = list(Transaction.objects.filter(user=user))
            events = list(AgendaEvent.objects.filter(user=user).prefetch_related("realizations"))
            goals = list(SavingsGoal.objects.filter(user=user))
            actual_balance_rp = engine.calculate_actual_balance(
                profile.opening_rp,
                _to_engine_transactions(txs),
                as_of=today,
            )

            if payload.decision == "reject":
                strategy_type = "proposal"
                if payload.option_id:
                    matched = next(
                        (opt for opt in proposal.options_json if opt.get("option_id") == payload.option_id),
                        None,
                    )
                    if matched:
                        strategy_type = str(matched.get("action_type", "proposal"))
                elif proposal.options_json:
                    strategy_type = str(proposal.options_json[0].get("action_type", "proposal"))

                proposal.status = "rejected"
                proposal.save(update_fields=["status"])
                FeedbackLog.objects.create(
                    user=user,
                    proposal=proposal,
                    strategy_type=strategy_type,
                    decision="reject",
                )
                safe_to_spend_rp = _compute_safe_to_spend_for_state(
                    user,
                    profile,
                    today,
                    txs=txs,
                    events=events,
                    goals=goals,
                )
                response_json = {
                    "decision": "reject",
                    "proposal_id": str(proposal.id),
                    "proposal_type": "plan",
                    "proposal_status": "rejected",
                    "version": profile.version,
                    "actual_balance_rp": actual_balance_rp,
                    "safe_to_spend_rp": safe_to_spend_rp,
                    "saved_plan_id": None,
                    "cap_rp": None,
                    "target_date": None,
                    "deferred_goals": [],
                    "applied_operations_count": 0,
                    "message": "Proposal rejected and feedback recorded.",
                }
                _save_idempotency(user, key, ENDPOINT_DECISION, 200, response_json)
                return 200, response_json

            # Validasi ulang opsi terpilih dan perhitungan matematika di dalam row lock.
            selected = next(
                (opt for opt in proposal.options_json if opt.get("option_id") == payload.option_id),
                None,
            )
            if selected is None:
                raise ApiError(422, "INVALID_OPTION", "Selected option_id does not belong to this proposal.")

            action_type = str(selected["action_type"])
            purchase_amount_rp = int(selected["purchase_amount_rp"])
            purchase_date = engine.parse_date(str(selected["purchase_date"]))
            if purchase_date < today:
                proposal.status = "expired"
                proposal.save(update_fields=["status"])
                # Guard lintas tengah malam WIB agar status expired tersimpan tanpa HTTP 500 ValueError.
                expired_error = ApiError(
                    409,
                    "PROPOSAL_EXPIRED",
                    "Proposal purchase date is in the past. Recalculate before approving.",
                )
            else:
                from core.agent_tools import verify_signed_option_id

                deferred_ids = [str(gid) for gid in selected.get("deferred_goal_ids", [])]
                expected_engine_id = engine.compute_option_id(
                    action_type,  # type: ignore[arg-type]
                    purchase_amount_rp,
                    purchase_date,
                    tuple(deferred_ids),
                )
                if not verify_signed_option_id(
                    str(payload.option_id),
                    expected_engine_id,
                    proposal.run_id,
                    proposal.state_version,
                ):
                    raise ApiError(
                        422,
                        "INVALID_OPTION_SIGNATURE",
                        "Selected option signature verification failed.",
                    )
                horizon_days = int(selected.get("projection", {}).get("horizon_days", DEFAULT_HORIZON_DAYS))
                if horizon_days not in engine.ALLOWED_HORIZONS:
                    horizon_days = DEFAULT_HORIZON_DAYS

                purchase_candidate = (
                    engine.PurchaseCandidate(
                        amount_rp=purchase_amount_rp,
                        purchase_date=purchase_date,
                    )
                    if purchase_amount_rp > 0
                    else None
                )
                recheck = engine.project_digital_twin(
                    actual_balance_rp=actual_balance_rp,
                    reserve_rp=profile.reserve_rp,
                    events=_to_engine_events(events),
                    today=today,
                    horizon_days=horizon_days,
                    purchase=purchase_candidate,
                    deferred_goal_ids=deferred_ids,
                    goals=_to_engine_goals(goals),
                )
                if not recheck.scenarios["conservative"].is_safe:
                    raise ApiError(
                        422,
                        "MATH_RECHECK_FAILED",
                        "Selected option no longer satisfies conservative reserve constraint.",
                    )

                valid_deferred_uuids: list[UUID] = []
                for gid in deferred_ids:
                    try:
                        valid_deferred_uuids.append(UUID(gid))
                    except ValueError:
                        continue
                if valid_deferred_uuids:
                    SavingsGoal.objects.filter(user=user, id__in=valid_deferred_uuids).update(
                        deferred_until=today + timedelta(days=horizon_days)
                    )

                cap_rp = purchase_amount_rp if action_type == "cap" else None
                if action_type == "cap":
                    _deactivate_active_caps(user)

                proposal.status = "approved"
                proposal.save(update_fields=["status"])
                saved_plan = SavedPlan.objects.create(
                    user=user,
                    proposal=proposal,
                    option_id=str(payload.option_id),
                    action_type=action_type,
                    cap_rp=cap_rp,
                    target_date=purchase_date,
                    deferred_goals_json=deferred_ids,
                    is_active=True,
                )
                FeedbackLog.objects.create(
                    user=user,
                    proposal=proposal,
                    strategy_type=action_type,
                    decision="approve",
                )
                profile.version += 1
                profile.save(update_fields=["version", "updated_at"])
                _mark_open_proposals_stale(user, exclude_id=proposal.id)

                updated_goals = list(SavingsGoal.objects.filter(user=user))
                safe_to_spend_rp = _compute_safe_to_spend_for_state(
                    user,
                    profile,
                    today,
                    txs=txs,
                    events=events,
                    goals=updated_goals,
                )
                response_json = {
                    "decision": "approve",
                    "proposal_id": str(proposal.id),
                    "proposal_type": "plan",
                    "proposal_status": "approved",
                    "version": profile.version,
                    "actual_balance_rp": actual_balance_rp,
                    "safe_to_spend_rp": safe_to_spend_rp,
                    "saved_plan_id": str(saved_plan.id),
                    "cap_rp": cap_rp,
                    "target_date": purchase_date.isoformat(),
                    "deferred_goals": deferred_ids,
                    "applied_operations_count": 0,
                    "message": "Decision approved and saved plan created. Actual balance is unchanged.",
                }
                _save_idempotency(user, key, ENDPOINT_DECISION, 200, response_json)
                return 200, response_json

    raise expired_error
