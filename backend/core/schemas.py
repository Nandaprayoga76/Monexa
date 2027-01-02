"""Skema Pydantic untuk kontrak request/response REST API v2.0 dan validasi integer ketat."""

from __future__ import annotations

from datetime import date, datetime
from typing import Annotated, Any, Literal
from uuid import UUID

from pydantic import AfterValidator, BaseModel, BeforeValidator, Field, field_validator

BIGINT_MIN = -(1 << 63)
BIGINT_MAX = (1 << 63) - 1
MAX_CATEGORY_CHARS = 64
MAX_TITLE_CHARS = 200
MAX_NOTE_CHARS = 1000
MAX_CONSTRAINT_CHARS = 500
MAX_DISPLAY_NAME_CHARS = 150
MAX_ICON_CHARS = 32
MAX_TIME_CHARS = 8

TxType = Literal["income", "expense"]
EventKind = Literal["bill", "essential", "income_fixed", "income_uncertain"]
GoalIcon = Literal["camera", "target", "plane", "laptop", "shield", "bag"]
RepeatPreset = Literal["none", "daily", "weekdays", "weekly", "biweekly", "monthly", "yearly", "custom"]
RepeatFreq = Literal["daily", "weekly", "monthly", "yearly"]
RepeatEndType = Literal["never", "until", "count"]
MutateOperation = Literal[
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
]
DecisionChoice = Literal["approve", "reject"]
ProposalType = Literal["plan", "mutation_draft"]
ActiveTabName = Literal["dashboard", "notes", "goals", "academy", "calendar", "profile"]
FocusedEntityType = Literal["transaction", "agenda_event", "goal"]
BehaviorPeriodDays = Literal[7, 14, 30]


def _reject_bool_int(value: Any) -> Any:
    # bool merupakan subclass int di Python sehingga wajib ditolak secara eksplisit.
    if isinstance(value, bool):
        raise ValueError("Boolean value is not allowed for integer fields.")
    if isinstance(value, float):
        raise ValueError("Floating-point value is not allowed for integer Rupiah fields.")
    if isinstance(value, int) and not (BIGINT_MIN <= value <= BIGINT_MAX):
        raise ValueError("Integer value exceeds PostgreSQL BIGINT bounds.")
    return value


def _check_bigint_bounds(value: int) -> int:
    # Batas BIGINT diperiksa setelah koersi Pydantic agar string angka > BIGINT ikut tertolak 422.
    if not (BIGINT_MIN <= value <= BIGINT_MAX):
        raise ValueError("Integer value exceeds PostgreSQL BIGINT bounds.")
    return value


StrictIntField = Annotated[int, BeforeValidator(_reject_bool_int), AfterValidator(_check_bigint_bounds)]


class RepeatRuleSchema(BaseModel):
    preset: RepeatPreset = "none"
    freq: RepeatFreq = "weekly"
    interval: StrictIntField = Field(default=1, ge=1, le=99)
    by_day: list[StrictIntField] = Field(default_factory=list)
    end_type: RepeatEndType = "never"
    until: date | None = None
    count: StrictIntField | None = None

    @field_validator("by_day")
    @classmethod
    def _validate_by_day(cls, values: list[int]) -> list[int]:
        for day in values:
            if not (0 <= day <= 6):
                raise ValueError("by_day elements must be between 0 (Sun) and 6 (Sat).")
        return values

    @field_validator("count")
    @classmethod
    def _validate_count(cls, value: int | None) -> int | None:
        if value is not None and not (1 <= value <= 365):
            raise ValueError("count must be between 1 and 365.")
        return value


class UserOut(BaseModel):
    id: UUID
    username: str
    display_name: str = ""
    is_demo: bool


class PreferencesOut(BaseModel):
    use_history: bool
    behavior_period_days: int
    ai_consent_granted: bool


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
    title: str
    amount_rp: int
    category: str
    tx_date: date
    tx_time: str
    note: str
    goal_id: UUID | None = None
    dedup_hash: str
    created_at: datetime


class AgendaEventOut(BaseModel):
    id: UUID
    kind: EventKind
    title: str
    amount_rp: int
    due_date: date
    priority: int
    repeat_rule: dict[str, Any]
    realized_dates: list[str]
    created_at: datetime


class SavingsGoalOut(BaseModel):
    id: UUID
    title: str
    target_rp: int
    saved_rp: int
    due_date: date
    priority: int
    icon: str
    deferred_until: date | None
    created_at: datetime
    updated_at: datetime


class SavedPlanOut(BaseModel):
    id: UUID
    proposal_id: UUID
    option_id: str
    action_type: str
    cap_rp: int | None
    target_date: date
    deferred_goals_json: list[str]
    is_active: bool = True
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
    user: UserOut
    preferences: PreferencesOut
    opening_rp: int
    actual_balance_rp: int
    reserve_rp: int
    safe_to_spend_rp: int
    active_cap_rp: int | None = None
    watchdog_alert: WatchdogAlertOut | None
    transactions: list[TransactionOut]
    agenda_events: list[AgendaEventOut]
    savings_goals: list[SavingsGoalOut]
    saved_plans: list[SavedPlanOut]
    baseline_projection: dict[str, Any]
    active_thread_id: UUID | None = None
    pending_run_id: UUID | None


class DemoResetOut(StateOut):
    message: str


class MutateIn(BaseModel):
    operation: MutateOperation
    expected_version: StrictIntField
    # Kolom opsional untuk operasi transaksi.
    tx_type: TxType | None = None
    title: str | None = Field(default=None, max_length=MAX_TITLE_CHARS)
    amount_rp: StrictIntField | None = None
    category: str | None = Field(default=None, max_length=MAX_CATEGORY_CHARS)
    tx_date: date | None = None
    tx_time: str | None = Field(default=None, max_length=MAX_TIME_CHARS)
    note: str | None = Field(default=None, max_length=MAX_NOTE_CHARS)
    transaction_id: UUID | None = None
    # Kolom opsional untuk update_profile.
    display_name: str | None = Field(default=None, max_length=MAX_DISPLAY_NAME_CHARS)
    opening_rp: StrictIntField | None = None
    target_actual_balance_rp: StrictIntField | None = None
    reserve_rp: StrictIntField | None = None
    use_history: bool | None = None
    behavior_period_days: StrictIntField | None = None
    ai_consent_granted: bool | None = None
    # Kolom opsional untuk operasi agenda & realisasi per tanggal kejadian.
    agenda_event_id: UUID | None = None
    kind: EventKind | None = None
    due_date: date | None = None
    priority: StrictIntField | None = None
    repeat_rule: RepeatRuleSchema | None = None
    occurrence_date: date | None = None
    # Kolom opsional untuk operasi target tabungan.
    goal_id: UUID | None = None
    target_rp: StrictIntField | None = None
    saved_rp: StrictIntField | None = None
    icon: str | None = Field(default=None, max_length=MAX_ICON_CHARS)
    deferred_until: date | None = None


class MutateOut(BaseModel):
    operation: MutateOperation
    version: int
    actual_balance_rp: int
    opening_rp: int
    reserve_rp: int
    safe_to_spend_rp: int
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
    proposal_type: ProposalType = "plan"
    proposal_status: str
    version: int
    actual_balance_rp: int
    safe_to_spend_rp: int
    saved_plan_id: UUID | None = None
    cap_rp: int | None = None
    target_date: date | None = None
    deferred_goals: list[str] = Field(default_factory=list)
    applied_operations_count: int = 0
    message: str


class UiContextIn(BaseModel):
    active_tab: ActiveTabName | None = None
    selected_date: date | None = None
    focused_entity_type: FocusedEntityType | None = None
    focused_entity_id: UUID | None = None


class AgentRunCreateIn(BaseModel):
    goal_text: str = Field(min_length=1, max_length=500)
    expected_version: StrictIntField
    llm_consent: bool = False
    grant_session_consent: bool = False
    thread_id: UUID | None = None
    parent_run_id: UUID | None = None
    user_constraint: str | None = Field(default=None, max_length=500)
    horizon_days: StrictIntField = 14
    purchase_amount_rp: StrictIntField | None = None
    purchase_date: date | None = None
    ui_context: UiContextIn | None = None


class AgentRunStartOut(BaseModel):
    id: UUID
    run_id: UUID
    thread_id: UUID | None = None
    parent_run_id: UUID | None
    state_version: int
    mode: str
    status: str
    created_at: datetime


class ProposalOut(BaseModel):
    id: UUID
    run_id: UUID
    state_version: int
    proposal_type: ProposalType = "plan"
    status: str
    expires_at: datetime
    options: list[dict[str, Any]]
    draft_payload: dict[str, Any] | None = None


class AgentRunDetailOut(BaseModel):
    id: UUID
    run_id: UUID
    thread_id: UUID | None = None
    parent_run_id: UUID | None
    state_version: int
    goal_text: str
    user_constraint: str | None
    ui_context: dict[str, Any] = Field(default_factory=dict)
    mode: str
    status: str
    trace_json: list[dict[str, Any]]
    chart_json: dict[str, Any]
    assistant_message: str
    latency_ms: int
    created_at: datetime
    proposal: ProposalOut | None = None


class AgentThreadOut(BaseModel):
    id: UUID
    title: str
    is_active: bool
    created_at: datetime
    updated_at: datetime
    runs: list[AgentRunDetailOut] = Field(default_factory=list)
