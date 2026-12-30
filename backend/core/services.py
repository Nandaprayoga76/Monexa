"""Layanan bisnis atomik dengan penguncian baris PostgreSQL, idempotensi, dan isolasi tenant."""

from __future__ import annotations

import re
import time
from datetime import date, timedelta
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
    AgentRun,
    FeedbackLog,
    IdempotencyRecord,
    Proposal,
    SavedPlan,
    Transaction,
    User,
)
from core.schemas import BIGINT_MAX, BIGINT_MIN, DecisionIn, MutateIn, PlanIn, RegisterIn

F01_OPENING_RP = 500_000
F01_RESERVE_RP = 100_000
F01_RENT_AMOUNT_RP = 350_000
F01_HONOR_AMOUNT_RP = 300_000
PROPOSAL_TTL_MINUTES = 30
DEFAULT_HORIZON_DAYS = 14
WATCHDOG_LOOKAHEAD_DAYS = 3
MIN_USERNAME_LENGTH = 3
MIN_PASSWORD_LENGTH = 8

ENDPOINT_MUTATE = "/api/mutate"
ENDPOINT_DECISION = "/api/decision"

USERNAME_ALLOWED_RE = re.compile(r"^[A-Za-z0-9_.-]+$")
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
    note: str,
) -> str:
    raw = f"{user_id}|{tx_type}|{amount_rp}|{category.strip().lower()}|{tx_date.isoformat()}|{note.strip().lower()}"
    return sha256(raw.encode("utf-8")).hexdigest()


def _to_engine_transactions(txs: list[Transaction]) -> list[engine.Transaction]:
    return [
        engine.Transaction(tx_type=tx.tx_type, amount_rp=tx.amount_rp, tx_date=tx.tx_date)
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
            recurrence=ev.recurrence,
            realized_tx_id=str(ev.realized_tx_id) if ev.realized_tx_id else None,
        )
        for ev in events
    ]


def _build_rejection_penalties(user: User) -> dict[str, float]:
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
    overdue_income_count = sum(
        1
        for ev in events
        if ev.kind == "income_uncertain" and ev.realized_tx_id is None and ev.due_date < today
    )
    upcoming_obligation = any(
        ev.kind in ("bill", "essential")
        and ev.realized_tx_id is None
        and today <= ev.due_date <= today + timedelta(days=WATCHDOG_LOOKAHEAD_DAYS)
        for ev in events
    )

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
        "amount_rp": tx.amount_rp,
        "category": tx.category,
        "tx_date": tx.tx_date,
        "note": tx.note,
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
        "recurrence": ev.recurrence,
        "realized_tx_id": ev.realized_tx_id,
        "created_at": ev.created_at,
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
        "applied_at": plan.applied_at,
    }


def _require_positive_int(value: int | None, field: str) -> int:
    if value is None:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} is required.")
    try:
        if isinstance(value, bool) or not isinstance(value, int) or value <= 0:
            raise ValueError
    except ValueError as exc:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} must be a positive integer.") from exc
    if value > BIGINT_MAX:
        raise ApiError(422, "VALIDATION_ERROR", f"{field} exceeds maximum supported Rupiah amount.")
    return value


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
        SavedPlan.objects.filter(user=user).delete()
        FeedbackLog.objects.filter(user=user).delete()
        Proposal.objects.filter(user=user).delete()
        AgentRun.objects.filter(user=user).delete()
        AgendaEvent.objects.filter(user=user).delete()
        Transaction.objects.filter(user=user).delete()
        IdempotencyRecord.objects.filter(user=user).delete()

        profile.opening_rp = F01_OPENING_RP
        profile.reserve_rp = F01_RESERVE_RP
        profile.version = 1
        profile.save(update_fields=["opening_rp", "reserve_rp", "version", "updated_at"])

        AgendaEvent.objects.create(
            user=user,
            kind="bill",
            title="Rent Bill (F01)",
            amount_rp=F01_RENT_AMOUNT_RP,
            due_date=today + timedelta(days=1),
            priority=5,
            recurrence="none",
        )
        AgendaEvent.objects.create(
            user=user,
            kind="income_uncertain",
            title="Uncertain Honor (F01)",
            amount_rp=F01_HONOR_AMOUNT_RP,
            due_date=today + timedelta(days=2),
            priority=3,
            recurrence="none",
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
    txs = list(Transaction.objects.filter(user=user).order_by("-tx_date", "-created_at"))
    events = list(AgendaEvent.objects.filter(user=user).order_by("due_date", "created_at"))
    saved_plans = list(SavedPlan.objects.filter(user=user).order_by("-applied_at"))

    actual_balance_rp = engine.calculate_actual_balance(
        profile.opening_rp,
        _to_engine_transactions(txs),
    )
    baseline = engine.project_digital_twin(
        actual_balance_rp=actual_balance_rp,
        reserve_rp=profile.reserve_rp,
        events=_to_engine_events(events),
        today=today,
        horizon_days=horizon_days,
    )
    watchdog_alert = _compute_watchdog_alert(today, events, baseline)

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
        "opening_rp": profile.opening_rp,
        "actual_balance_rp": actual_balance_rp,
        "reserve_rp": profile.reserve_rp,
        "watchdog_alert": watchdog_alert,
        "transactions": [_serialize_transaction(tx) for tx in txs],
        "agenda_events": [_serialize_event(ev) for ev in events],
        "saved_plans": [_serialize_saved_plan(plan) for plan in saved_plans],
        "baseline_projection": baseline.to_dict(),
        "pending_run_id": pending_proposal.run_id if pending_proposal else None,
    }


def execute_mutation(
    user: User,
    payload: MutateIn,
    idempotency_key: str | None,
) -> tuple[int, dict[str, Any]]:
    key = _normalize_idempotency_key(idempotency_key)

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

        duplicate_warning = False
        created_id: str | None = None
        message = "Mutation applied."
        op = payload.operation

        if op == "add_transaction":
            if payload.tx_type not in ("income", "expense"):
                raise ApiError(422, "VALIDATION_ERROR", "tx_type must be 'income' or 'expense'.")
            amount_rp = _require_positive_int(payload.amount_rp, "amount_rp")
            tx_date = payload.tx_date or engine.today_jakarta()
            category = (payload.category or "general").strip() or "general"
            note = (payload.note or "").strip()
            dedup_hash = _compute_dedup_hash(user.id, payload.tx_type, amount_rp, category, tx_date, note)
            duplicate_warning = Transaction.objects.filter(user=user, dedup_hash=dedup_hash).exists()
            tx = Transaction.objects.create(
                user=user,
                tx_type=payload.tx_type,
                amount_rp=amount_rp,
                category=category,
                tx_date=tx_date,
                note=note,
                dedup_hash=dedup_hash,
            )
            created_id = str(tx.id)
            message = "Transaction recorded."

        elif op == "delete_transaction":
            if payload.transaction_id is None:
                raise ApiError(422, "VALIDATION_ERROR", "transaction_id is required.")
            tx = Transaction.objects.filter(id=payload.transaction_id).first()
            if tx is None:
                raise ApiError(404, "NOT_FOUND", "Transaction not found.")
            if tx.user_id != user.id:
                raise ApiError(403, "FORBIDDEN", "Cannot delete another account's transaction.")
            tx.delete()
            message = "Transaction deleted."

        elif op == "update_profile":
            if payload.opening_rp is None and payload.reserve_rp is None:
                raise ApiError(422, "VALIDATION_ERROR", "opening_rp or reserve_rp is required.")
            if payload.opening_rp is not None:
                if not (BIGINT_MIN <= payload.opening_rp <= BIGINT_MAX):
                    raise ApiError(422, "VALIDATION_ERROR", "opening_rp exceeds supported Rupiah bounds.")
                profile.opening_rp = payload.opening_rp
            if payload.reserve_rp is not None:
                if payload.reserve_rp < 0:
                    raise ApiError(422, "VALIDATION_ERROR", "reserve_rp must be >= 0.")
                if payload.reserve_rp > BIGINT_MAX:
                    raise ApiError(422, "VALIDATION_ERROR", "reserve_rp exceeds maximum supported Rupiah amount.")
                profile.reserve_rp = payload.reserve_rp
            message = "Profile updated."

        elif op == "add_agenda_event":
            if payload.kind not in engine.VALID_EVENT_KINDS:
                raise ApiError(422, "VALIDATION_ERROR", "Invalid agenda event kind.")
            amount_rp = _require_positive_int(payload.amount_rp, "amount_rp")
            if payload.due_date is None:
                raise ApiError(422, "VALIDATION_ERROR", "due_date is required.")
            title = (payload.title or "").strip()
            if not title:
                raise ApiError(422, "VALIDATION_ERROR", "title is required.")
            priority = 3 if payload.priority is None else payload.priority
            if not (1 <= priority <= 5):
                raise ApiError(422, "VALIDATION_ERROR", "priority must be between 1 and 5.")
            recurrence = payload.recurrence or "none"
            ev = AgendaEvent.objects.create(
                user=user,
                kind=payload.kind,
                title=title,
                amount_rp=amount_rp,
                due_date=payload.due_date,
                priority=priority,
                recurrence=recurrence,
            )
            created_id = str(ev.id)
            message = "Agenda event created."

        elif op == "delete_agenda_event":
            if payload.agenda_event_id is None:
                raise ApiError(422, "VALIDATION_ERROR", "agenda_event_id is required.")
            ev = AgendaEvent.objects.filter(id=payload.agenda_event_id).first()
            if ev is None:
                raise ApiError(404, "NOT_FOUND", "Agenda event not found.")
            if ev.user_id != user.id:
                raise ApiError(403, "FORBIDDEN", "Cannot delete another account's agenda event.")
            ev.delete()
            message = "Agenda event deleted."

        elif op == "realize_agenda_event":
            if payload.agenda_event_id is None:
                raise ApiError(422, "VALIDATION_ERROR", "agenda_event_id is required.")
            ev = AgendaEvent.objects.select_for_update().filter(id=payload.agenda_event_id).first()
            if ev is None:
                raise ApiError(404, "NOT_FOUND", "Agenda event not found.")
            if ev.user_id != user.id:
                raise ApiError(403, "FORBIDDEN", "Cannot realize another account's agenda event.")
            if ev.realized_tx_id is not None:
                raise ApiError(409, "ALREADY_REALIZED", "Agenda event has already been realized.")

            tx_type = "income" if ev.kind in engine.INCOME_KINDS else "expense"
            tx_date = payload.tx_date or engine.today_jakarta()
            category = (payload.category or ev.kind).strip() or ev.kind
            note = (payload.note or f"Realized: {ev.title}").strip()
            dedup_hash = _compute_dedup_hash(user.id, tx_type, ev.amount_rp, category, tx_date, note)
            duplicate_warning = Transaction.objects.filter(user=user, dedup_hash=dedup_hash).exists()
            tx = Transaction.objects.create(
                user=user,
                tx_type=tx_type,
                amount_rp=ev.amount_rp,
                category=category,
                tx_date=tx_date,
                note=note,
                dedup_hash=dedup_hash,
            )
            ev.realized_tx = tx
            ev.save(update_fields=["realized_tx"])
            created_id = str(tx.id)
            message = "Agenda event realized into transaction."

        else:
            raise ApiError(422, "VALIDATION_ERROR", f"Unsupported operation: {op}")

        profile.version += 1
        profile.save(update_fields=["opening_rp", "reserve_rp", "version", "updated_at"])
        stale_count = _mark_open_proposals_stale(user)

        txs = list(Transaction.objects.filter(user=user))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
        )

        response_json: dict[str, Any] = {
            "operation": op,
            "version": profile.version,
            "actual_balance_rp": actual_balance_rp,
            "opening_rp": profile.opening_rp,
            "reserve_rp": profile.reserve_rp,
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
    amount_rp = _require_positive_int(payload.amount_rp, "amount_rp")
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
        scrubber.scrub_text(payload.user_constraint, username=user.username)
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
        events = list(AgendaEvent.objects.filter(user=user))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
        )
        penalties = _build_rejection_penalties(user)

        prefer_keep = prefers_keep_purchase(scrubbed_constraint)
        purchase_candidate = engine.PurchaseCandidate(
            amount_rp=amount_rp,
            purchase_date=payload.purchase_date,
        )
        engine_events = _to_engine_events(events)
        resolution = engine.resolve_conflicts(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=profile.reserve_rp,
            events=engine_events,
            today=today,
            purchase=purchase_candidate,
            horizon_days=payload.horizon_days,
            rejection_penalties=penalties,
            allowed_actions=("keep",) if prefer_keep else None,
        )
        if prefer_keep and not resolution.options:
            resolution = engine.resolve_conflicts(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=today,
                purchase=purchase_candidate,
                horizon_days=payload.horizon_days,
                rejection_penalties=penalties,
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
        goal_text = f"Evaluate purchase {_format_rp(amount_rp)} on {payload.purchase_date.isoformat()} ({payload.horizon_days}d)"

        run = AgentRun.objects.create(
            user=user,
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
            expires_at = engine.utc_now() + timedelta(minutes=PROPOSAL_TTL_MINUTES)
            serialized_options = [opt.to_dict() for opt in resolution.options]
            proposal = Proposal.objects.create(
                run=run,
                user=user,
                state_version=profile.version,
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
    """Komit keputusan manusia atas proposal dengan validasi ulang pemilik, versi, dan matematika."""
    key = _normalize_idempotency_key(idempotency_key)
    if payload.decision == "approve" and not payload.option_id:
        raise ApiError(422, "VALIDATION_ERROR", "option_id is required when approving a proposal.")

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

            txs = list(Transaction.objects.filter(user=user))
            actual_balance_rp = engine.calculate_actual_balance(
                profile.opening_rp,
                _to_engine_transactions(txs),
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
                response_json: dict[str, Any] = {
                    "decision": "reject",
                    "proposal_id": str(proposal.id),
                    "proposal_status": "rejected",
                    "version": profile.version,
                    "actual_balance_rp": actual_balance_rp,
                    "saved_plan_id": None,
                    "cap_rp": None,
                    "target_date": None,
                    "deferred_goals": [],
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
            today = engine.today_jakarta()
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
                deferred_ids = [str(gid) for gid in selected.get("deferred_goal_ids", [])]
                horizon_days = int(selected.get("projection", {}).get("horizon_days", DEFAULT_HORIZON_DAYS))
                if horizon_days not in engine.ALLOWED_HORIZONS:
                    horizon_days = DEFAULT_HORIZON_DAYS

                events = list(AgendaEvent.objects.filter(user=user))
                recheck = engine.project_digital_twin(
                    actual_balance_rp=actual_balance_rp,
                    reserve_rp=profile.reserve_rp,
                    events=_to_engine_events(events),
                    today=today,
                    horizon_days=horizon_days,
                    purchase=engine.PurchaseCandidate(
                        amount_rp=purchase_amount_rp,
                        purchase_date=purchase_date,
                    ),
                    deferred_goal_ids=deferred_ids,
                )
                if not recheck.scenarios["conservative"].is_safe:
                    raise ApiError(
                        422,
                        "MATH_RECHECK_FAILED",
                        "Selected option no longer satisfies conservative reserve constraint.",
                    )

                cap_rp = purchase_amount_rp if action_type == "cap" else None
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

                response_json = {
                    "decision": "approve",
                    "proposal_id": str(proposal.id),
                    "proposal_status": "approved",
                    "version": profile.version,
                    "actual_balance_rp": actual_balance_rp,
                    "saved_plan_id": str(saved_plan.id),
                    "cap_rp": cap_rp,
                    "target_date": purchase_date.isoformat(),
                    "deferred_goals": deferred_ids,
                    "message": "Decision approved and saved plan created. Actual balance is unchanged.",
                }
                _save_idempotency(user, key, ENDPOINT_DECISION, 200, response_json)
                return 200, response_json

    raise expired_error
