"""Suite QA Langkah 3: verifikasi batas giliran/waktu, argumen rusak, privasi email/constraint, dan fallback Gemini."""

from __future__ import annotations

import json
from datetime import timedelta
from typing import Any

import pytest
from django.test import Client, override_settings

import engine
from core.agent_tools import CORE_TOOL_NAME_SET, TOOL_SPECS
from core.llm.circuit_breaker import CircuitBreaker
from core.llm.registry import reset_default_circuit_breaker
from core.llm.router import LLMRouter
from core.llm.types import (
    PROVIDER_DEEPSEEK,
    PROVIDER_GEMINI,
    TIER_PRIMARY,
    TIER_SECONDARY,
    TIER_TERTIARY,
    CanonicalMessage,
    LLMProviderError,
    LLMResponse,
    ModelTarget,
    ToolCall,
)
from core.models import AccountProfile, AgendaEvent, SavingsGoal, Transaction, User
from core.orchestrator import start_agent_run
from core.schemas import AgentRunCreateIn

pytestmark = pytest.mark.django_db

FORBIDDEN_MUTATION_TOOLS = ("approve_proposal", "commit_plan", "commit_mutation", "modify_balance")


def _make_user(
    username: str,
    password: str = "secret-pass-123",
    *,
    email: str = "",
    display_name: str = "",
    is_demo: bool = True,
) -> User:
    user = User.objects.create_user(
        username=username,
        email=email,
        display_name=display_name,
        password=password,
        is_demo=is_demo,
    )
    AccountProfile.objects.create(user=user, opening_rp=0, reserve_rp=0, version=1)
    return user


def _login(client: Client, username: str, password: str = "secret-pass-123") -> str:
    resp = client.post(
        "/api/auth/login",
        data=json.dumps({"username": username, "password": password}),
        content_type="application/json",
    )
    assert resp.status_code == 200, resp.content
    return str(resp.json()["access_token"])


def _headers(token: str) -> dict[str, str]:
    return {"HTTP_AUTHORIZATION": f"Bearer {token}"}


def _reset_f01(client: Client, token: str) -> None:
    resp = client.post("/api/demo/reset-f01", **_headers(token))
    assert resp.status_code == 200, resp.content


class _ScriptedProvider:
    """Provider tiruan terisolasi untuk verifikasi QA Langkah 3."""

    def __init__(self, handler: Any) -> None:
        self._handler = handler
        self.received_messages: list[list[CanonicalMessage]] = []
        self.calls: list[tuple[str, str]] = []

    def complete(
        self,
        target: ModelTarget,
        messages: Any,
        tools: Any,
        timeout_s: float,
        temperature: float = 0.1,
    ) -> LLMResponse:
        msg_list = list(messages)
        self.received_messages.append(msg_list)
        self.calls.append((target.provider, target.model))
        return self._handler(target, msg_list, tools)


def _make_router(
    ds_handler: Any,
    gem_handler: Any,
    *,
    total_budget_seconds: float = 20.0,
) -> tuple[LLMRouter, _ScriptedProvider, _ScriptedProvider]:
    ds_prov = _ScriptedProvider(ds_handler)
    gem_prov = _ScriptedProvider(gem_handler)
    targets = [
        ModelTarget(PROVIDER_DEEPSEEK, "deepseek-flash", TIER_PRIMARY, 7.0, api_key="ds-k", base_url="https://x"),
        ModelTarget(PROVIDER_GEMINI, "gemini-3.8-flash", TIER_SECONDARY, 6.0, api_key="gm-k"),
        ModelTarget(PROVIDER_GEMINI, "gemini-3.1-flash", TIER_TERTIARY, 5.0, api_key="gm-k"),
    ]
    router = LLMRouter(
        targets,
        {PROVIDER_DEEPSEEK: ds_prov, PROVIDER_GEMINI: gem_prov},
        circuit_breaker=CircuitBreaker(cooldown_seconds=60.0),
        total_budget_seconds=total_budget_seconds,
        max_transient_retries_per_target=0,
        sleeper=lambda _s: None,
    )
    return router, ds_prov, gem_prov


def _fail_handler(code: str = "server_error") -> Any:
    def _fn(target: ModelTarget, _messages: Any, _tools: Any) -> LLMResponse:
        raise LLMProviderError(
            f"simulated {code}",
            provider=target.provider,
            model=target.model,
            code=code,
            retryable=False,
        )

    return _fn


def test_tool_specs_exclude_forbidden_mutation_tools() -> None:
    exposed = {spec.name for spec in TOOL_SPECS}
    assert len(CORE_TOOL_NAME_SET) == 8
    assert exposed == CORE_TOOL_NAME_SET
    for forbidden in FORBIDDEN_MUTATION_TOOLS:
        assert forbidden not in exposed


@override_settings(AGENT_RUN_ASYNC=False)
def test_agent_rejects_omitted_consent_and_masks_user_email_and_constraint(client: Client) -> None:
    reset_default_circuit_breaker()
    user_a = _make_user(
        "adrian_qa_01",
        email="adrian.secret@example.org",
        display_name="Adrian Nugroho",
        is_demo=True,
    )
    token_a = _login(client, "adrian_qa_01")
    _reset_f01(client, token_a)

    Transaction.objects.create(
        user=user_a,
        tx_type="expense",
        title="Bayar Kos adrian.secret@example.org 081299887766",
        amount_rp=15_000,
        category="food",
        tx_date=engine.today_jakarta(),
        note="SENSITIVE_TX_NOTE_991",
        dedup_hash="b" * 64,
    )
    AgendaEvent.objects.create(
        user=user_a,
        kind="bill",
        title="Sewa Kos",
        amount_rp=10_000,
        due_date=engine.today_jakarta() + timedelta(days=2),
        priority=4,
        repeat_rule={"preset": "none"},
    )
    AgendaEvent.objects.create(
        user=user_a,
        kind="bill",
        title="Tagihan Adrian Nugroho 3201234567890123",
        amount_rp=12_000,
        due_date=engine.today_jakarta() + timedelta(days=3),
        priority=4,
        repeat_rule={"preset": "none"},
    )
    SavingsGoal.objects.create(
        user=user_a,
        title="Target adrian_qa_01 081299887766",
        target_rp=100_000,
        saved_rp=20_000,
        due_date=engine.today_jakarta() + timedelta(days=10),
        priority=2,
    )

    omitted_consent = client.post(
        "/api/agent/runs",
        data=json.dumps({"goal_text": "Beli Rp200.000 hari ini?", "expected_version": 1}),
        content_type="application/json",
        **_headers(token_a),
    )
    assert omitted_consent.status_code == 422
    assert "detail" in omitted_consent.json() or omitted_consent.json().get("code") == "CONSENT_REQUIRED"

    def _call_read_tools_and_finish(target: ModelTarget, msgs: list[CanonicalMessage], _tools: Any) -> LLMResponse:
        done = [m.tool_name for m in msgs if m.role == "tool"]
        if "query_ledger" not in done:
            return LLMResponse(None, (ToolCall("q1", "query_ledger", {}),), target.provider, target.model, target.tier, 10)
        if "query_agenda" not in done:
            return LLMResponse(None, (ToolCall("q2", "query_agenda", {}),), target.provider, target.model, target.tier, 10)
        if "check_goal_feasibility" not in done:
            return LLMResponse(None, (ToolCall("q3", "check_goal_feasibility", {}),), target.provider, target.model, target.tier, 10)
        return LLMResponse(
            '{"status":"needs_clarification","message":"Mohon konfirmasi nominal pembelian."}',
            (),
            target.provider,
            target.model,
            target.tier,
            15,
        )

    router, ds_prov, _ = _make_router(_call_read_tools_and_finish, _fail_handler())
    started = start_agent_run(
        user_a,
        AgentRunCreateIn(
            goal_text="Cek beli Rp200.000 hari ini untuk adrian_qa_01 Adrian Nugroho",
            user_constraint="Hubungi adrian.secret@example.org atau 081299887766 / 3201234567890123",
            llm_consent=True,
            expected_version=1,
        ),
        router=router,
    )
    payload_dump = json.dumps(
        [
            {"role": m.role, "text": m.text, "tool_result": m.tool_result}
            for batch in ds_prov.received_messages
            for m in batch
        ]
    )
    for sensitive in (
        "adrian_qa_01",
        "Adrian Nugroho",
        "adrian.secret@example.org",
        "081299887766",
        "3201234567890123",
        "SENSITIVE_TX_NOTE_991",
    ):
        assert sensitive not in payload_dump, f"PII bocor ke payload LLM: {sensitive}"
    assert "Sewa Kos" in payload_dump

    detail = client.get(f"/api/agent/runs/{started['run_id']}", **_headers(token_a)).json()
    detail_dump = json.dumps(detail)
    for hidden_col in ("SENSITIVE_TX_NOTE_991", "adrian.secret@example.org", "Adrian Nugroho"):
        assert hidden_col not in detail_dump


@override_settings(AGENT_RUN_ASYNC=False, AGENT_MAX_TOOL_TURNS=5, LLM_TOTAL_BUDGET_SECONDS=20)
def test_orchestrator_enforces_max_5_turns_budget_and_malformed_args(client: Client) -> None:
    user_a = _make_user("demo_f01", is_demo=True)
    token_a = _login(client, "demo_f01")
    _reset_f01(client, token_a)
    today_iso = engine.today_jakarta().isoformat()

    # 1. Melebihi batas 5 giliran tool dengan argumen berbeda tiap giliran -> wajib berhenti & fallback.
    turn_idx = {"n": 0}

    def _six_distinct_turns(target: ModelTarget, _msgs: Any, tools: Any) -> LLMResponse:
        turn_idx["n"] += 1
        # Di giliran ke-6 (saat tool_turns == 5), orkestrator mengosongkan daftar tools;
        # jika model tetap memaksa tool_calls, wajib dihentikan dan fallback ke engine.py.
        if turn_idx["n"] > 5:
            assert list(tools) == []
        amount = 100_000 + (turn_idx["n"] * 10_000)
        return LLMResponse(
            None,
            (ToolCall(f"t{turn_idx['n']}", "get_conflicts", {"purchase_amount_rp": amount, "purchase_date": today_iso, "horizon_days": 14}),),
            target.provider,
            target.model,
            target.tier,
            10,
        )

    r_turns, ds_turns, _ = _make_router(_six_distinct_turns, _fail_handler())
    res_turns = start_agent_run(
        user_a,
        AgentRunCreateIn(goal_text="Beli Rp200.000 hari ini?", llm_consent=True, expected_version=1),
        router=r_turns,
    )
    assert res_turns["mode"] == "local_fallback"
    assert len(ds_turns.calls) == 6

    # 2. Anggaran waktu 20 detik habis -> langsung berhenti ke local_fallback tanpa memanggil provider.
    with override_settings(LLM_TOTAL_BUDGET_SECONDS=0):
        r_budget, ds_budget, gem_budget = _make_router(_six_distinct_turns, _fail_handler())
        res_budget = start_agent_run(
            user_a,
            AgentRunCreateIn(goal_text="Beli Rp200.000 hari ini?", llm_consent=True, expected_version=1),
            router=r_budget,
        )
        assert res_budget["mode"] == "local_fallback"
        assert len(ds_budget.calls) == 0
        assert len(gem_budget.calls) == 0

    # 3. Tool terlarang (approve_proposal, commit_plan, commit_mutation) & argumen rusak (bool/string/horizon salah) -> langsung abort.
    bad_calls = [
        ToolCall("b1", "approve_proposal", {"proposal_id": "1"}),
        ToolCall("b2", "commit_plan", {"plan_id": "1"}),
        ToolCall("b2m", "commit_mutation", {"proposal_id": "1"}),
        ToolCall("b3", "get_conflicts", {"purchase_amount_rp": True, "purchase_date": today_iso, "horizon_days": 14}),
        ToolCall("b4", "get_conflicts", {"purchase_amount_rp": 200_000, "purchase_date": "invalid-date", "horizon_days": 14}),
        ToolCall("b5", "get_conflicts", {"purchase_amount_rp": 200_000, "purchase_date": today_iso, "horizon_days": 45}),
    ]
    for bad_tc in bad_calls:
        def _bad_tool_handler(target: ModelTarget, _m: Any, _t: Any, tc: ToolCall = bad_tc) -> LLMResponse:
            return LLMResponse(None, (tc,), target.provider, target.model, target.tier, 10)

        r_bad, ds_bad, _ = _make_router(_bad_tool_handler, _fail_handler())
        res_bad = start_agent_run(
            user_a,
            AgentRunCreateIn(goal_text="Beli Rp200.000 hari ini?", llm_consent=True, expected_version=1),
            router=r_bad,
        )
        assert res_bad["mode"] == "local_fallback"
        assert len(ds_bad.calls) == 1


@pytest.mark.parametrize("gemini_error_code", ["timeout", "rate_limit", "server_error"])
@override_settings(AGENT_RUN_ASYNC=False)
def test_gemini_timeout_429_5xx_transitions_to_local_fallback(
    client: Client,
    gemini_error_code: str,
) -> None:
    user_a = _make_user("demo_f01", is_demo=True)
    token_a = _login(client, "demo_f01")
    _reset_f01(client, token_a)

    router, _ds, gem_prov = _make_router(
        _fail_handler("server_error"),
        _fail_handler(gemini_error_code),
    )
    started = start_agent_run(
        user_a,
        AgentRunCreateIn(
            goal_text="Bisakah saya membeli barang Rp200.000 hari ini?",
            llm_consent=True,
            expected_version=1,
        ),
        router=router,
    )
    assert started["mode"] == "local_fallback"
    assert started["status"] == "completed"
    assert any(provider == PROVIDER_GEMINI for provider, _ in gem_prov.calls)

    detail = client.get(f"/api/agent/runs/{started['run_id']}", **_headers(token_a)).json()
    assert detail["mode"] == "local_fallback"
    assert detail["proposal"] is not None
    assert any(opt["purchase_amount_rp"] == 50_000 for opt in detail["proposal"]["options"])
