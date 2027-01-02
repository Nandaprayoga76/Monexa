"""Suite pengujian QA keamanan, konkurensi, idempotensi, dan kontrak OpenAPI 3.1."""

from __future__ import annotations

import json
import os
import subprocess
import sys
import uuid
from datetime import timedelta
from pathlib import Path
from typing import Any

import jwt
import pytest
from django.conf import settings
from django.core.management import call_command
from django.core.management.base import CommandError
from django.test import Client, override_settings
from pydantic import ValidationError

import engine
from core.api import api
from core.auth import JWT_ALGORITHM, TOKEN_TYPE_ACCESS
from core.models import (
    AccountProfile,
    AgendaEvent,
    AgendaOccurrenceRealization,
    Proposal,
    Transaction,
    User,
)
from core.schemas import DecisionIn, MutateIn, PlanIn

DEFAULT_PASSWORD = "qa-secret-pass-123"
BACKEND_DIR = Path(__file__).resolve().parents[1]
PROD_TEST_SECRET = "qa-production-test-secret-key-at-least-32-bytes"
REQUIRED_DAY2_ROUTES: tuple[tuple[str, str, bool, bool], ...] = (
    # (path, method, requires_bearer, requires_idempotency_key)
    ("/api/auth/login", "post", False, False),
    ("/api/auth/register", "post", False, False),
    ("/api/auth/refresh", "post", False, False),
    ("/api/auth/logout", "post", True, False),
    ("/api/state", "get", True, False),
    ("/api/mutate", "post", True, True),
    ("/api/plan", "post", True, False),
    ("/api/decision", "post", True, True),
    ("/api/agent/runs", "post", True, False),
    ("/api/agent/threads/active", "get", True, False),
    ("/api/agent/threads", "post", True, False),
)


def _make_user(
    username: str,
    password: str = DEFAULT_PASSWORD,
    *,
    is_demo: bool = True,
) -> User:
    user = User.objects.create_user(username=username, password=password, is_demo=is_demo)
    AccountProfile.objects.create(user=user, opening_rp=0, reserve_rp=0, version=1)
    return user


def _post_json(
    client: Client,
    url: str,
    payload: dict[str, Any] | None = None,
    *,
    token: str | None = None,
    idempotency_key: str | None = None,
) -> Any:
    headers: dict[str, str] = {}
    if token is not None:
        headers["HTTP_AUTHORIZATION"] = f"Bearer {token}"
    if idempotency_key is not None:
        headers["HTTP_IDEMPOTENCY_KEY"] = idempotency_key
    body = "" if payload is None else json.dumps(payload)
    return client.post(url, data=body, content_type="application/json", **headers)


def _login(client: Client, username: str, password: str = DEFAULT_PASSWORD) -> dict[str, Any]:
    resp = _post_json(client, "/api/auth/login", {"username": username, "password": password})
    assert resp.status_code == 200, resp.content
    return resp.json()


def _create_f01_plan(
    client: Client,
    token: str,
    *,
    expected_version: int = 1,
    amount_rp: int = 200_000,
) -> dict[str, Any]:
    resp = _post_json(
        client,
        "/api/plan",
        {
            "amount_rp": amount_rp,
            "purchase_date": engine.today_jakarta().isoformat(),
            "horizon_days": 14,
            "expected_version": expected_version,
        },
        token=token,
    )
    assert resp.status_code == 200, resp.content
    return resp.json()


def test_openapi_contract_matches_day2_spec() -> None:
    """Verifikasi kontrak OpenAPI 3.1 (rute, metode, auth Bearer, dan header Idempotency-Key)."""
    schema = api.get_openapi_schema()
    assert str(schema["openapi"]).startswith("3.1")
    assert settings.APP_NAME in str(schema["info"]["title"])

    paths = schema["paths"]
    for route_path, method, requires_bearer, requires_idempotency in REQUIRED_DAY2_ROUTES:
        assert route_path in paths, f"Missing OpenAPI path: {route_path}"
        assert method in paths[route_path], f"Missing method {method} on {route_path}"
        operation = paths[route_path][method]

        security = operation.get("security", [])
        if requires_bearer:
            assert any("BearerAuth" in item for item in security), f"{route_path} must require BearerAuth"
        else:
            assert not security, f"{route_path} must not require auth"

        header_params = {
            param["name"]: param
            for param in operation.get("parameters", [])
            if param.get("in") == "header"
        }
        if requires_idempotency:
            assert "Idempotency-Key" in header_params, f"{route_path} must declare Idempotency-Key header"
            assert header_params["Idempotency-Key"].get("required") is True

    if settings.ENABLE_DEMO_ENDPOINTS:
        assert "/api/demo/reset-f01" in paths
        assert "post" in paths["/api/demo/reset-f01"]
        demo_sec = paths["/api/demo/reset-f01"]["post"].get("security", [])
        assert any("BearerAuth" in item for item in demo_sec)


def test_schema_rejects_bool_and_float_for_rupiah_fields() -> None:
    """Validasi batas integer ketat pada Pydantic: tolak bool dan float untuk seluruh field Rupiah/versi."""
    today = engine.today_jakarta()

    for bad_val in (True, False, 100.5, 50000.0):
        with pytest.raises(ValidationError):
            MutateIn(operation="add_transaction", expected_version=bad_val)  # type: ignore[arg-type]
        with pytest.raises(ValidationError):
            MutateIn(operation="add_transaction", expected_version=1, amount_rp=bad_val)  # type: ignore[arg-type]
        with pytest.raises(ValidationError):
            MutateIn(operation="update_profile", expected_version=1, reserve_rp=bad_val)  # type: ignore[arg-type]
        with pytest.raises(ValidationError):
            PlanIn(amount_rp=bad_val, purchase_date=today, horizon_days=14, expected_version=1)  # type: ignore[arg-type]
        with pytest.raises(ValidationError):
            PlanIn(amount_rp=200_000, purchase_date=today, horizon_days=bad_val, expected_version=1)  # type: ignore[arg-type]
        with pytest.raises(ValidationError):
            DecisionIn(
                proposal_id=uuid.uuid4(),
                proposal_version=bad_val,  # type: ignore[arg-type]
                expected_version=1,
                option_id="opt_1",
                decision="approve",
            )


def test_production_env_disables_demo_endpoints_by_default() -> None:
    """Pastikan kebijakan produksi menonaktifkan /api/demo/* secara default kecuali ENABLE_DEMO_ENDPOINTS=true."""
    base_env = os.environ.copy()
    base_env["PYTHONPATH"] = str(BACKEND_DIR)
    base_env["DJANGO_SETTINGS_MODULE"] = "config.settings"
    base_env["DJANGO_ENV_FILE"] = str(BACKEND_DIR / ".nonexistent-qa-env")
    base_env["APP_ENV"] = "production"
    base_env["DJANGO_SECRET_KEY"] = PROD_TEST_SECRET
    base_env["JWT_SECRET_KEY"] = PROD_TEST_SECRET
    base_env.pop("ENABLE_DEMO_ENDPOINTS", None)

    probe = (
        "import json, django; django.setup(); "
        "from django.conf import settings; from core.api import api; "
        "print(json.dumps({'enabled': settings.ENABLE_DEMO_ENDPOINTS, "
        "'has_demo': '/api/demo/reset-f01' in api.get_openapi_schema()['paths']}))"
    )
    prod_default = subprocess.run(
        [sys.executable, "-c", probe],
        env=base_env,
        capture_output=True,
        text=True,
        check=True,
    )
    result_default = json.loads(prod_default.stdout.strip().splitlines()[-1])
    assert result_default["enabled"] is False
    assert result_default["has_demo"] is False

    prod_opt_in_env = base_env.copy()
    prod_opt_in_env["ENABLE_DEMO_ENDPOINTS"] = "true"
    prod_opt_in = subprocess.run(
        [sys.executable, "-c", probe],
        env=prod_opt_in_env,
        capture_output=True,
        text=True,
        check=True,
    )
    result_opt_in = json.loads(prod_opt_in.stdout.strip().splitlines()[-1])
    assert result_opt_in["enabled"] is True
    assert result_opt_in["has_demo"] is True


@pytest.mark.django_db
def test_auth_negative_cases_return_401(client: Client) -> None:
    user = _make_user("qa_auth_user")

    # Password salah & user tidak dikenal wajib 401.
    assert _post_json(client, "/api/auth/login", {"username": "qa_auth_user", "password": "wrong"}).status_code == 401
    assert _post_json(client, "/api/auth/login", {"username": "unknown_user", "password": DEFAULT_PASSWORD}).status_code == 401

    # Endpoint terproteksi tanpa Bearer / token rusak wajib 401.
    assert client.get("/api/state").status_code == 401
    assert client.get("/api/state", HTTP_AUTHORIZATION="Bearer invalid.jwt.token").status_code == 401

    # Access token kedaluwarsa wajib 401.
    expired_ts = int((engine.utc_now() - timedelta(minutes=5)).timestamp())
    expired_access = jwt.encode(
        {
            "sub": str(user.id),
            "type": TOKEN_TYPE_ACCESS,
            "jti": uuid.uuid4().hex,
            "iat": expired_ts - 60,
            "exp": expired_ts,
        },
        settings.JWT_SECRET_KEY,
        algorithm=JWT_ALGORITHM,
    )
    assert client.get("/api/state", HTTP_AUTHORIZATION=f"Bearer {expired_access}").status_code == 401

    # Tukar peran token (refresh dipakai sbg access & access dipakai sbg refresh) wajib 401.
    session_1 = _login(client, "qa_auth_user")
    session_2 = _login(client, "qa_auth_user")
    assert client.get("/api/state", HTTP_AUTHORIZATION=f"Bearer {session_1['refresh_token']}").status_code == 401
    assert _post_json(client, "/api/auth/refresh", {"refresh_token": session_1["access_token"]}).status_code == 401

    # Logout tanpa body mencabut seluruh refresh token aktif milik user.
    logout_all = _post_json(client, "/api/auth/logout", None, token=str(session_1["access_token"]))
    assert logout_all.status_code == 200
    assert _post_json(client, "/api/auth/refresh", {"refresh_token": session_1["refresh_token"]}).status_code == 401
    assert _post_json(client, "/api/auth/refresh", {"refresh_token": session_2["refresh_token"]}).status_code == 401


@pytest.mark.django_db
def test_cross_account_isolation_403_and_state_privacy(client: Client) -> None:
    user_a = _make_user("demo_f01", is_demo=True)
    _make_user("demo_b", is_demo=True)
    token_a = str(_login(client, "demo_f01")["access_token"])
    token_b = str(_login(client, "demo_b")["access_token"])

    reset_a = _post_json(client, "/api/demo/reset-f01", token=token_a).json()
    rent_event_a = next(ev for ev in reset_a["agenda_events"] if ev["kind"] == "bill")
    today = engine.today_jakarta().isoformat()

    tx_a = _post_json(
        client,
        "/api/mutate",
        {
            "operation": "add_transaction",
            "expected_version": 1,
            "tx_type": "expense",
            "amount_rp": 15_000,
            "category": "snack",
            "tx_date": today,
            "note": "private note",
        },
        token=token_a,
        idempotency_key=f"iso-tx-{uuid.uuid4()}",
    ).json()
    plan_a = _create_f01_plan(client, token_a, expected_version=2)

    # State Akun B wajib kosong dan terisolasi penuh dari data Akun A.
    state_b = client.get("/api/state", HTTP_AUTHORIZATION=f"Bearer {token_b}")
    assert state_b.status_code == 200
    state_b_json = state_b.json()
    assert state_b_json["transactions"] == []
    assert state_b_json["agenda_events"] == []
    assert state_b_json["saved_plans"] == []
    assert state_b_json["pending_run_id"] is None

    # Akun B dilarang menghapus transaksi, menghapus agenda, atau merealisasikan agenda Akun A.
    del_tx_b = _post_json(
        client,
        "/api/mutate",
        {
            "operation": "delete_transaction",
            "expected_version": 1,
            "transaction_id": tx_a["created_id"],
        },
        token=token_b,
        idempotency_key=f"iso-del-tx-{uuid.uuid4()}",
    )
    assert del_tx_b.status_code == 403
    assert Transaction.objects.filter(id=tx_a["created_id"], user=user_a).exists()

    realize_b = _post_json(
        client,
        "/api/mutate",
        {
            "operation": "realize_agenda_event",
            "expected_version": 1,
            "agenda_event_id": rent_event_a["id"],
            "tx_date": today,
        },
        token=token_b,
        idempotency_key=f"iso-realize-{uuid.uuid4()}",
    )
    assert realize_b.status_code == 403
    assert not AgendaOccurrenceRealization.objects.filter(agenda_event_id=rent_event_a["id"]).exists()

    # Akun B dilarang menyetujui atau menolak proposal Akun A.
    for choice in ("approve", "reject"):
        cross_dec = _post_json(
            client,
            "/api/decision",
            {
                "proposal_id": plan_a["proposal_id"],
                "proposal_version": 2,
                "expected_version": 1,
                "option_id": plan_a["options"][0]["option_id"],
                "decision": choice,
            },
            token=token_b,
            idempotency_key=f"iso-dec-{choice}-{uuid.uuid4()}",
        )
        assert cross_dec.status_code == 403
    assert Proposal.objects.get(id=plan_a["proposal_id"]).status == "pending"


@pytest.mark.django_db
def test_optimistic_locking_stale_version_and_decision_guards(client: Client) -> None:
    _make_user("demo_f01", is_demo=True)
    token = str(_login(client, "demo_f01")["access_token"])
    _post_json(client, "/api/demo/reset-f01", token=token)
    today = engine.today_jakarta().isoformat()

    # /api/plan dengan expected_version usang wajib 409 STALE_VERSION.
    stale_plan = _post_json(
        client,
        "/api/plan",
        {
            "amount_rp": 200_000,
            "purchase_date": today,
            "horizon_days": 14,
            "expected_version": 99,
        },
        token=token,
    )
    assert stale_plan.status_code == 409
    assert stale_plan.json()["code"] == "STALE_VERSION"
    assert stale_plan.json()["current_version"] == 1

    # Buat proposal di v1, lalu mutasi state (v1 -> v2) sehingga proposal jadi stale.
    plan_v1 = _create_f01_plan(client, token, expected_version=1)
    mut = _post_json(
        client,
        "/api/mutate",
        {"operation": "update_profile", "expected_version": 1, "reserve_rp": 100_000},
        token=token,
        idempotency_key=f"lock-mut-{uuid.uuid4()}",
    )
    assert mut.status_code == 200
    assert mut.json()["version"] == 2
    assert mut.json()["stale_proposals_marked"] == 1

    # Menyetujui proposal stale (baik dengan expected_version lama maupun terbaru) wajib 409 STALE_VERSION.
    for exp_ver in (1, 2):
        dec_stale = _post_json(
            client,
            "/api/decision",
            {
                "proposal_id": plan_v1["proposal_id"],
                "proposal_version": 1,
                "expected_version": exp_ver,
                "option_id": plan_v1["options"][0]["option_id"],
                "decision": "approve",
            },
            token=token,
            idempotency_key=f"lock-stale-{exp_ver}-{uuid.uuid4()}",
        )
        assert dec_stale.status_code == 409
        assert dec_stale.json()["code"] == "STALE_VERSION"

    # Proposal baru di v2: proposal_version salah -> 409 STALE_VERSION.
    plan_v2 = _create_f01_plan(client, token, expected_version=2)
    bad_prop_ver = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan_v2["proposal_id"],
            "proposal_version": 1,
            "expected_version": 2,
            "option_id": plan_v2["options"][0]["option_id"],
            "decision": "approve",
        },
        token=token,
        idempotency_key=f"lock-pver-{uuid.uuid4()}",
    )
    assert bad_prop_ver.status_code == 409
    assert bad_prop_ver.json()["code"] == "STALE_VERSION"

    # Reject proposal, lalu coba putuskan lagi dengan Idempotency-Key baru -> 409 PROPOSAL_ALREADY_DECIDED.
    reject_ok = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan_v2["proposal_id"],
            "proposal_version": 2,
            "expected_version": 2,
            "option_id": plan_v2["options"][0]["option_id"],
            "decision": "reject",
        },
        token=token,
        idempotency_key=f"lock-rej-{uuid.uuid4()}",
    )
    assert reject_ok.status_code == 200

    decide_again = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan_v2["proposal_id"],
            "proposal_version": 2,
            "expected_version": 2,
            "option_id": plan_v2["options"][0]["option_id"],
            "decision": "approve",
        },
        token=token,
        idempotency_key=f"lock-reapprove-{uuid.uuid4()}",
    )
    assert decide_again.status_code == 409
    assert decide_again.json()["code"] == "PROPOSAL_ALREADY_DECIDED"


@pytest.mark.django_db
def test_idempotency_missing_key_and_cross_account_scoping(client: Client) -> None:
    _make_user("demo_f01", is_demo=True)
    _make_user("demo_b", is_demo=True)
    token_a = str(_login(client, "demo_f01")["access_token"])
    token_b = str(_login(client, "demo_b")["access_token"])
    _post_json(client, "/api/demo/reset-f01", token=token_a)
    _post_json(client, "/api/demo/reset-f01", token=token_b)

    # Tanpa header atau header spasi wajib ditolak 422.
    no_key_mut = _post_json(
        client,
        "/api/mutate",
        {"operation": "update_profile", "expected_version": 1, "reserve_rp": 100_000},
        token=token_a,
    )
    assert no_key_mut.status_code == 422

    blank_key_mut = _post_json(
        client,
        "/api/mutate",
        {"operation": "update_profile", "expected_version": 1, "reserve_rp": 100_000},
        token=token_a,
        idempotency_key="   ",
    )
    assert blank_key_mut.status_code == 422
    assert blank_key_mut.json()["code"] == "MISSING_IDEMPOTENCY_KEY"

    plan_a = _create_f01_plan(client, token_a, expected_version=1)
    no_key_dec = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan_a["proposal_id"],
            "proposal_version": 1,
            "expected_version": 1,
            "option_id": plan_a["options"][0]["option_id"],
            "decision": "reject",
        },
        token=token_a,
    )
    assert no_key_dec.status_code == 422

    # Key identik lintas akun (user_a vs user_b) dan lintas endpoint (/mutate vs /decision) tidak boleh bentrok.
    shared_key = f"shared-{uuid.uuid4()}"
    mut_a = _post_json(
        client,
        "/api/mutate",
        {"operation": "update_profile", "expected_version": 1, "reserve_rp": 120_000},
        token=token_a,
        idempotency_key=shared_key,
    )
    mut_b = _post_json(
        client,
        "/api/mutate",
        {"operation": "update_profile", "expected_version": 1, "reserve_rp": 150_000},
        token=token_b,
        idempotency_key=shared_key,
    )
    assert mut_a.status_code == 200 and mut_a.json()["reserve_rp"] == 120_000
    assert mut_b.status_code == 200 and mut_b.json()["reserve_rp"] == 150_000

    plan_a_v2 = _create_f01_plan(client, token_a, expected_version=2)
    dec_a = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan_a_v2["proposal_id"],
            "proposal_version": 2,
            "expected_version": 2,
            "option_id": plan_a_v2["options"][0]["option_id"],
            "decision": "reject",
        },
        token=token_a,
        idempotency_key=shared_key,
    )
    assert dec_a.status_code == 200
    assert dec_a.json()["decision"] == "reject"


@pytest.mark.django_db
def test_validation_integrity_422_boundaries(client: Client) -> None:
    _make_user("demo_f01", is_demo=True)
    token = str(_login(client, "demo_f01")["access_token"])
    _post_json(client, "/api/demo/reset-f01", token=token)
    today = engine.today_jakarta()

    # Mutasi dengan nilai ilegal wajib 422.
    invalid_mutations: list[dict[str, Any]] = [
        {"operation": "add_transaction", "expected_version": 1, "tx_type": "expense", "amount_rp": 0},
        {"operation": "add_transaction", "expected_version": 1, "tx_type": "expense", "amount_rp": -5_000},
        {"operation": "add_transaction", "expected_version": 1, "tx_type": "expense", "amount_rp": 100.5},
        {"operation": "update_profile", "expected_version": 1},
        {"operation": "update_profile", "expected_version": 1, "reserve_rp": -1},
        {
            "operation": "add_agenda_event",
            "expected_version": 1,
            "kind": "bill",
            "title": "   ",
            "amount_rp": 50_000,
            "due_date": today.isoformat(),
        },
        {
            "operation": "add_agenda_event",
            "expected_version": 1,
            "kind": "bill",
            "title": "Bad priority",
            "amount_rp": 50_000,
            "due_date": today.isoformat(),
            "priority": 6,
        },
        {
            "operation": "add_agenda_event",
            "expected_version": 1,
            "kind": "goal",
            "title": "Legacy goal rejected",
            "amount_rp": 50_000,
            "due_date": today.isoformat(),
        },
    ]
    for idx, payload in enumerate(invalid_mutations):
        resp = _post_json(
            client,
            "/api/mutate",
            payload,
            token=token,
            idempotency_key=f"val-mut-{idx}-{uuid.uuid4()}",
        )
        assert resp.status_code == 422, f"Expected 422 for payload {payload}, got {resp.status_code}"

    # Horizon ilegal di /api/state dan /api/plan serta purchase_date masa lalu wajib 422.
    assert client.get("/api/state?horizon_days=7", HTTP_AUTHORIZATION=f"Bearer {token}").status_code == 422
    assert (
        _post_json(
            client,
            "/api/plan",
            {
                "amount_rp": 200_000,
                "purchase_date": today.isoformat(),
                "horizon_days": 45,
                "expected_version": 1,
            },
            token=token,
        ).status_code
        == 422
    )
    assert (
        _post_json(
            client,
            "/api/plan",
            {
                "amount_rp": 200_000,
                "purchase_date": (today - timedelta(days=1)).isoformat(),
                "horizon_days": 14,
                "expected_version": 1,
            },
            token=token,
        ).status_code
        == 422
    )

    # Approve tanpa option_id atau dengan option_id palsu wajib 422.
    plan = _create_f01_plan(client, token, expected_version=1)
    no_opt_id = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan["proposal_id"],
            "proposal_version": 1,
            "expected_version": 1,
            "decision": "approve",
        },
        token=token,
        idempotency_key=f"val-noopt-{uuid.uuid4()}",
    )
    assert no_opt_id.status_code == 422

    fake_opt_id = _post_json(
        client,
        "/api/decision",
        {
            "proposal_id": plan["proposal_id"],
            "proposal_version": 1,
            "expected_version": 1,
            "option_id": "forged-option-id",
            "decision": "approve",
        },
        token=token,
        idempotency_key=f"val-fakeopt-{uuid.uuid4()}",
    )
    assert fake_opt_id.status_code == 422
    assert fake_opt_id.json()["code"] == "INVALID_OPTION"


@pytest.mark.django_db
def test_boundary_lengths_and_bigint_overflow_return_422_never_500(client: Client) -> None:
    """Pastikan input melebihi batas VARCHAR/BIGINT PostgreSQL mengembalikan 422 bersih, bukan 500."""
    _make_user("boundary_user", is_demo=True)
    token = str(_login(client, "boundary_user")["access_token"])
    _post_json(client, "/api/demo/reset-f01", token=token)
    today = engine.today_jakarta().isoformat()
    over_bigint = 1 << 63
    under_bigint = -(1 << 63) - 1

    bad_mutations: list[dict[str, Any]] = [
        {
            "operation": "add_agenda_event",
            "expected_version": 1,
            "kind": "bill",
            "title": "x" * 201,
            "amount_rp": 50_000,
            "due_date": today,
        },
        {
            "operation": "add_transaction",
            "expected_version": 1,
            "tx_type": "expense",
            "amount_rp": 50_000,
            "category": "c" * 65,
            "tx_date": today,
        },
        {
            "operation": "add_transaction",
            "expected_version": 1,
            "tx_type": "expense",
            "amount_rp": 50_000,
            "note": "n" * 1001,
            "tx_date": today,
        },
        {
            "operation": "add_transaction",
            "expected_version": 1,
            "tx_type": "expense",
            "amount_rp": over_bigint,
            "tx_date": today,
        },
        {
            "operation": "update_profile",
            "expected_version": 1,
            "opening_rp": under_bigint,
        },
    ]
    for idx, payload in enumerate(bad_mutations):
        resp = _post_json(
            client,
            "/api/mutate",
            payload,
            token=token,
            idempotency_key=f"bound-mut-{idx}-{uuid.uuid4()}",
        )
        assert resp.status_code == 422, f"Expected 422 for {payload}, got {resp.status_code}"

    for plan_payload in (
        {
            "amount_rp": 200_000,
            "purchase_date": today,
            "horizon_days": 14,
            "expected_version": 1,
            "user_constraint": "u" * 501,
        },
        {
            "amount_rp": over_bigint,
            "purchase_date": today,
            "horizon_days": 14,
            "expected_version": 1,
        },
    ):
        resp = _post_json(client, "/api/plan", plan_payload, token=token)
        assert resp.status_code == 422, f"Expected 422 for plan {plan_payload}, got {resp.status_code}"

    run_resp = _post_json(
        client,
        "/api/agent/runs",
        {
            "goal_text": "Cek belanja besar",
            "llm_consent": True,
            "expected_version": 1,
            "horizon_days": 14,
            "purchase_amount_rp": over_bigint,
            "purchase_date": today,
        },
        token=token,
    )
    assert run_resp.status_code == 422


@pytest.mark.django_db
def test_register_rejects_whitespace_password_and_ignores_is_demo_flag(client: Client) -> None:
    ws_resp = _post_json(
        client,
        "/api/auth/register",
        {
            "username": "ws_user",
            "password": "        ",
            "confirm_password": "        ",
        },
    )
    assert ws_resp.status_code == 422
    assert ws_resp.json()["code"] == "WEAK_PASSWORD"

    spoof_resp = _post_json(
        client,
        "/api/auth/register",
        {
            "username": "spoof_demo_user",
            "password": "StrongPassword123",
            "confirm_password": "StrongPassword123",
            "is_demo": True,
        },
    )
    assert spoof_resp.status_code == 200, spoof_resp.content
    data = spoof_resp.json()
    assert data["user"]["is_demo"] is False
    demo_resp = _post_json(client, "/api/demo/reset-f01", token=str(data["access_token"]))
    assert demo_resp.status_code == 403


@pytest.mark.django_db
def test_idempotency_replay_returns_cached_200_even_after_version_increment(client: Client) -> None:
    _make_user("replay_user", is_demo=True)
    token = str(_login(client, "replay_user")["access_token"])
    _post_json(client, "/api/demo/reset-f01", token=token)

    mut_key = f"replay-mut-{uuid.uuid4()}"
    mut_payload = {"operation": "update_profile", "expected_version": 1, "reserve_rp": 110_000}
    first_mut = _post_json(client, "/api/mutate", mut_payload, token=token, idempotency_key=mut_key)
    replay_mut = _post_json(client, "/api/mutate", mut_payload, token=token, idempotency_key=mut_key)
    assert first_mut.status_code == 200 and first_mut.json()["version"] == 2
    assert replay_mut.status_code == 200 and replay_mut.json() == first_mut.json()

    plan = _create_f01_plan(client, token, expected_version=2)
    dec_key = f"replay-dec-{uuid.uuid4()}"
    dec_payload = {
        "proposal_id": plan["proposal_id"],
        "proposal_version": 2,
        "expected_version": 2,
        "option_id": plan["options"][0]["option_id"],
        "decision": "approve",
    }
    first_dec = _post_json(client, "/api/decision", dec_payload, token=token, idempotency_key=dec_key)
    replay_dec = _post_json(client, "/api/decision", dec_payload, token=token, idempotency_key=dec_key)
    assert first_dec.status_code == 200 and first_dec.json()["version"] == 3
    assert replay_dec.status_code == 200 and replay_dec.json() == first_dec.json()


@pytest.mark.django_db
def test_seed_demo_users_production_guard_and_password_rotation(
    client: Client,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.delenv("DEMO_F01_PASSWORD", raising=False)
    monkeypatch.delenv("DEMO_B_PASSWORD", raising=False)
    with override_settings(IS_PRODUCTION=True):
        with pytest.raises(CommandError):
            call_command("seed_demo_users")

    monkeypatch.setenv("DEMO_F01_PASSWORD", "InitialDemoPass123!")
    monkeypatch.setenv("DEMO_B_PASSWORD", "InitialDemoBPass123!")
    call_command("seed_demo_users")
    assert _post_json(
        client,
        "/api/auth/login",
        {"username": "demo_f01", "password": "InitialDemoPass123!"},
    ).status_code == 200

    monkeypatch.setenv("DEMO_F01_PASSWORD", "RotatedDemoPass456!")
    call_command("seed_demo_users")
    assert _post_json(
        client,
        "/api/auth/login",
        {"username": "demo_f01", "password": "InitialDemoPass123!"},
    ).status_code == 401
    assert _post_json(
        client,
        "/api/auth/login",
        {"username": "demo_f01", "password": "RotatedDemoPass456!"},
    ).status_code == 200
