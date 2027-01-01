"""Pengujian integrasi REST API Hari 2: auth PyJWT, isolasi 403, 409, idempotensi, dan F01."""

from __future__ import annotations

import json
import uuid
from datetime import timedelta

import pytest
from django.test import Client, override_settings

import engine
from core.models import (
    AccountProfile,
    AgendaEvent,
    AgentRun,
    FeedbackLog,
    Proposal,
    SavedPlan,
    SavingsGoal,
    Transaction,
    User,
)

pytestmark = pytest.mark.django_db


def _make_user(username: str, password: str = "secret-pass-123", *, is_demo: bool = True) -> User:
    user = User.objects.create_user(username=username, password=password, is_demo=is_demo)
    AccountProfile.objects.create(user=user, opening_rp=0, reserve_rp=0, version=1)
    return user


def _login(client: Client, username: str, password: str = "secret-pass-123") -> dict[str, object]:
    resp = client.post(
        "/api/auth/login",
        data=json.dumps({"username": username, "password": password}),
        content_type="application/json",
    )
    assert resp.status_code == 200, resp.content
    return resp.json()


def _auth_headers(access_token: str, idempotency_key: str | None = None) -> dict[str, str]:
    headers = {"HTTP_AUTHORIZATION": f"Bearer {access_token}"}
    if idempotency_key is not None:
        headers["HTTP_IDEMPOTENCY_KEY"] = idempotency_key
    return headers


def test_auth_login_refresh_rotation_and_logout(client: Client) -> None:
    _make_user("demo_f01")
    login_data = _login(client, "demo_f01")
    access = str(login_data["access_token"])
    refresh_1 = str(login_data["refresh_token"])

    state_resp = client.get("/api/state", **_auth_headers(access))
    assert state_resp.status_code == 200

    refresh_resp = client.post(
        "/api/auth/refresh",
        data=json.dumps({"refresh_token": refresh_1}),
        content_type="application/json",
    )
    assert refresh_resp.status_code == 200
    rotated = refresh_resp.json()
    refresh_2 = str(rotated["refresh_token"])
    new_access = str(rotated["access_token"])
    assert refresh_2 != refresh_1

    # Refresh token lama tidak boleh dipakai kembali setelah rotasi.
    replay_resp = client.post(
        "/api/auth/refresh",
        data=json.dumps({"refresh_token": refresh_1}),
        content_type="application/json",
    )
    assert replay_resp.status_code == 401

    logout_resp = client.post(
        "/api/auth/logout",
        data=json.dumps({"refresh_token": refresh_2}),
        content_type="application/json",
        **_auth_headers(new_access),
    )
    assert logout_resp.status_code == 200

    after_logout = client.post(
        "/api/auth/refresh",
        data=json.dumps({"refresh_token": refresh_2}),
        content_type="application/json",
    )
    assert after_logout.status_code == 401


def test_demo_reset_f01_and_non_demo_forbidden(client: Client) -> None:
    _make_user("demo_f01", is_demo=True)
    _make_user("regular_user", is_demo=False)

    demo_token = str(_login(client, "demo_f01")["access_token"])
    regular_token = str(_login(client, "regular_user")["access_token"])

    forbidden = client.post("/api/demo/reset-f01", **_auth_headers(regular_token))
    assert forbidden.status_code == 403

    reset_resp = client.post("/api/demo/reset-f01", **_auth_headers(demo_token))
    assert reset_resp.status_code == 200, reset_resp.content
    data = reset_resp.json()
    assert data["version"] == 1
    assert data["actual_balance_rp"] == 500_000
    assert data["reserve_rp"] == 100_000
    assert len(data["agenda_events"]) == 2
    assert {ev["amount_rp"] for ev in data["agenda_events"]} == {350_000, 300_000}
    assert "baseline_projection" in data
    assert "watchdog_alert" in data
    assert "saved_plans" in data
    assert "savings_goals" in data
    assert "preferences" in data
    assert "safe_to_spend_rp" in data
    assert "active_thread_id" in data
    assert "transactions" in data
    assert "pending_run_id" in data


def test_mutate_idempotency_stale_version_duplicate_and_realize_once(client: Client) -> None:
    user = _make_user("demo_f01", is_demo=True)
    token = str(_login(client, "demo_f01")["access_token"])
    reset_data = client.post("/api/demo/reset-f01", **_auth_headers(token)).json()
    rent_event = next(ev for ev in reset_data["agenda_events"] if ev["kind"] == "bill")
    today = engine.today_jakarta().isoformat()

    # Buat proposal terbuka untuk memverifikasi transisi menjadi stale saat mutasi terjadi.
    plan_resp = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": today,
                "horizon_days": 14,
                "expected_version": 1,
            }
        ),
        content_type="application/json",
        **_auth_headers(token),
    )
    assert plan_resp.status_code == 200, plan_resp.content
    proposal_id = plan_resp.json()["proposal_id"]

    # Bool wajib ditolak secara eksplisit.
    bool_resp = client.post(
        "/api/mutate",
        data=json.dumps(
            {
                "operation": "add_transaction",
                "expected_version": 1,
                "tx_type": "expense",
                "amount_rp": True,
                "category": "food",
                "tx_date": today,
            }
        ),
        content_type="application/json",
        **_auth_headers(token, idempotency_key="bool-check-key"),
    )
    assert bool_resp.status_code == 422

    # Idempotency-Key identik harus mengembalikan respons cache tanpa mutasi ganda.
    idem_key = f"tx-{uuid.uuid4()}"
    tx_payload = {
        "operation": "add_transaction",
        "expected_version": 1,
        "tx_type": "expense",
        "amount_rp": 10_000,
        "category": "coffee",
        "tx_date": today,
        "note": "iced coffee",
    }
    first_tx = client.post(
        "/api/mutate",
        data=json.dumps(tx_payload),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=idem_key),
    )
    assert first_tx.status_code == 200, first_tx.content
    second_tx = client.post(
        "/api/mutate",
        data=json.dumps(tx_payload),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=idem_key),
    )
    assert second_tx.status_code == 200
    assert first_tx.json() == second_tx.json()
    assert Transaction.objects.filter(user=user).count() == 1
    assert Proposal.objects.get(id=proposal_id).status == "stale"

    # Versi usang wajib mengembalikan 409 STALE_VERSION.
    stale_resp = client.post(
        "/api/mutate",
        data=json.dumps(tx_payload),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=f"stale-{uuid.uuid4()}"),
    )
    assert stale_resp.status_code == 409
    assert stale_resp.json()["code"] == "STALE_VERSION"

    # Transaksi identik dengan Idempotency-Key baru memicu duplicate_warning.
    dup_resp = client.post(
        "/api/mutate",
        data=json.dumps({**tx_payload, "expected_version": 2}),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=f"dup-{uuid.uuid4()}"),
    )
    assert dup_resp.status_code == 200
    assert dup_resp.json()["duplicate_warning"] is True
    assert dup_resp.json()["version"] == 3

    # Realisasi agenda hanya boleh berhasil satu kali.
    realize_payload = {
        "operation": "realize_agenda_event",
        "expected_version": 3,
        "agenda_event_id": rent_event["id"],
        "tx_date": today,
    }
    r1 = client.post(
        "/api/mutate",
        data=json.dumps(realize_payload),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=f"realize-1-{uuid.uuid4()}"),
    )
    assert r1.status_code == 200, r1.content
    r2 = client.post(
        "/api/mutate",
        data=json.dumps({**realize_payload, "expected_version": 4}),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=f"realize-2-{uuid.uuid4()}"),
    )
    assert r2.status_code == 409
    assert r2.json()["code"] == "ALREADY_REALIZED"


def test_f01_plan_approve_cap_50k_reject_and_cross_account_403(client: Client) -> None:
    user_a = _make_user("demo_f01", is_demo=True)
    _make_user("demo_b", is_demo=True)
    token_a = str(_login(client, "demo_f01")["access_token"])
    token_b = str(_login(client, "demo_b")["access_token"])

    reset_a = client.post("/api/demo/reset-f01", **_auth_headers(token_a)).json()
    rent_event_a = next(ev for ev in reset_a["agenda_events"] if ev["kind"] == "bill")
    today = engine.today_jakarta().isoformat()

    # Simulasi fallback F01 untuk pembelian Rp200.000 hari ini.
    plan_resp = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": today,
                "horizon_days": 14,
                "expected_version": 1,
            }
        ),
        content_type="application/json",
        **_auth_headers(token_a),
    )
    assert plan_resp.status_code == 200, plan_resp.content
    plan = plan_resp.json()
    assert plan["mode"] == "local_fallback"
    assert plan["max_shortfall_rp"] == 150_000
    top_option = plan["options"][0]
    assert top_option["action_type"] == "cap"
    assert top_option["purchase_amount_rp"] == 50_000

    # Akun B wajib ditolak 403 saat menyentuh proposal atau agenda Akun A.
    cross_decision = client.post(
        "/api/decision",
        data=json.dumps(
            {
                "proposal_id": plan["proposal_id"],
                "proposal_version": 1,
                "expected_version": 1,
                "option_id": top_option["option_id"],
                "decision": "approve",
            }
        ),
        content_type="application/json",
        **_auth_headers(token_b, idempotency_key=f"cross-{uuid.uuid4()}"),
    )
    assert cross_decision.status_code == 403

    cross_delete = client.post(
        "/api/mutate",
        data=json.dumps(
            {
                "operation": "delete_agenda_event",
                "expected_version": 1,
                "agenda_event_id": rent_event_a["id"],
            }
        ),
        content_type="application/json",
        **_auth_headers(token_b, idempotency_key=f"cross-del-{uuid.uuid4()}"),
    )
    assert cross_delete.status_code == 403

    # Persetujuan batas Rp50.000 oleh Akun A: version 1 -> 2, saldo aktual tetap Rp500.000.
    approve_key = f"approve-{uuid.uuid4()}"
    approve_payload = {
        "proposal_id": plan["proposal_id"],
        "proposal_version": 1,
        "expected_version": 1,
        "option_id": top_option["option_id"],
        "decision": "approve",
    }
    approve_resp = client.post(
        "/api/decision",
        data=json.dumps(approve_payload),
        content_type="application/json",
        **_auth_headers(token_a, idempotency_key=approve_key),
    )
    assert approve_resp.status_code == 200, approve_resp.content
    approved = approve_resp.json()
    assert approved["version"] == 2
    assert approved["actual_balance_rp"] == 500_000
    assert approved["cap_rp"] == 50_000
    assert approved["safe_to_spend_rp"] == 50_000
    assert SavedPlan.objects.filter(user=user_a).count() == 1

    replay = client.post(
        "/api/decision",
        data=json.dumps(approve_payload),
        content_type="application/json",
        **_auth_headers(token_a, idempotency_key=approve_key),
    )
    assert replay.status_code == 200
    assert replay.json() == approved

    # Uji reject mencatat FeedbackLog tanpa mengubah saldo atau versi.
    plan_2 = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": today,
                "horizon_days": 14,
                "expected_version": 2,
            }
        ),
        content_type="application/json",
        **_auth_headers(token_a),
    ).json()
    reject_resp = client.post(
        "/api/decision",
        data=json.dumps(
            {
                "proposal_id": plan_2["proposal_id"],
                "proposal_version": 2,
                "expected_version": 2,
                "option_id": plan_2["options"][0]["option_id"],
                "decision": "reject",
            }
        ),
        content_type="application/json",
        **_auth_headers(token_a, idempotency_key=f"reject-{uuid.uuid4()}"),
    )
    assert reject_resp.status_code == 200
    assert reject_resp.json()["version"] == 2
    assert reject_resp.json()["actual_balance_rp"] == 500_000
    assert FeedbackLog.objects.filter(user=user_a, decision="reject").count() == 1

    # Proposal kedaluwarsa mengembalikan 409 PROPOSAL_EXPIRED.
    plan_3 = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": today,
                "horizon_days": 14,
                "expected_version": 2,
            }
        ),
        content_type="application/json",
        **_auth_headers(token_a),
    ).json()
    Proposal.objects.filter(id=plan_3["proposal_id"]).update(
        expires_at=engine.utc_now() - timedelta(minutes=1)
    )
    expired_resp = client.post(
        "/api/decision",
        data=json.dumps(
            {
                "proposal_id": plan_3["proposal_id"],
                "proposal_version": 2,
                "expected_version": 2,
                "option_id": plan_3["options"][0]["option_id"],
                "decision": "approve",
            }
        ),
        content_type="application/json",
        **_auth_headers(token_a, idempotency_key=f"exp-{uuid.uuid4()}"),
    )
    assert expired_resp.status_code == 409
    assert expired_resp.json()["code"] == "PROPOSAL_EXPIRED"


def test_plan_no_safe_options_returns_422_and_openapi_docs(client: Client) -> None:
    user = _make_user("demo_f01", is_demo=True)
    token = str(_login(client, "demo_f01")["access_token"])
    client.post("/api/demo/reset-f01", **_auth_headers(token))

    # Tambahkan tagihan wajib besar agar seluruh kandidat melanggar cadangan konservatif.
    AgendaEvent.objects.create(
        user=user,
        kind="bill",
        title="Emergency Bill",
        amount_rp=500_000,
        due_date=engine.today_jakarta() + timedelta(days=1),
        priority=5,
    )
    no_opt = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": engine.today_jakarta().isoformat(),
                "horizon_days": 14,
                "expected_version": 1,
            }
        ),
        content_type="application/json",
        **_auth_headers(token),
    )
    assert no_opt.status_code == 422
    assert no_opt.json()["code"] == "NO_SAFE_OPTIONS"
    assert no_opt.json()["options"] == []

    docs_resp = client.get("/api/docs")
    assert docs_resp.status_code == 200
    openapi_resp = client.get("/api/openapi.json")
    assert openapi_resp.status_code == 200
    paths = openapi_resp.json()["paths"]
    for expected_path in (
        "/api/auth/login",
        "/api/auth/register",
        "/api/auth/refresh",
        "/api/auth/logout",
        "/api/state",
        "/api/mutate",
        "/api/plan",
        "/api/decision",
        "/api/agent/threads/active",
        "/api/agent/threads",
        "/api/demo/reset-f01",
    ):
        assert expected_path in paths, f"Missing OpenAPI path: {expected_path}"


@override_settings(ENABLE_DEMO_ENDPOINTS=False)
def test_demo_reset_f01_returns_404_when_disabled_at_runtime(client: Client) -> None:
    _make_user("demo_f01", is_demo=True)
    _make_user("regular_user", is_demo=False)

    demo_token = str(_login(client, "demo_f01")["access_token"])
    regular_token = str(_login(client, "regular_user")["access_token"])

    demo_resp = client.post("/api/demo/reset-f01", **_auth_headers(demo_token))
    assert demo_resp.status_code == 404
    assert demo_resp.json()["code"] == "NOT_FOUND"

    regular_resp = client.post("/api/demo/reset-f01", **_auth_headers(regular_token))
    assert regular_resp.status_code == 404
    assert regular_resp.json()["code"] == "NOT_FOUND"


@override_settings(APP_NAME="KasKu")
def test_fallback_plan_notice_uses_app_name(client: Client) -> None:
    _make_user("demo_f01", is_demo=True)
    token = str(_login(client, "demo_f01")["access_token"])
    client.post("/api/demo/reset-f01", **_auth_headers(token))

    resp = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": engine.today_jakarta().isoformat(),
                "horizon_days": 14,
                "expected_version": 1,
            }
        ),
        content_type="application/json",
        **_auth_headers(token),
    )
    assert resp.status_code == 200, resp.content
    plan = resp.json()
    expected_notice = "KasKu AI is temporarily unavailable — showing deterministic local simulation."
    assert plan["notice"] == expected_notice
    assert AgentRun.objects.get(id=plan["run_id"]).assistant_message == expected_notice


def test_auth_register_isolated_non_demo_and_validation(client: Client) -> None:
    mismatch = client.post(
        "/api/auth/register",
        data=json.dumps(
            {
                "username": "new_student",
                "password": "StrongPassword123",
                "confirm_password": "OtherPassword123",
            }
        ),
        content_type="application/json",
    )
    assert mismatch.status_code == 422
    assert mismatch.json()["code"] == "PASSWORD_MISMATCH"

    short_pw = client.post(
        "/api/auth/register",
        data=json.dumps(
            {
                "username": "new_student",
                "password": "short",
                "confirm_password": "short",
            }
        ),
        content_type="application/json",
    )
    assert short_pw.status_code == 422
    assert short_pw.json()["code"] == "WEAK_PASSWORD"

    created = client.post(
        "/api/auth/register",
        data=json.dumps(
            {
                "username": "new_student",
                "password": "StrongPassword123",
                "confirm_password": "StrongPassword123",
            }
        ),
        content_type="application/json",
    )
    assert created.status_code == 200, created.content
    data = created.json()
    assert data["user"]["username"] == "new_student"
    assert data["user"]["is_demo"] is False
    token = str(data["access_token"])

    state_resp = client.get("/api/state", **_auth_headers(token))
    assert state_resp.status_code == 200
    assert state_resp.json()["actual_balance_rp"] == 0

    demo_forbidden = client.post("/api/demo/reset-f01", **_auth_headers(token))
    assert demo_forbidden.status_code == 403

    duplicate = client.post(
        "/api/auth/register",
        data=json.dumps(
            {
                "username": "New_Student",
                "password": "StrongPassword123",
                "confirm_password": "StrongPassword123",
            }
        ),
        content_type="application/json",
    )
    assert duplicate.status_code == 409
    assert duplicate.json()["code"] == "USERNAME_TAKEN"


def test_fallback_plan_forwards_user_constraint_keep_purchase(client: Client) -> None:
    user = _make_user("constraint_user", is_demo=False)
    AccountProfile.objects.filter(user=user).update(opening_rp=500_000, reserve_rp=100_000, version=1)
    today = engine.today_jakarta()
    AgendaEvent.objects.create(
        user=user,
        kind="bill",
        title="Fixed Bill",
        amount_rp=200_000,
        due_date=today + timedelta(days=1),
        priority=5,
        repeat_rule={"preset": "none"},
    )
    goal = SavingsGoal.objects.create(
        user=user,
        title="Flexible Goal",
        target_rp=250_000,
        saved_rp=0,
        due_date=today + timedelta(days=2),
        priority=1,
    )
    token = str(_login(client, "constraint_user")["access_token"])

    resp = client.post(
        "/api/plan",
        data=json.dumps(
            {
                "amount_rp": 200_000,
                "purchase_date": today.isoformat(),
                "horizon_days": 14,
                "expected_version": 1,
                "user_constraint": "Pertahankan pembelian Rp200.000, tunda target fleksibel saja",
            }
        ),
        content_type="application/json",
        **_auth_headers(token),
    )
    assert resp.status_code == 200, resp.content
    options = resp.json()["options"]
    assert len(options) >= 1
    assert options[0]["action_type"] == "keep"
    assert str(goal.id) in options[0]["deferred_goal_ids"]


def test_decision_cross_midnight_wib_returns_409_not_500(client: Client) -> None:
    user = _make_user("midnight_user", is_demo=False)
    AccountProfile.objects.filter(user=user).update(opening_rp=500_000, reserve_rp=100_000, version=1)
    yesterday = (engine.today_jakarta() - timedelta(days=1)).isoformat()
    run = AgentRun.objects.create(
        user=user,
        state_version=1,
        goal_text="Buy item yesterday",
        mode="local_fallback",
        status="completed",
    )
    proposal = Proposal.objects.create(
        run=run,
        user=user,
        state_version=1,
        options_json=[
            {
                "option_id": "opt_past_123",
                "action_type": "cap",
                "purchase_amount_rp": 50_000,
                "purchase_date": yesterday,
                "deferred_goal_ids": [],
                "projection": {"horizon_days": 14},
            }
        ],
        status="pending",
        expires_at=engine.utc_now() + timedelta(minutes=25),
    )
    token = str(_login(client, "midnight_user")["access_token"])

    resp = client.post(
        "/api/decision",
        data=json.dumps(
            {
                "proposal_id": str(proposal.id),
                "proposal_version": 1,
                "expected_version": 1,
                "option_id": "opt_past_123",
                "decision": "approve",
            }
        ),
        content_type="application/json",
        **_auth_headers(token, idempotency_key=f"midnight-{uuid.uuid4()}"),
    )
    assert resp.status_code == 409, resp.content
    assert resp.json()["code"] == "PROPOSAL_EXPIRED"
    proposal.refresh_from_db()
    assert proposal.status == "expired"
