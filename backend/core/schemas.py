"""Skema Pydantic untuk kontrak request/response REST API dan validasi integer ketat."""

from __future__ import annotations

from datetime import date, datetime
from typing import Annotated, Any, Literal
from uuid import UUID

from pydantic import BaseModel, BeforeValidator, Field

BIGINT_MIN = -(1 << 63)
BIGINT_MAX = (1 << 63) - 1
MAX_CATEGORY_CHARS = 64
MAX_TITLE_CHARS = 200
MAX_NOTE_CHARS = 1000
MAX_CONSTRAINT_CHARS = 500

TxType = Literal["income", "expense"]
EventKind = Literal["bill", "essential", "goal", "income_fixed", "income_uncertain"]
RecurrenceType = Literal["none", "daily", "weekly", "monthly"]
MutateOperation = Literal[
    "add_transaction",
    "delete_transaction",
    "update_profile",
    "add_agenda_event",
    "delete_agenda_event",
    "realize_agenda_event",
]
DecisionChoice = Literal["approve", "reject"]


def _reject_bool_int(value: Any) -> Any:
    # bool merupakan subclass int di Python sehingga wajib ditolak secara eksplisit.
    if isinstance(value, bool):
        raise ValueError("Boolean value is not allowed for integer fields.")
    if isinstance(value, float):
        raise ValueError("Floating-point value is not allowed for integer Rupiah fields.")
    if isinstance(value, int) and not (BIGINT_MIN <= value <= BIGINT_MAX):
        raise ValueError("Integer value exceeds PostgreSQL BIGINT bounds.")
    return value


StrictIntField = Annotated[int, BeforeValidator(_reject_bool_int)]


class UserOut(BaseModel):
    id: UUID
    username: str
    is_demo: bool


class LoginIn(BaseModel):
    username: str = Field(min_length=1, max_length=150)
    password: str = Field(min_length=1, max_length=256)


class RegisterIn(BaseModel):
    username: str = Field(min_length=1, max_length=150)
    password: str = Field(min_length=1, max_length=256)
    confirm_password: str = Field(min_length=1, max_length=256)


class RefreshIn(BaseModel):
    refresh_token: str = Field(min_length=1)


class LogoutIn(BaseModel):
    refresh_token: str | None = None


class TokenPairOut(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserOut


class MessageOut(BaseModel):
    message: str


class TransactionOut(BaseModel):
    id: UUID
    tx_type: TxType
    amount_rp: int
    category: str
    tx_date: date
    note: str
    dedup_hash: str
    created_at: datetime


class AgendaEventOut(BaseModel):
    id: UUID
    kind: EventKind
    title: str
    amount_rp: int
    due_date: date
    priority: int
    recurrence: RecurrenceType
    realized_tx_id: UUID | None
    created_at: datetime


class SavedPlanOut(BaseModel):
    id: UUID
    proposal_id: UUID
    option_id: str
    action_type: str
    cap_rp: int | None
    target_date: date
    deferred_goals_json: list[str]
    applied_at: datetime


class WatchdogAlertOut(BaseModel):
    severity: Literal["warning", "critical"]
    reason: str
    message: str
    first_breach_date: date | None = None
    max_shortfall_rp: int = 0
    overdue_income_count: int = 0


class StateOut(BaseModel):
    today: date
    version: int
    opening_rp: int
    actual_balance_rp: int
    reserve_rp: int
    watchdog_alert: WatchdogAlertOut | None
    transactions: list[TransactionOut]
    agenda_events: list[AgendaEventOut]
    saved_plans: list[SavedPlanOut]
    baseline_projection: dict[str, Any]
    pending_run_id: UUID | None


class DemoResetOut(StateOut):
    message: str


class MutateIn(BaseModel):
    operation: MutateOperation
    expected_version: StrictIntField
    # Kolom opsional untuk add_transaction / realize_agenda_event.
    tx_type: TxType | None = None
    amount_rp: StrictIntField | None = None
    category: str | None = Field(default=None, max_length=MAX_CATEGORY_CHARS)
    tx_date: date | None = None
    note: str | None = Field(default=None, max_length=MAX_NOTE_CHARS)
    # Kolom opsional untuk delete_transaction.
    transaction_id: UUID | None = None
    # Kolom opsional untuk update_profile.
    opening_rp: StrictIntField | None = None
    reserve_rp: StrictIntField | None = None
    # Kolom opsional untuk add_agenda_event / delete_agenda_event / realize_agenda_event.
    agenda_event_id: UUID | None = None
    kind: EventKind | None = None
    title: str | None = Field(default=None, max_length=MAX_TITLE_CHARS)
    due_date: date | None = None
    priority: StrictIntField | None = None
    recurrence: RecurrenceType | None = None


class MutateOut(BaseModel):
    operation: MutateOperation
    version: int
    actual_balance_rp: int
    opening_rp: int
    reserve_rp: int
    duplicate_warning: bool = False
    created_id: UUID | None = None
    stale_proposals_marked: int = 0
    message: str


class PlanIn(BaseModel):
    amount_rp: StrictIntField
    purchase_date: date
    horizon_days: StrictIntField = 14
    expected_version: StrictIntField
    user_constraint: str | None = Field(default=None, max_length=MAX_CONSTRAINT_CHARS)


class PlanOut(BaseModel):
    mode: Literal["local_fallback"]
    run_id: UUID
    proposal_id: UUID
    state_version: int
    expires_at: datetime
    first_breach_date: date | None
    max_shortfall_rp: int
    baseline: dict[str, Any]
    options: list[dict[str, Any]]
    notice: str


class DecisionIn(BaseModel):
    proposal_id: UUID
    proposal_version: StrictIntField
    expected_version: StrictIntField
    option_id: str | None = None
    decision: DecisionChoice


class DecisionOut(BaseModel):
    decision: DecisionChoice
    proposal_id: UUID
    proposal_status: str
    version: int
    actual_balance_rp: int
    saved_plan_id: UUID | None = None
    cap_rp: int | None = None
    target_date: date | None = None
    deferred_goals: list[str] = Field(default_factory=list)
    message: str


class AgentRunCreateIn(BaseModel):
    goal_text: str = Field(min_length=1, max_length=500)
    llm_consent: bool
    expected_version: StrictIntField
    parent_run_id: UUID | None = None
    user_constraint: str | None = Field(default=None, max_length=500)
    horizon_days: StrictIntField = 14
    purchase_amount_rp: StrictIntField | None = None
    purchase_date: date | None = None


class AgentRunStartOut(BaseModel):
    id: UUID
    run_id: UUID
    parent_run_id: UUID | None
    state_version: int
    mode: str
    status: str
    created_at: datetime


class ProposalOut(BaseModel):
    id: UUID
    run_id: UUID
    state_version: int
    status: str
    expires_at: datetime
    options: list[dict[str, Any]]


class AgentRunDetailOut(BaseModel):
    id: UUID
    run_id: UUID
    parent_run_id: UUID | None
    state_version: int
    goal_text: str
    user_constraint: str | None
    mode: str
    status: str
    trace_json: list[dict[str, Any]]
    chart_json: dict[str, Any]
    assistant_message: str
    latency_ms: int
    created_at: datetime
    proposal: ProposalOut | None = None
