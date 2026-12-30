"""Orkestrator agen multi-giliran dengan failover 4-tier, penjaga domain, dan fallback engine.py."""

from __future__ import annotations

import json
import logging
import threading
import time
from datetime import date, timedelta
from typing import Any
from uuid import UUID

from django.conf import settings
from django.db import close_old_connections, transaction

import engine
import scrubber
from core.agent_tools import (
    TOOL_SPECS,
    AgentToolRuntime,
    ToolGuardError,
    sign_option_id,
)
from core.errors import ApiError
from core.guardrails import (
    build_out_of_scope_message,
    build_system_prompt,
    check_input_scope,
    extract_purchase_intent_deterministic,
    parse_and_sanitize_assistant_output,
)
from core.llm.registry import get_default_router
from core.llm.router import LLMRouter
from core.llm.types import AllProvidersUnavailableError, CanonicalMessage
from core.models import AgendaEvent, AgentRun, Proposal, Transaction, User
from core.schemas import BIGINT_MAX, AgentRunCreateIn
from core.services import (
    DEFAULT_HORIZON_DAYS,
    PROPOSAL_TTL_MINUTES,
    _build_rejection_penalties,
    _format_rp,
    _lock_profile,
    _to_engine_events,
    _to_engine_transactions,
    prefers_keep_purchase,
)

DEFAULT_MAX_TOOL_TURNS = 5
logger = logging.getLogger("core.orchestrator")


def _canonical_args_key(tool_name: str, args: dict[str, Any]) -> str:
    return f"{tool_name}:{json.dumps(args, sort_keys=True, ensure_ascii=False)}"


def _fallback_notice() -> str:
    return (
        f"{settings.APP_NAME} AI is temporarily unavailable — "
        "showing deterministic local simulation."
    )


def _save_run_progress(
    run_id: UUID,
    *,
    trace_steps: list[dict[str, Any]] | None = None,
    chart_json: dict[str, Any] | None = None,
) -> None:
    updates: dict[str, Any] = {}
    if trace_steps is not None:
        updates["trace_json"] = trace_steps
    if chart_json is not None:
        updates["chart_json"] = chart_json
    if updates:
        AgentRun.objects.filter(id=run_id).update(**updates)


def _build_grounded_fallback_summary(tool_runtime: AgentToolRuntime) -> str:
    resolution = tool_runtime.latest_resolution
    if resolution is not None:
        if not resolution.options:
            if resolution.first_breach_date is not None:
                return (
                    f"No safe option preserves reserve under conservative scenario. "
                    f"First breach on {resolution.first_breach_date.isoformat()} "
                    f"with shortfall {_format_rp(resolution.max_shortfall_rp)}."
                )
            return "No safe option preserves reserve under conservative scenario."
        top = resolution.options[0]
        return (
            f"Prepared {len(resolution.options)} safe option(s). "
            f"Top recommendation: {top.summary}. Actual balance remains unchanged until you approve."
        )
    if tool_runtime.latest_chart_json:
        cons = tool_runtime.latest_chart_json.get("scenarios", {}).get("conservative", {})
        if cons.get("first_breach_date"):
            return (
                f"Projected conservative reserve breach on {cons['first_breach_date']} "
                f"with shortfall {_format_rp(int(cons.get('max_shortfall_rp', 0)))}."
            )
        return "No reserve breach detected under conservative scenario."
    return (
        f"Share a planned purchase amount in Rupiah (and optional date) so "
        f"{settings.APP_NAME} can check your 3-scenario cashflow projection."
    )


def _build_user_prompt(
    goal_text: str,
    user_constraint: str | None,
    purchase_amount_rp: int | None,
    purchase_date: date | None,
    horizon_days: int,
) -> str:
    lines = [f"User goal: {goal_text}"]
    if user_constraint:
        lines.append(f"User constraint: {user_constraint}")
    if purchase_amount_rp is not None:
        lines.append(f"Structured purchase_amount_rp: {purchase_amount_rp}")
    if purchase_date is not None:
        lines.append(f"Structured purchase_date: {purchase_date.isoformat()}")
    lines.append(f"Requested horizon_days: {horizon_days}")
    return "\n".join(lines)


def _run_local_fallback(
    *,
    run: AgentRun,
    user: User,
    today: date,
    started_monotonic: float,
    horizon_days: int,
    purchase_amount_rp: int | None,
    purchase_date: date | None,
    existing_trace: list[dict[str, Any]],
    fallback_reason: str,
) -> AgentRun:
    """Tier 4: simulasi deterministik murni via engine.py ketika seluruh tier LLM tidak tersedia."""
    logger.warning(
        "agent_local_fallback run_id=%s reason=%s",
        run.id,
        fallback_reason,
    )
    resolved_amount, resolved_date, resolved_horizon = (
        purchase_amount_rp,
        purchase_date or today,
        horizon_days if horizon_days in engine.ALLOWED_HORIZONS else DEFAULT_HORIZON_DAYS,
    )
    if resolved_amount is None:
        parsed_amount, parsed_date, parsed_horizon = extract_purchase_intent_deterministic(
            run.goal_text,
            today,
            default_horizon=resolved_horizon,
        )
        resolved_amount = parsed_amount
        if purchase_date is None:
            resolved_date = parsed_date
        resolved_horizon = parsed_horizon

    trace = list(existing_trace)
    notice = _fallback_notice()
    chart_json: dict[str, Any] = {}

    with transaction.atomic():
        profile = _lock_profile(user)
        txs = list(Transaction.objects.filter(user=user))
        events = list(AgendaEvent.objects.filter(user=user))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
        )
        engine_events = _to_engine_events(events)

        if resolved_amount is not None:
            penalties = _build_rejection_penalties(user)
            prefer_keep = prefers_keep_purchase(run.user_constraint)
            purchase_candidate = engine.PurchaseCandidate(
                amount_rp=resolved_amount,
                purchase_date=resolved_date,
            )
            resolution = engine.resolve_conflicts(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=today,
                purchase=purchase_candidate,
                horizon_days=resolved_horizon,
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
                    horizon_days=resolved_horizon,
                    rejection_penalties=penalties,
                )
            chart_json = resolution.baseline.to_dict()
            trace.append(
                {
                    "step": "get_conflicts",
                    "status": "completed",
                    "summary": (
                        f"Conservative shortfall {_format_rp(resolution.max_shortfall_rp)} "
                        f"on {resolution.first_breach_date.isoformat()}."
                        if resolution.first_breach_date
                        else "No reserve breach detected under conservative scenario."
                    ),
                }
            )
            trace.append(
                {
                    "step": "compare_alternatives",
                    "status": "completed",
                    "summary": (
                        f"Evaluated {resolution.evaluated_combinations} goal combination(s) "
                        f"and {resolution.evaluated_candidates} candidate(s); "
                        f"{len(resolution.options)} safe option(s) returned."
                    ),
                }
            )
            if resolution.options and profile.version == run.state_version:
                serialized_options: list[dict[str, Any]] = []
                for opt in resolution.options:
                    d = opt.to_dict()
                    d["option_id"] = sign_option_id(opt.option_id, run.id, run.state_version)
                    serialized_options.append(d)
                expires_at = engine.utc_now() + timedelta(minutes=PROPOSAL_TTL_MINUTES)
                existing_prop = Proposal.objects.filter(run=run).order_by("-created_at").first()
                if existing_prop is None:
                    Proposal.objects.create(
                        run=run,
                        user=user,
                        state_version=run.state_version,
                        options_json=serialized_options,
                        status="pending",
                        expires_at=expires_at,
                    )
        else:
            baseline = engine.project_digital_twin(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=today,
                horizon_days=resolved_horizon,
            )
            chart_json = baseline.to_dict()
            cons = baseline.scenarios["conservative"]
            trace.append(
                {
                    "step": "get_conflicts",
                    "status": "completed",
                    "summary": (
                        f"Baseline conservative shortfall {_format_rp(cons.max_shortfall_rp)} "
                        f"on {cons.first_breach_date.isoformat()}."
                        if cons.first_breach_date
                        else "Baseline conservative projection is safe."
                    ),
                }
            )

        trace.append(
            {
                "step": "local_fallback",
                "status": "completed",
                "summary": "Completed via deterministic local simulation.",
            }
        )
        latency_ms = max(0, int((time.monotonic() - started_monotonic) * 1000))
        run.mode = "local_fallback"
        run.status = "completed"
        run.assistant_message = notice
        run.trace_json = trace
        run.chart_json = chart_json
        run.latency_ms = latency_ms
        run.save(
            update_fields=[
                "mode",
                "status",
                "assistant_message",
                "trace_json",
                "chart_json",
                "latency_ms",
            ]
        )
    return run


def execute_agent_run(
    *,
    run_id: UUID,
    user_id: UUID,
    horizon_days: int = DEFAULT_HORIZON_DAYS,
    purchase_amount_rp: int | None = None,
    purchase_date: date | None = None,
    router: LLMRouter | None = None,
) -> AgentRun:
    """Jalankan loop orkestrator (maks 5 giliran tool, batas waktu bersama 20 detik)."""
    started = time.monotonic()
    deadline = started + float(settings.LLM_TOTAL_BUDGET_SECONDS)
    max_turns = max(1, int(settings.AGENT_MAX_TOOL_TURNS))
    today = engine.today_jakarta()

    run = AgentRun.objects.get(id=run_id)
    user = User.objects.get(id=user_id)
    run.status = "running"
    run.save(update_fields=["status"])

    # Gerbang ruang lingkup deterministik pra-LLM: tolak permintaan di luar domain tanpa memanggil AI.
    in_scope, scope_reason = check_input_scope(run.goal_text, run.user_constraint)
    if not in_scope:
        refusal = build_out_of_scope_message(settings.APP_NAME)
        latency_ms = max(0, int((time.monotonic() - started) * 1000))
        run.mode = "live"
        run.status = "completed"
        run.assistant_message = refusal
        run.trace_json = [
            {
                "step": "scope_guard",
                "status": "blocked",
                "summary": f"Request declined outside {settings.APP_NAME} scope ({scope_reason}).",
            }
        ]
        run.latency_ms = latency_ms
        run.save(
            update_fields=["mode", "status", "assistant_message", "trace_json", "latency_ms"]
        )
        return run

    active_router = router if router is not None else get_default_router()

    def _on_step(entry: dict[str, Any], chart_json: dict[str, Any] | None) -> None:
        _save_run_progress(
            run.id,
            trace_steps=list(tool_runtime.trace_steps),
            chart_json=chart_json,
        )

    tool_runtime = AgentToolRuntime(
        user=user,
        run_id=run.id,
        state_version=run.state_version,
        today=today,
        on_step=_on_step,
    )

    messages: list[CanonicalMessage] = [
        CanonicalMessage(
            role="system",
            text=build_system_prompt(settings.APP_NAME, today.isoformat()),
        ),
        CanonicalMessage(
            role="user",
            text=_build_user_prompt(
                run.goal_text,
                run.user_constraint,
                purchase_amount_rp,
                purchase_date,
                horizon_days,
            ),
        ),
    ]

    last_call_signature: str | None = None
    final_raw_text: str | None = None
    tool_turns = 0
    fallback_reason: str | None = None

    while tool_turns <= max_turns:
        if time.monotonic() >= deadline:
            fallback_reason = "budget_exhausted"
            break

        # Setelah giliran tool terakhir, kosongkan tools agar model memaksa sintesis jawaban akhir.
        active_tools = TOOL_SPECS if tool_turns < max_turns else ()
        try:
            response, _attempts = active_router.complete(
                messages=messages,
                tools=active_tools,
                deadline=deadline,
            )
        except AllProvidersUnavailableError as exc:
            fallback_reason = exc.reason
            break

        if not response.tool_calls:
            final_raw_text = response.text
            break

        if tool_turns >= max_turns:
            fallback_reason = "max_tool_turns_exceeded"
            break

        messages.append(
            CanonicalMessage(
                role="assistant",
                text=response.text,
                tool_calls=response.tool_calls,
            )
        )

        # Deteksi loop panggilan identik berturut-turut untuk menghentikan pemborosan token/waktu.
        current_signature = "|".join(
            _canonical_args_key(tc.name, tc.arguments) for tc in response.tool_calls
        )
        if current_signature == last_call_signature:
            fallback_reason = "duplicate_tool_loop"
            break
        last_call_signature = current_signature

        guard_aborted = False
        for tc in response.tool_calls:
            try:
                tool_output = tool_runtime.execute(tc.name, tc.arguments)
            except ToolGuardError as exc:
                logger.warning(
                    "agent_tool_guard_abort run_id=%s tool=%s code=%s",
                    run.id,
                    tc.name,
                    exc.code,
                )
                tool_runtime.trace_steps.append(
                    {
                        "step": tc.name if tc.name in {"get_conflicts", "get_behavior", "compare_alternatives", "prepare_proposal"} else "tool_guard",
                        "status": "aborted",
                        "summary": f"Guard halted tool execution ({exc.code}).",
                    }
                )
                _save_run_progress(run.id, trace_steps=list(tool_runtime.trace_steps))
                fallback_reason = f"tool_guard:{exc.code}"
                guard_aborted = True
                break

            messages.append(
                CanonicalMessage(
                    role="tool",
                    tool_call_id=tc.call_id,
                    tool_name=tc.name,
                    tool_result=tool_output,
                )
            )
        if guard_aborted:
            break
        tool_turns += 1

    if fallback_reason is not None:
        return _run_local_fallback(
            run=run,
            user=user,
            today=today,
            started_monotonic=started,
            horizon_days=horizon_days,
            purchase_amount_rp=purchase_amount_rp or (
                tool_runtime.latest_purchase[0] if tool_runtime.latest_purchase else None
            ),
            purchase_date=purchase_date or (
                tool_runtime.latest_purchase[1] if tool_runtime.latest_purchase else None
            ),
            existing_trace=tool_runtime.trace_steps,
            fallback_reason=fallback_reason,
        )

    # Jika compare_alternatives menghasilkan opsi aman namun model lupa memanggil prepare_proposal,
    # kunci opsi terverifikasi tersebut agar proposal tetap tersedia bagi persetujuan manusia.
    if tool_runtime.created_proposal is None and tool_runtime.verified_options_by_id:
        verified_list = [item[1] for item in tool_runtime.verified_options_by_id.values()]
        try:
            proposal = tool_runtime.persist_proposal_from_options(verified_list)
            tool_runtime.trace_steps.append(
                {
                    "step": "prepare_proposal",
                    "status": "completed",
                    "summary": (
                        f"Locked {len(verified_list)} verified option(s) into proposal "
                        f"(expires {proposal.expires_at.isoformat()})."
                    ),
                }
            )
        except ToolGuardError as exc:
            return _run_local_fallback(
                run=run,
                user=user,
                today=today,
                started_monotonic=started,
                horizon_days=horizon_days,
                purchase_amount_rp=purchase_amount_rp,
                purchase_date=purchase_date,
                existing_trace=tool_runtime.trace_steps,
                fallback_reason=f"proposal_lock:{exc.code}",
            )

    has_verified_tools = bool(tool_runtime.trace_steps)
    fallback_summary = _build_grounded_fallback_summary(tool_runtime)
    _, assistant_message = parse_and_sanitize_assistant_output(
        final_raw_text,
        app_name=settings.APP_NAME,
        fallback_summary=fallback_summary,
        has_verified_tools=has_verified_tools,
        username=user.username,
    )

    latency_ms = max(0, int((time.monotonic() - started) * 1000))
    run.mode = "live"
    run.status = "completed"
    run.assistant_message = assistant_message
    run.trace_json = tool_runtime.trace_steps
    run.chart_json = tool_runtime.latest_chart_json or {}
    run.latency_ms = latency_ms
    run.save(
        update_fields=[
            "mode",
            "status",
            "assistant_message",
            "trace_json",
            "chart_json",
            "latency_ms",
        ]
    )
    return run


def _run_in_background(
    *,
    run_id: UUID,
    user_id: UUID,
    horizon_days: int,
    purchase_amount_rp: int | None,
    purchase_date: date | None,
    router: LLMRouter | None,
) -> None:
    try:
        execute_agent_run(
            run_id=run_id,
            user_id=user_id,
            horizon_days=horizon_days,
            purchase_amount_rp=purchase_amount_rp,
            purchase_date=purchase_date,
            router=router,
        )
    except Exception:
        logger.exception("agent_background_run_failed run_id=%s", run_id)
        AgentRun.objects.filter(id=run_id).update(status="failed")
    finally:
        # Wajib tutup koneksi DB lama di thread latar belakang agar tidak bocor di PostgreSQL.
        close_old_connections()


def start_agent_run(
    user: User,
    payload: AgentRunCreateIn,
    *,
    router: LLMRouter | None = None,
) -> dict[str, Any]:
    """Validasi persetujuan, versi, isolasi parent_run, dan sanitasi PII sebelum memulai run agen."""
    if payload.llm_consent is not True:
        raise ApiError(
            422,
            "CONSENT_REQUIRED",
            f"Explicit llm_consent=true is required before running {settings.APP_NAME} Cloud AI.",
        )

    if payload.horizon_days not in engine.ALLOWED_HORIZONS:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"horizon_days must be one of {engine.ALLOWED_HORIZONS}.",
        )

    if payload.purchase_amount_rp is not None and (
        payload.purchase_amount_rp <= 0 or payload.purchase_amount_rp > BIGINT_MAX
    ):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "purchase_amount_rp must be a positive integer within BIGINT bounds.",
        )

    today = engine.today_jakarta()
    if payload.purchase_date is not None and payload.purchase_date < today:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "purchase_date cannot be before today.",
        )

    parent_run: AgentRun | None = None
    if payload.parent_run_id is not None:
        parent_run = AgentRun.objects.filter(id=payload.parent_run_id).first()
        if parent_run is None:
            raise ApiError(404, "NOT_FOUND", "Parent agent run not found.")
        if parent_run.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot reference another account's agent run.")

    scrubbed_goal, scrubbed_constraint = scrubber.scrub_agent_inputs(
        payload.goal_text,
        payload.user_constraint,
        username=user.username,
    )

    with transaction.atomic():
        profile = _lock_profile(user)
        if payload.expected_version != profile.version:
            raise ApiError(
                409,
                "STALE_VERSION",
                "Plan has changed. Recalculate before approving.",
                {"current_version": profile.version},
            )
        run = AgentRun.objects.create(
            user=user,
            parent_run=parent_run,
            state_version=profile.version,
            goal_text=scrubbed_goal,
            user_constraint=scrubbed_constraint,
            mode="live",
            status="queued",
        )

    if settings.AGENT_RUN_ASYNC:
        worker = threading.Thread(
            target=_run_in_background,
            kwargs={
                "run_id": run.id,
                "user_id": user.id,
                "horizon_days": payload.horizon_days,
                "purchase_amount_rp": payload.purchase_amount_rp,
                "purchase_date": payload.purchase_date,
                "router": router,
            },
            daemon=True,
        )
        worker.start()
    else:
        run = execute_agent_run(
            run_id=run.id,
            user_id=user.id,
            horizon_days=payload.horizon_days,
            purchase_amount_rp=payload.purchase_amount_rp,
            purchase_date=payload.purchase_date,
            router=router,
        )

    return {
        "id": run.id,
        "run_id": run.id,
        "parent_run_id": run.parent_run_id,
        "state_version": run.state_version,
        "mode": run.mode,
        "status": run.status,
        "created_at": run.created_at,
    }


def get_agent_run_detail(user: User, run_id: UUID) -> dict[str, Any]:
    """Ambil detail run agen beserta proposal terbaru dengan isolasi ketat per akun."""
    run = AgentRun.objects.filter(id=run_id).first()
    if run is None:
        raise ApiError(404, "NOT_FOUND", "Agent run not found.")
    if run.user_id != user.id:
        raise ApiError(403, "FORBIDDEN", "Cannot access another account's agent run.")

    proposal = Proposal.objects.filter(run=run, user=user).order_by("-created_at").first()
    proposal_out = (
        {
            "id": proposal.id,
            "run_id": proposal.run_id,
            "state_version": proposal.state_version,
            "status": proposal.status,
            "expires_at": proposal.expires_at,
            "options": list(proposal.options_json),
        }
        if proposal is not None
        else None
    )

    return {
        "id": run.id,
        "run_id": run.id,
        "parent_run_id": run.parent_run_id,
        "state_version": run.state_version,
        "goal_text": run.goal_text,
        "user_constraint": run.user_constraint,
        "mode": run.mode,
        "status": run.status,
        "trace_json": list(run.trace_json),
        "chart_json": dict(run.chart_json),
        "assistant_message": run.assistant_message,
        "latency_ms": run.latency_ms,
        "created_at": run.created_at,
        "proposal": proposal_out,
    }
