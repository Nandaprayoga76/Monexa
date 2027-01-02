"""Definisi router REST API Django Ninja dan pendaftaran endpoint OpenAPI 3.1."""

from __future__ import annotations

from uuid import UUID

from django.conf import settings
from django.contrib.auth import authenticate
from django.http import HttpRequest
from ninja import Body, Header, NinjaAPI, Query, Status

from core.auth import (
    BearerAuth,
    create_token_pair,
    revoke_refresh_token,
    rotate_refresh_token,
)
from core.errors import ApiError, register_exception_handlers
from core.orchestrator import (
    create_new_thread,
    get_active_thread_detail,
    get_agent_run_detail,
    start_agent_run,
)
from core.schemas import (
    AgentRunCreateIn,
    AgentRunDetailOut,
    AgentRunStartOut,
    AgentThreadOut,
    DecisionIn,
    DecisionOut,
    DemoResetOut,
    LoginIn,
    LogoutIn,
    MessageOut,
    MutateIn,
    MutateOut,
    PlanIn,
    PlanOut,
    RefreshIn,
    RegisterIn,
    StateOut,
    TokenPairOut,
)
from core.services import (
    DEFAULT_HORIZON_DAYS,
    execute_decision,
    execute_fallback_plan,
    execute_mutation,
    get_user_state,
    register_user,
    reset_demo_f01,
)

bearer_auth = BearerAuth()

api = NinjaAPI(
    title=f"{settings.APP_NAME} API",
    version="1.0.0",
    description=f"Backend API for {settings.APP_NAME} personal cashflow planning.",
    docs_url="/docs",
    openapi_url="/openapi.json",
)
register_exception_handlers(api)


@api.post("/auth/login", response=TokenPairOut, tags=["auth"])
def login_view(request: HttpRequest, payload: LoginIn) -> dict[str, object]:
    user = authenticate(request, username=payload.username, password=payload.password)
    if user is None or not user.is_active:
        raise ApiError(401, "UNAUTHORIZED", "Invalid username or password.")

    tokens = create_token_pair(user)
    return {
        **tokens,
        "user": {
            "id": user.id,
            "username": user.username,
            "display_name": user.display_name,
            "is_demo": user.is_demo,
        },
    }


@api.post("/auth/register", response=TokenPairOut, tags=["auth"])
def register_view(request: HttpRequest, payload: RegisterIn) -> dict[str, object]:
    user, tokens = register_user(payload)
    return {
        **tokens,
        "user": {
            "id": user.id,
            "username": user.username,
            "display_name": user.display_name,
            "is_demo": user.is_demo,
        },
    }


@api.post("/auth/refresh", response=TokenPairOut, tags=["auth"])
def refresh_view(request: HttpRequest, payload: RefreshIn) -> dict[str, object]:
    user, tokens = rotate_refresh_token(payload.refresh_token)
    return {
        **tokens,
        "user": {
            "id": user.id,
            "username": user.username,
            "display_name": user.display_name,
            "is_demo": user.is_demo,
        },
    }


@api.post("/auth/logout", response=MessageOut, auth=bearer_auth, tags=["auth"])
def logout_view(request: HttpRequest, payload: LogoutIn | None = Body(default=None)) -> dict[str, str]:
    raw_token = payload.refresh_token if payload else None
    revoke_refresh_token(request.auth, raw_token)
    return {"message": "Logged out and refresh token revoked."}


@api.get("/state", response=StateOut, auth=bearer_auth, tags=["cashflow"])
def state_view(
    request: HttpRequest,
    horizon_days: int = Query(default=DEFAULT_HORIZON_DAYS),
) -> dict[str, object]:
    return get_user_state(request.auth, horizon_days=horizon_days)


@api.post("/mutate", response=MutateOut, auth=bearer_auth, tags=["cashflow"])
def mutate_view(
    request: HttpRequest,
    payload: MutateIn,
    idempotency_key: str = Header(..., alias="Idempotency-Key"),
) -> Status[dict[str, object]]:
    status_code, data = execute_mutation(request.auth, payload, idempotency_key)
    return Status(status_code, data)


@api.post("/plan", response=PlanOut, auth=bearer_auth, tags=["planning"])
def plan_view(request: HttpRequest, payload: PlanIn) -> dict[str, object]:
    return execute_fallback_plan(request.auth, payload)


@api.post("/decision", response=DecisionOut, auth=bearer_auth, tags=["planning"])
def decision_view(
    request: HttpRequest,
    payload: DecisionIn,
    idempotency_key: str = Header(..., alias="Idempotency-Key"),
) -> Status[dict[str, object]]:
    status_code, data = execute_decision(request.auth, payload, idempotency_key)
    return Status(status_code, data)


@api.get("/agent/threads/active", response=AgentThreadOut, auth=bearer_auth, tags=["agent"])
def get_active_thread_view(request: HttpRequest) -> dict[str, object]:
    return get_active_thread_detail(request.auth)


@api.post("/agent/threads", response=AgentThreadOut, auth=bearer_auth, tags=["agent"])
def create_agent_thread_view(request: HttpRequest) -> dict[str, object]:
    return create_new_thread(request.auth)


@api.post("/agent/runs", response=AgentRunStartOut, auth=bearer_auth, tags=["agent"])
def create_agent_run_view(request: HttpRequest, payload: AgentRunCreateIn) -> dict[str, object]:
    return start_agent_run(request.auth, payload)


@api.get("/agent/runs/{run_id}", response=AgentRunDetailOut, auth=bearer_auth, tags=["agent"])
def get_agent_run_view(request: HttpRequest, run_id: UUID) -> dict[str, object]:
    return get_agent_run_detail(request.auth, run_id)


# Sesuai kebijakan produksi, endpoint /api/demo/* hanya didaftarkan bila diizinkan env.
if settings.ENABLE_DEMO_ENDPOINTS:

    @api.post("/demo/reset-f01", response=DemoResetOut, auth=bearer_auth, tags=["demo"])
    def demo_reset_f01_view(request: HttpRequest) -> dict[str, object]:
        # Guard dinamis tetap mengevaluasi setting saat runtime (termasuk override_settings di pytest).
        if not settings.ENABLE_DEMO_ENDPOINTS:
            raise ApiError(404, "NOT_FOUND", "Demo endpoints are disabled.")
        return reset_demo_f01(request.auth)
