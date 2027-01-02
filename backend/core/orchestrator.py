"""Orkestrator agen multi-putaran dengan utas tersimpan, ui_context, failover 4-tier, dan fallback engine.py."""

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
    CORE_TOOL_NAME_SET,
    TOOL_SPECS,
    AgentToolRuntime,
    ToolGuardError,
    _clamp_lookback_days,
    _get_active_cap_rp,
    _load_realized_dates_map,
    _load_rejection_penalties,
    _to_engine_events,
    _to_engine_goals,
    _to_engine_transactions,
    sign_option_id,
)
from core.errors import ApiError
from core.guardrails import (
    build_out_of_scope_message,
    build_system_prompt,
    check_input_scope,
    classify_fallback_intent,
    extract_purchase_intent_deterministic,
    parse_and_sanitize_assistant_output,
)
from core.llm.registry import get_default_router
from core.llm.router import LLMRouter
from core.llm.types import AllProvidersUnavailableError, CanonicalMessage
from core.models import (
    AgendaEvent,
    AgentRun,
    AgentThread,
    Proposal,
    SavingsGoal,
    Transaction,
    User,
)
from core.schemas import BIGINT_MAX, AgentRunCreateIn
from core.services import (
    DEFAULT_HORIZON_DAYS,
    PROPOSAL_TTL_MINUTES,
    _format_rp,
    _lock_profile,
    prefers_keep_purchase,
)

DEFAULT_MAX_TOOL_TURNS = 5
MAX_THREAD_HISTORY_TURNS = 6
MAX_THREAD_TITLE_CHARS = 80
COMPLEX_DRAFT_FALLBACK_HINT = (
    "Simulasi lokal tidak dapat menyusun draf perubahan ini. "
    "Gunakan formulir di tab Catatan, Target, atau Kalender."
)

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


def _serialize_proposal(proposal: Proposal | None) -> dict[str, Any] | None:
    if proposal is None:
        return None
    return {
        "id": proposal.id,
        "run_id": proposal.run_id,
        "state_version": proposal.state_version,
        "proposal_type": proposal.proposal_type,
        "status": proposal.status,
        "expires_at": proposal.expires_at,
        "options": list(proposal.options_json or []),
        "draft_payload": dict(proposal.draft_payload_json) if proposal.draft_payload_json is not None else None,
    }


def _serialize_run_detail(run: AgentRun, proposal: Proposal | None) -> dict[str, Any]:
    return {
        "id": run.id,
        "run_id": run.id,
        "thread_id": run.thread_id,
        "parent_run_id": run.parent_run_id,
        "state_version": run.state_version,
        "goal_text": run.goal_text,
        "user_constraint": run.user_constraint,
        "ui_context": dict(run.ui_context_json or {}),
        "mode": run.mode,
        "status": run.status,
        "trace_json": list(run.trace_json or []),
        "chart_json": dict(run.chart_json or {}),
        "assistant_message": run.assistant_message,
        "latency_ms": run.latency_ms,
        "created_at": run.created_at,
        "proposal": _serialize_proposal(proposal),
    }


def _serialize_thread(
    thread: AgentThread,
    runs: list[AgentRun],
    proposals_by_run: dict[UUID, Proposal],
) -> dict[str, Any]:
    return {
        "id": thread.id,
        "title": thread.title,
        "is_active": thread.is_active,
        "created_at": thread.created_at,
        "updated_at": thread.updated_at,
        "runs": [_serialize_run_detail(r, proposals_by_run.get(r.id)) for r in runs],
    }


def get_or_create_active_thread(user: User) -> AgentThread:
    """Ambil utas percakapan aktif milik pengguna atau buat baru bila belum ada."""
    thread = (
        AgentThread.objects.filter(user=user, is_active=True)
        .order_by("-updated_at", "-created_at")
        .first()
    )
    if thread is not None:
        return thread
    return AgentThread.objects.create(user=user, title="", is_active=True)


def create_new_thread(user: User) -> dict[str, Any]:
    """Nonaktifkan utas aktif sebelumnya lalu buat utas percakapan baru kosong."""
    with transaction.atomic():
        _lock_profile(user)
        AgentThread.objects.filter(user=user, is_active=True).update(is_active=False)
        thread = AgentThread.objects.create(user=user, title="", is_active=True)
    return _serialize_thread(thread, [], {})


def get_active_thread_detail(user: User) -> dict[str, Any]:
    """Kembalikan utas aktif beserta seluruh run terurut kronologis dan proposal terbarunya."""
    thread = get_or_create_active_thread(user)
    runs = list(
        AgentRun.objects.filter(thread=thread, user=user).order_by("created_at", "id")
    )
    proposals_by_run: dict[UUID, Proposal] = {}
    if runs:
        run_ids = [r.id for r in runs]
        for prop in (
            Proposal.objects.filter(user=user, run_id__in=run_ids).order_by("created_at", "id")
        ):
            # Iterasi kronologis memastikan proposal terbaru menimpa entri lama pada run yang sama.
            proposals_by_run[prop.run_id] = prop
    return _serialize_thread(thread, runs, proposals_by_run)


def _validate_and_normalize_ui_context(
    user: User,
    ui_context: Any,
) -> dict[str, Any]:
    if ui_context is None:
        return {}
    focused_type = ui_context.focused_entity_type
    focused_id = ui_context.focused_entity_id
    if focused_id is not None and focused_type is None:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "focused_entity_type is required when focused_entity_id is provided.",
        )

    if focused_type is not None and focused_id is not None:
        if focused_type == "transaction":
            obj = Transaction.objects.filter(id=focused_id).first()
            if obj is None:
                raise ApiError(404, "NOT_FOUND", "Focused transaction not found.")
            if obj.user_id != user.id:
                raise ApiError(403, "FORBIDDEN", "Cannot reference another account's transaction.")
        elif focused_type == "agenda_event":
            obj = AgendaEvent.objects.filter(id=focused_id).first()
            if obj is None:
                raise ApiError(404, "NOT_FOUND", "Focused agenda event not found.")
            if obj.user_id != user.id:
                raise ApiError(403, "FORBIDDEN", "Cannot reference another account's agenda event.")
        elif focused_type == "goal":
            obj = SavingsGoal.objects.filter(id=focused_id).first()
            if obj is None:
                raise ApiError(404, "NOT_FOUND", "Focused savings goal not found.")
            if obj.user_id != user.id:
                raise ApiError(403, "FORBIDDEN", "Cannot reference another account's savings goal.")
        else:
            raise ApiError(422, "VALIDATION_ERROR", f"Unsupported focused_entity_type: {focused_type}")

    return {
        "active_tab": ui_context.active_tab,
        "selected_date": ui_context.selected_date.isoformat() if ui_context.selected_date else None,
        "focused_entity_type": focused_type,
        "focused_entity_id": str(focused_id) if focused_id is not None else None,
    }


def _build_ui_context_prompt(user: User, ui_context_json: dict[str, Any] | None) -> str:
    """Bangun ringkasan ui_context tersamarkan tanpa kolom note maupun identitas pengguna."""
    if not ui_context_json:
        return ""
    parts: list[str] = []
    active_tab = ui_context_json.get("active_tab")
    if active_tab:
        parts.append(f"active_tab={active_tab}")
    selected_date = ui_context_json.get("selected_date")
    if selected_date:
        parts.append(f"selected_date={selected_date}")

    focused_type = ui_context_json.get("focused_entity_type")
    focused_id_str = ui_context_json.get("focused_entity_id")
    if focused_type and focused_id_str:
        try:
            focused_uuid = UUID(str(focused_id_str))
        except ValueError:
            focused_uuid = None
        if focused_uuid is not None:
            if focused_type == "transaction":
                tx = Transaction.objects.filter(id=focused_uuid, user=user).first()
                if tx is not None:
                    safe_title = scrubber.scrub_title(
                        tx.title or tx.category,
                        username=user.username,
                        display_name=user.display_name,
                    )
                    parts.append(
                        f'focused_entity=transaction(id={tx.id}, title="{safe_title}", '
                        f"type={tx.tx_type}, amount_rp={tx.amount_rp}, tx_date={tx.tx_date.isoformat()})"
                    )
            elif focused_type == "agenda_event":
                ev = AgendaEvent.objects.filter(id=focused_uuid, user=user).first()
                if ev is not None:
                    safe_title = scrubber.scrub_title(
                        ev.title,
                        username=user.username,
                        display_name=user.display_name,
                    )
                    parts.append(
                        f'focused_entity=agenda_event(id={ev.id}, title="{safe_title}", '
                        f"kind={ev.kind}, amount_rp={ev.amount_rp}, due_date={ev.due_date.isoformat()})"
                    )
            elif focused_type == "goal":
                goal = SavingsGoal.objects.filter(id=focused_uuid, user=user).first()
                if goal is not None:
                    safe_title = scrubber.scrub_title(
                        goal.title,
                        username=user.username,
                        display_name=user.display_name,
                    )
                    remaining = max(0, goal.target_rp - goal.saved_rp)
                    parts.append(
                        f'focused_entity=goal(id={goal.id}, title="{safe_title}", '
                        f"target_rp={goal.target_rp}, saved_rp={goal.saved_rp}, "
                        f"remaining_rp={remaining}, due_date={goal.due_date.isoformat()})"
                    )
    return "; ".join(parts)


def _load_thread_history_messages(run: AgentRun, user: User) -> list[CanonicalMessage]:
    """Muat maks 6 giliran selesai terakhir dari utas yang sama (urutan lama -> baru)."""
    if run.thread_id is None:
        return []
    prior_runs = list(
        AgentRun.objects.filter(
            thread_id=run.thread_id,
            user=user,
            status="completed",
        )
        .exclude(id=run.id)
        .order_by("-created_at", "-id")[:MAX_THREAD_HISTORY_TURNS]
    )
    prior_runs.reverse()
    messages: list[CanonicalMessage] = []
    for prev in prior_runs:
        clean_user = scrubber.scrub_text(
            prev.goal_text or "",
            username=user.username,
            display_name=user.display_name,
        )
        if clean_user:
            messages.append(CanonicalMessage(role="user", text=clean_user))
        clean_assistant = scrubber.scrub_text(
            prev.assistant_message or "",
            username=user.username,
            display_name=user.display_name,
        )
        if clean_assistant:
            messages.append(CanonicalMessage(role="assistant", text=clean_assistant))
    return messages


def _build_grounded_fallback_summary(tool_runtime: AgentToolRuntime) -> str:
    if tool_runtime.created_proposal is not None and tool_runtime.created_proposal.proposal_type == "mutation_draft":
        draft = tool_runtime.created_proposal.draft_payload_json or {}
        ops = draft.get("operations", [])
        return (
            f"Staged {len(ops)} mutation draft change(s) awaiting your confirmation. "
            "No balance or ledger entry has been changed yet."
        )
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
    feasibility = tool_runtime.latest_feasibility
    if feasibility is not None and feasibility.items:
        item = feasibility.items[0]
        return (
            f"Goal '{item.title}' is {item.verdict} over {feasibility.lookback_days}d window "
            f"(need {_format_rp(item.required_daily_rp)}/day, daily gap {_format_rp(item.daily_gap_rp)})."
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
    ui_context_summary: str = "",
) -> str:
    lines: list[str] = []
    if ui_context_summary:
        lines.append(f"UI context: {ui_context_summary}")
    lines.append(f"User goal: {goal_text}")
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
    resolved_horizon = horizon_days if horizon_days in engine.ALLOWED_HORIZONS else DEFAULT_HORIZON_DAYS
    ui_ctx = dict(run.ui_context_json or {})
    focused_type = ui_ctx.get("focused_entity_type")
    focused_id_str = ui_ctx.get("focused_entity_id")

    if purchase_amount_rp is not None and purchase_amount_rp > 0:
        intent = "purchase_simulation"
        resolved_amount: int | None = purchase_amount_rp
        resolved_date = purchase_date or today
    elif purchase_amount_rp == 0:
        intent = "deficit_recovery"
        resolved_amount = 0
        resolved_date = purchase_date or today
    else:
        intent = classify_fallback_intent(run.goal_text, focused_entity_type=focused_type)
        resolved_amount = None
        resolved_date = purchase_date or today
        if intent == "purchase_simulation":
            parsed_amount, parsed_date, parsed_horizon = extract_purchase_intent_deterministic(
                run.goal_text,
                today,
                default_horizon=resolved_horizon,
            )
            resolved_amount = parsed_amount
            if purchase_date is None:
                resolved_date = parsed_date
            resolved_horizon = parsed_horizon
            if resolved_amount is None:
                intent = "overview"

    trace = list(existing_trace)
    notice = _fallback_notice()
    assistant_message = notice
    chart_json: dict[str, Any] = {}

    with transaction.atomic():
        profile = _lock_profile(user)
        # Batalkan proposal parsial dari giliran LLM sebelumnya agar tidak tertinggal pending yatim.
        Proposal.objects.filter(run=run, status="pending").update(status="stale")
        txs = list(Transaction.objects.filter(user=user))
        events = list(AgendaEvent.objects.filter(user=user))
        realized_map = _load_realized_dates_map(user)
        goals = list(SavingsGoal.objects.filter(user=user).order_by("due_date", "priority"))
        actual_balance_rp = engine.calculate_actual_balance(
            profile.opening_rp,
            _to_engine_transactions(txs),
            as_of=today,
        )
        engine_events = _to_engine_events(events, realized_map)
        engine_goals = _to_engine_goals(goals)

        if intent == "complex_draft":
            assistant_message = f"{notice} {COMPLEX_DRAFT_FALLBACK_HINT}"

        elif intent == "goal_feasibility":
            target_goals = goals
            if focused_type == "goal" and focused_id_str:
                try:
                    focused_uuid = UUID(str(focused_id_str))
                    matched = [g for g in goals if g.id == focused_uuid]
                    if matched:
                        target_goals = matched
                except ValueError:
                    pass

            lookback_days = _clamp_lookback_days(None, int(profile.behavior_period_days))
            feasibility = engine.evaluate_goal_feasibility(
                goals=_to_engine_goals(target_goals, include_scrubbed_title=True, user=user),
                transactions=_to_engine_transactions(txs),
                events=engine_events,
                today=today,
                lookback_days=lookback_days,
            )
            trace.append(
                {
                    "step": "check_goal_feasibility",
                    "status": "completed",
                    "summary": (
                        f"Evaluated feasibility for {len(feasibility.items)} goal(s) "
                        f"using {lookback_days}-day habit window."
                    ),
                }
            )
            if feasibility.items:
                parts: list[str] = []
                for item in feasibility.items[:3]:
                    safe_title = scrubber.scrub_title(
                        item.title,
                        username=user.username,
                        display_name=user.display_name,
                    )
                    parts.append(
                        f"{safe_title}: {item.verdict} "
                        f"(perlu {_format_rp(item.required_daily_rp)}/hari, "
                        f"selisih {_format_rp(item.daily_gap_rp)}/hari)"
                    )
                assistant_message = f"{notice} " + "; ".join(parts) + "."
            else:
                assistant_message = f"{notice} Belum ada target tabungan aktif untuk dievaluasi."

        elif intent == "deficit_recovery" or (
            intent == "purchase_simulation" and resolved_amount is not None
        ):
            penalties = _load_rejection_penalties(user, use_history=bool(profile.use_history))
            is_purchase = intent == "purchase_simulation" and resolved_amount is not None and resolved_amount > 0
            purchase_candidate = (
                engine.PurchaseCandidate(amount_rp=resolved_amount, purchase_date=resolved_date)
                if is_purchase and resolved_amount is not None
                else None
            )
            prefer_keep = prefers_keep_purchase(run.user_constraint) if is_purchase else False
            resolution = engine.resolve_conflicts(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=today,
                purchase=purchase_candidate,
                horizon_days=resolved_horizon,
                rejection_penalties=penalties,
                allowed_actions=("keep",) if prefer_keep else None,
                goals=engine_goals,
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
                    goals=engine_goals,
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
                Proposal.objects.create(
                    run=run,
                    user=user,
                    state_version=run.state_version,
                    proposal_type="plan",
                    options_json=serialized_options,
                    draft_payload_json=None,
                    status="pending",
                    expires_at=expires_at,
                )
                assistant_message = (
                    f"{notice} Ditemukan {len(resolution.options)} opsi aman yang menjaga cadangan."
                )
            elif not resolution.options:
                if resolution.first_breach_date is not None:
                    assistant_message = (
                        f"{notice} Tidak ada opsi aman dalam horizon {resolved_horizon} hari; "
                        f"proyeksi konservatif menembus cadangan sebesar "
                        f"{_format_rp(resolution.max_shortfall_rp)} pada "
                        f"{resolution.first_breach_date.isoformat()}."
                    )
                else:
                    assistant_message = (
                        f"{notice} Tidak ada opsi aman yang tersedia untuk skenario ini."
                    )

        else:
            baseline = engine.project_digital_twin(
                actual_balance_rp=actual_balance_rp,
                reserve_rp=profile.reserve_rp,
                events=engine_events,
                today=today,
                horizon_days=resolved_horizon,
                goals=engine_goals,
            )
            active_cap_rp = _get_active_cap_rp(user, today)
            safe_to_spend_rp = engine.compute_safe_to_spend(baseline, active_cap_rp)
            chart_json = baseline.to_dict()
            cons = baseline.scenarios["conservative"]
            trace.append(
                {
                    "step": "get_cashflow_overview",
                    "status": "completed",
                    "summary": (
                        f"Balance {_format_rp(actual_balance_rp)}, reserve {_format_rp(profile.reserve_rp)}, "
                        f"safe to spend {_format_rp(safe_to_spend_rp)}."
                    ),
                }
            )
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
            assistant_message = (
                f"{notice} Saldo aktual {_format_rp(actual_balance_rp)}, "
                f"cadangan {_format_rp(profile.reserve_rp)}, "
                f"aman dibelanjakan {_format_rp(safe_to_spend_rp)}."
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
        run.assistant_message = scrubber.scrub_text(
            assistant_message,
            username=user.username,
            display_name=user.display_name,
        )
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
    """Jalankan loop orkestrator multi-putaran (maks 5 giliran tool, batas waktu bersama 20 detik)."""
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

    ui_context_summary = _build_ui_context_prompt(user, run.ui_context_json)
    messages: list[CanonicalMessage] = [
        CanonicalMessage(
            role="system",
            text=build_system_prompt(settings.APP_NAME, today.isoformat()),
        ),
    ]
    messages.extend(_load_thread_history_messages(run, user))
    messages.append(
        CanonicalMessage(
            role="user",
            text=_build_user_prompt(
                run.goal_text,
                run.user_constraint,
                purchase_amount_rp,
                purchase_date,
                horizon_days,
                ui_context_summary=ui_context_summary,
            ),
        )
    )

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
                        "step": tc.name if tc.name in CORE_TOOL_NAME_SET else "tool_guard",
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
        latest_amt = (
            purchase_amount_rp
            if purchase_amount_rp is not None
            else (tool_runtime.latest_purchase[0] if tool_runtime.latest_purchase else None)
        )
        latest_date = (
            purchase_date
            if purchase_date is not None
            else (tool_runtime.latest_purchase[1] if tool_runtime.latest_purchase else None)
        )
        return _run_local_fallback(
            run=run,
            user=user,
            today=today,
            started_monotonic=started,
            horizon_days=horizon_days,
            purchase_amount_rp=latest_amt,
            purchase_date=latest_date,
            existing_trace=tool_runtime.trace_steps,
            fallback_reason=fallback_reason,
        )

    # Jika compare_alternatives menghasilkan opsi aman namun model lupa memanggil prepare_proposal,
    # kunci opsi terverifikasi tersebut agar proposal tetap tersedia bagi persetujuan manusia.
    if tool_runtime.created_proposal is None and tool_runtime.verified_options_by_id:
        verified_list = [item[1] for item in tool_runtime.verified_options_by_id.values()][
            : engine.MAX_RETURNED_OPTIONS
        ]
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
        display_name=user.display_name,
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
    """Validasi persetujuan sesi, versi, utas, ui_context, dan sanitasi PII sebelum memulai run agen."""
    if payload.horizon_days not in engine.ALLOWED_HORIZONS:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"horizon_days must be one of {engine.ALLOWED_HORIZONS}.",
        )

    if payload.purchase_amount_rp is not None and (
        payload.purchase_amount_rp < 0 or payload.purchase_amount_rp > BIGINT_MAX
    ):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "purchase_amount_rp must be a non-negative integer within BIGINT bounds.",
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

    explicit_thread: AgentThread | None = None
    if payload.thread_id is not None:
        explicit_thread = AgentThread.objects.filter(id=payload.thread_id).first()
        if explicit_thread is None:
            raise ApiError(404, "NOT_FOUND", "Agent thread not found.")
        if explicit_thread.user_id != user.id:
            raise ApiError(403, "FORBIDDEN", "Cannot reference another account's agent thread.")

    ui_context_json = _validate_and_normalize_ui_context(user, payload.ui_context)

    scrubbed_goal, scrubbed_constraint = scrubber.scrub_agent_inputs(
        payload.goal_text,
        payload.user_constraint,
        username=user.username,
        display_name=user.display_name,
    )

    with transaction.atomic():
        profile = _lock_profile(user)
        if payload.grant_session_consent and payload.llm_consent:
            profile.ai_consent_granted = True
            profile.ai_consent_updated_at = engine.utc_now()
            profile.save(update_fields=["ai_consent_granted", "ai_consent_updated_at", "updated_at"])

        effective_consent = bool(payload.llm_consent or profile.ai_consent_granted)
        if not effective_consent:
            raise ApiError(
                422,
                "CONSENT_REQUIRED",
                f"Active session consent is required before running {settings.APP_NAME} Cloud AI.",
            )

        if payload.expected_version != profile.version:
            raise ApiError(
                409,
                "STALE_VERSION",
                "Plan has changed. Recalculate before approving.",
                {"current_version": profile.version},
            )

        thread = explicit_thread if explicit_thread is not None else get_or_create_active_thread(user)
        if not thread.title:
            thread.title = scrubbed_goal[:MAX_THREAD_TITLE_CHARS]
            thread.save(update_fields=["title", "updated_at"])
        else:
            thread.save(update_fields=["updated_at"])

        run = AgentRun.objects.create(
            user=user,
            thread=thread,
            parent_run=parent_run,
            state_version=profile.version,
            goal_text=scrubbed_goal,
            user_constraint=scrubbed_constraint,
            ui_context_json=ui_context_json,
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
        "thread_id": run.thread_id,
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
    return _serialize_run_detail(run, proposal)
