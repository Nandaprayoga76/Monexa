"""Deterministic financial engine for Monexa.

Framework-agnostic pure Python module (zero Django or Gemini dependencies):
- Integer Rupiah arithmetic (matching PostgreSQL BIGINT).
- Business dates in YYYY-MM-DD (Asia/Jakarta, UTC+7, no DST); UTC timestamps.
- 3-scenario Digital Twin daily projection (conservative, scheduled, delayed).
- Up to 2^8 = 256 goal-deferral conflict resolver and adaptive ranker.
"""

from __future__ import annotations

import calendar
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from datetime import date, datetime, timedelta, timezone
from hashlib import sha256
from itertools import combinations
from typing import Literal

JAKARTA_TZ = timezone(timedelta(hours=7), name="Asia/Jakarta")

ALLOWED_HORIZONS: tuple[int, ...] = (14, 30, 60, 90)
MAX_FLEXIBLE_GOALS = 8
MAX_RETURNED_OPTIONS = 3
DELAYED_INCOME_DAYS = 7

TxType = Literal["income", "expense"]
EventKind = Literal["bill", "essential", "goal", "income_fixed", "income_uncertain"]
ScenarioName = Literal["conservative", "scheduled", "delayed"]
ActionType = Literal["keep", "cap", "delay_7", "delay_14"]

OBLIGATION_KINDS = frozenset({"bill", "essential", "goal"})
INCOME_KINDS = frozenset({"income_fixed", "income_uncertain"})
VALID_EVENT_KINDS = OBLIGATION_KINDS | INCOME_KINDS
SCENARIO_NAMES: tuple[ScenarioName, ...] = ("conservative", "scheduled", "delayed")
PURCHASE_ACTIONS: tuple[ActionType, ...] = ("keep", "cap", "delay_7", "delay_14")


def _require_int(value: int, field: str, *, min_value: int | None = None, max_value: int | None = None) -> int:
    # bool subclasses int in Python; reject it explicitly at the boundary.
    if isinstance(value, bool) or not isinstance(value, int):
        raise ValueError(f"{field} must be an integer Rupiah/number value, got {type(value).__name__}")
    if min_value is not None and value < min_value:
        raise ValueError(f"{field} must be >= {min_value}, got {value}")
    if max_value is not None and value > max_value:
        raise ValueError(f"{field} must be <= {max_value}, got {value}")
    return value


def today_jakarta() -> date:
    """Return the current business date in Asia/Jakarta (WIB)."""
    return datetime.now(JAKARTA_TZ).date()


def utc_now() -> datetime:
    """Return the current audit timestamp in UTC."""
    return datetime.now(timezone.utc)


def parse_date(value: str | date) -> date:
    """Parse a YYYY-MM-DD business date string (or pass through a date)."""
    if isinstance(value, datetime):
        return value.astimezone(JAKARTA_TZ).date() if value.tzinfo else value.date()
    if isinstance(value, date):
        return value
    return date.fromisoformat(value)


def _add_months(d: date, months: int) -> date:
    month_idx = d.month - 1 + months
    year = d.year + month_idx // 12
    month = month_idx % 12 + 1
    day = min(d.day, calendar.monthrange(year, month)[1])
    return date(year, month, day)


@dataclass(frozen=True)
class Transaction:
    """A realized cash transaction affecting actual balance."""

    tx_type: TxType
    amount_rp: int
    tx_date: date | None = None

    def __post_init__(self) -> None:
        if self.tx_type not in ("income", "expense"):
            raise ValueError(f"Invalid tx_type: {self.tx_type!r}")
        _require_int(self.amount_rp, "amount_rp", min_value=1)


@dataclass(frozen=True)
class AgendaEvent:
    """A scheduled future or overdue item; never alters actual balance."""

    id: str
    kind: EventKind
    amount_rp: int
    due_date: date
    priority: int = 3
    recurrence: str = "none"
    realized_tx_id: str | None = None

    def __post_init__(self) -> None:
        if self.kind not in VALID_EVENT_KINDS:
            raise ValueError(f"Invalid event kind: {self.kind!r}")
        _require_int(self.amount_rp, "amount_rp", min_value=1)
        _require_int(self.priority, "priority", min_value=1, max_value=5)
        if not isinstance(self.due_date, date) or isinstance(self.due_date, datetime):
            raise ValueError("due_date must be a datetime.date")


@dataclass(frozen=True)
class PurchaseCandidate:
    """A hypothetical purchase being evaluated by the Digital Twin."""

    amount_rp: int
    purchase_date: date

    def __post_init__(self) -> None:
        _require_int(self.amount_rp, "amount_rp", min_value=1)
        if not isinstance(self.purchase_date, date) or isinstance(self.purchase_date, datetime):
            raise ValueError("purchase_date must be a datetime.date")


@dataclass(frozen=True)
class DailyPoint:
    day: date
    day_index: int
    income_rp: int
    outflow_rp: int
    purchase_rp: int
    end_balance_rp: int
    below_reserve: bool

    def to_dict(self) -> dict[str, object]:
        return {
            "date": self.day.isoformat(),
            "day_index": self.day_index,
            "income_rp": self.income_rp,
            "outflow_rp": self.outflow_rp,
            "purchase_rp": self.purchase_rp,
            "end_balance_rp": self.end_balance_rp,
            "below_reserve": self.below_reserve,
        }


@dataclass(frozen=True)
class ScenarioProjection:
    scenario: ScenarioName
    points: tuple[DailyPoint, ...]
    min_balance_rp: int
    first_breach_date: date | None
    first_breach_balance_rp: int | None
    max_shortfall_rp: int

    @property
    def is_safe(self) -> bool:
        return self.first_breach_date is None

    def to_dict(self) -> dict[str, object]:
        return {
            "scenario": self.scenario,
            "is_safe": self.is_safe,
            "min_balance_rp": self.min_balance_rp,
            "first_breach_date": self.first_breach_date.isoformat() if self.first_breach_date else None,
            "first_breach_balance_rp": self.first_breach_balance_rp,
            "max_shortfall_rp": self.max_shortfall_rp,
            "points": [p.to_dict() for p in self.points],
        }


@dataclass(frozen=True)
class DigitalTwinResult:
    today: date
    horizon_days: int
    actual_balance_rp: int
    reserve_rp: int
    scenarios: dict[ScenarioName, ScenarioProjection]

    def to_dict(self) -> dict[str, object]:
        return {
            "today": self.today.isoformat(),
            "horizon_days": self.horizon_days,
            "actual_balance_rp": self.actual_balance_rp,
            "reserve_rp": self.reserve_rp,
            "scenarios": {k: v.to_dict() for k, v in self.scenarios.items()},
        }


@dataclass(frozen=True)
class ResolutionOption:
    option_id: str
    action_type: ActionType
    purchase_amount_rp: int
    purchase_date: date
    deferred_goal_ids: tuple[str, ...]
    score: float
    conservative_min_balance_rp: int
    scheduled_min_balance_rp: int
    delayed_min_balance_rp: int
    projection: DigitalTwinResult
    conditions: tuple[str, ...]
    summary: str

    def to_dict(self) -> dict[str, object]:
        return {
            "option_id": self.option_id,
            "action_type": self.action_type,
            "purchase_amount_rp": self.purchase_amount_rp,
            "purchase_date": self.purchase_date.isoformat(),
            "deferred_goal_ids": list(self.deferred_goal_ids),
            "score": round(self.score, 4),
            "conservative_min_balance_rp": self.conservative_min_balance_rp,
            "scheduled_min_balance_rp": self.scheduled_min_balance_rp,
            "delayed_min_balance_rp": self.delayed_min_balance_rp,
            "conditions": list(self.conditions),
            "summary": self.summary,
            "projection": self.projection.to_dict(),
        }


@dataclass(frozen=True)
class ResolutionResult:
    baseline: DigitalTwinResult
    options: tuple[ResolutionOption, ...]
    evaluated_combinations: int
    evaluated_candidates: int
    eligible_goal_ids: tuple[str, ...]
    first_breach_date: date | None
    max_shortfall_rp: int

    def to_dict(self) -> dict[str, object]:
        return {
            "baseline": self.baseline.to_dict(),
            "options": [o.to_dict() for o in self.options],
            "evaluated_combinations": self.evaluated_combinations,
            "evaluated_candidates": self.evaluated_candidates,
            "eligible_goal_ids": list(self.eligible_goal_ids),
            "first_breach_date": self.first_breach_date.isoformat() if self.first_breach_date else None,
            "max_shortfall_rp": self.max_shortfall_rp,
        }


def calculate_actual_balance(opening_rp: int, transactions: Iterable[Transaction]) -> int:
    """Compute realized cash balance: opening + realized incomes - realized expenses."""
    balance = _require_int(opening_rp, "opening_rp")
    for tx in transactions:
        if tx.tx_type == "income":
            balance += tx.amount_rp
        else:
            balance -= tx.amount_rp
    return balance


def _event_day_indices(
    event: AgendaEvent,
    today: date,
    horizon_days: int,
    scenario: ScenarioName,
    deferred_ids: frozenset[str],
) -> list[int]:
    """Return 0-based day indices within [0, horizon_days - 1] where event hits."""
    if event.realized_tx_id is not None:
        return []

    end_date = today + timedelta(days=horizon_days - 1)
    is_income = event.kind in INCOME_KINDS

    if event.kind == "goal" and event.id in deferred_ids:
        # Deferred flexible goals move to horizon + 1 (outside [today, end_date]).
        return []

    if event.kind == "income_uncertain":
        if scenario == "conservative":
            return []
        # Overdue unreceived income is never counted as cash.
        if event.due_date < today:
            return []
        base_shift = timedelta(days=DELAYED_INCOME_DAYS) if scenario == "delayed" else timedelta(0)
    else:
        base_shift = timedelta(0)

    recurrence = (event.recurrence or "none").lower()
    if recurrence == "none":
        effective = event.due_date + base_shift
        if is_income:
            if effective < today or effective > end_date:
                return []
            return [(effective - today).days]
        # Unpaid obligation: overdue carries forward onto day H exactly once.
        if effective < today:
            return [0]
        if effective <= end_date:
            return [(effective - today).days]
        return []

    # Recurring occurrences (weekly / monthly / daily).
    indices: list[int] = []
    if is_income:
        step = 0
        while True:
            occ = _occurrence_date(event.due_date, recurrence, step) + base_shift
            if occ > end_date:
                break
            if occ >= today:
                indices.append((occ - today).days)
            step += 1
        return indices

    # Recurring obligation: at most one overdue unpaid occurrence carried to day H,
    # plus each scheduled occurrence strictly within (today, end_date].
    has_overdue = False
    step = 0
    while True:
        occ = _occurrence_date(event.due_date, recurrence, step)
        if occ > end_date:
            break
        if occ < today:
            has_overdue = True
        else:
            indices.append((occ - today).days)
        step += 1
    if has_overdue:
        indices.insert(0, 0)
    return indices


def _occurrence_date(start: date, recurrence: str, step: int) -> date:
    if recurrence == "daily":
        return start + timedelta(days=step)
    if recurrence == "weekly":
        return start + timedelta(days=7 * step)
    if recurrence == "monthly":
        return _add_months(start, step)
    raise ValueError(f"Unsupported recurrence: {recurrence!r}")


def _build_scenario_buckets(
    events: tuple[AgendaEvent, ...],
    today: date,
    horizon_days: int,
    scenario: ScenarioName,
    deferred_ids: frozenset[str] = frozenset(),
) -> tuple[list[int], list[int]]:
    incomes = [0] * horizon_days
    outflows = [0] * horizon_days
    for ev in events:
        target = incomes if ev.kind in INCOME_KINDS else outflows
        for idx in _event_day_indices(ev, today, horizon_days, scenario, deferred_ids):
            target[idx] += ev.amount_rp
    return incomes, outflows


def _project_from_buckets(
    scenario: ScenarioName,
    today: date,
    horizon_days: int,
    actual_balance_rp: int,
    reserve_rp: int,
    incomes: list[int],
    outflows: list[int],
    purchase: PurchaseCandidate | None = None,
) -> ScenarioProjection:
    purchase_idx = -1
    purchase_amt = 0
    if purchase is not None:
        idx = (purchase.purchase_date - today).days
        if 0 <= idx < horizon_days:
            purchase_idx = idx
            purchase_amt = purchase.amount_rp

    balance = actual_balance_rp
    min_balance = balance
    first_breach_date: date | None = None
    first_breach_balance: int | None = None
    points: list[DailyPoint] = []

    for i in range(horizon_days):
        inc = incomes[i]
        out = outflows[i]
        buy = purchase_amt if i == purchase_idx else 0
        balance = balance + inc - out - buy
        below = balance < reserve_rp
        day = today + timedelta(days=i)
        if i == 0 or balance < min_balance:
            min_balance = balance
        if below and first_breach_date is None:
            first_breach_date = day
            first_breach_balance = balance
        points.append(
            DailyPoint(
                day=day,
                day_index=i,
                income_rp=inc,
                outflow_rp=out,
                purchase_rp=buy,
                end_balance_rp=balance,
                below_reserve=below,
            )
        )

    return ScenarioProjection(
        scenario=scenario,
        points=tuple(points),
        min_balance_rp=min_balance,
        first_breach_date=first_breach_date,
        first_breach_balance_rp=first_breach_balance,
        max_shortfall_rp=max(0, reserve_rp - min_balance),
    )


def project_digital_twin(
    *,
    actual_balance_rp: int,
    reserve_rp: int,
    events: Iterable[AgendaEvent],
    today: date,
    horizon_days: int = 14,
    purchase: PurchaseCandidate | None = None,
    deferred_goal_ids: Iterable[str] = (),
) -> DigitalTwinResult:
    """Project end-of-day balances across Conservative, Scheduled, and Delayed (+7d)."""
    actual_balance_rp = _require_int(actual_balance_rp, "actual_balance_rp")
    reserve_rp = _require_int(reserve_rp, "reserve_rp", min_value=0)
    horizon_days = _require_int(horizon_days, "horizon_days")
    if horizon_days not in ALLOWED_HORIZONS:
        raise ValueError(f"horizon_days must be one of {ALLOWED_HORIZONS}, got {horizon_days}")
    if purchase is not None and purchase.purchase_date < today:
        raise ValueError("purchase_date cannot be before today")

    event_tuple = tuple(events)
    deferred_set = frozenset(deferred_goal_ids)
    scenarios: dict[ScenarioName, ScenarioProjection] = {}
    for name in SCENARIO_NAMES:
        inc, out = _build_scenario_buckets(event_tuple, today, horizon_days, name, deferred_set)
        scenarios[name] = _project_from_buckets(
            name, today, horizon_days, actual_balance_rp, reserve_rp, inc, out, purchase
        )

    return DigitalTwinResult(
        today=today,
        horizon_days=horizon_days,
        actual_balance_rp=actual_balance_rp,
        reserve_rp=reserve_rp,
        scenarios=scenarios,
    )


def _min_balance_from_deltas(
    actual_balance_rp: int,
    incomes: list[int],
    outflows: list[int],
    purchase_idx: int,
    purchase_amt: int,
) -> int:
    balance = actual_balance_rp
    min_balance = balance
    for i in range(len(incomes)):
        balance += incomes[i] - outflows[i] - (purchase_amt if i == purchase_idx else 0)
        if i == 0 or balance < min_balance:
            min_balance = balance
    return min_balance


def _safe_headroom(
    actual_balance_rp: int,
    reserve_rp: int,
    incomes: list[int],
    outflows: list[int],
    purchase_idx: int,
) -> int:
    """Largest purchase amount at purchase_idx keeping conservative balance >= reserve_rp."""
    horizon_days = len(incomes)
    if purchase_idx < 0 or purchase_idx >= horizon_days:
        return -1

    balance = actual_balance_rp
    min_pre = balance
    min_post = None
    for i in range(horizon_days):
        balance += incomes[i] - outflows[i]
        if i < purchase_idx:
            if i == 0 or balance < min_pre:
                min_pre = balance
        else:
            if min_post is None or balance < min_post:
                min_post = balance

    # If days before the purchase already breach reserve, capping the purchase cannot save them.
    if purchase_idx > 0 and min_pre < reserve_rp:
        return -1
    assert min_post is not None
    return min_post - reserve_rp


def _make_option_id(action_type: ActionType, amount_rp: int, target_date: date, deferred_ids: tuple[str, ...]) -> str:
    payload = f"{action_type}|{amount_rp}|{target_date.isoformat()}|{','.join(deferred_ids)}"
    return sha256(payload.encode("utf-8")).hexdigest()[:16]


def _format_rp(amount_rp: int) -> str:
    sign = "-" if amount_rp < 0 else ""
    return f"{sign}Rp{abs(amount_rp):,}".replace(",", ".")


def _describe_option(
    action_type: ActionType,
    purchase_amount_rp: int,
    original_amount_rp: int,
    purchase_date: date,
    deferred_goals: list[AgendaEvent],
    horizon_end: date,
) -> tuple[str, tuple[str, ...]]:
    conditions: list[str] = []
    if action_type == "keep":
        summary = f"Keep purchase {_format_rp(purchase_amount_rp)} on {purchase_date.isoformat()}"
    elif action_type == "cap":
        summary = f"Cap purchase at {_format_rp(purchase_amount_rp)} on {purchase_date.isoformat()}"
        conditions.append(
            f"Reduces purchase by {_format_rp(original_amount_rp - purchase_amount_rp)} to preserve reserve."
        )
    elif action_type == "delay_7":
        summary = f"Delay purchase {_format_rp(purchase_amount_rp)} to {purchase_date.isoformat()} (+7 days)"
        if purchase_date > horizon_end:
            conditions.append(f"Moves purchase outside current horizon ending {horizon_end.isoformat()}.")
    else:
        summary = f"Delay purchase {_format_rp(purchase_amount_rp)} to {purchase_date.isoformat()} (+14 days)"
        if purchase_date > horizon_end:
            conditions.append(f"Moves purchase outside current horizon ending {horizon_end.isoformat()}.")

    if deferred_goals:
        total_deferred = sum(g.amount_rp for g in deferred_goals)
        summary += f" and defer {len(deferred_goals)} goal(s) ({_format_rp(total_deferred)})"
        conditions.append(
            f"Defers {len(deferred_goals)} flexible goal(s) past {horizon_end.isoformat()}."
        )
    return summary, tuple(conditions)


def resolve_conflicts(
    *,
    actual_balance_rp: int,
    reserve_rp: int,
    events: Iterable[AgendaEvent],
    today: date,
    purchase: PurchaseCandidate,
    horizon_days: int = 14,
    rejection_penalties: Mapping[str, float] | None = None,
    allowed_actions: Iterable[ActionType] | None = None,
    max_options: int = MAX_RETURNED_OPTIONS,
) -> ResolutionResult:
    """Search up to 2^8 goal-deferral combinations crossed with purchase actions.

    Only candidates that satisfy balance >= reserve_rp across every day of the
    Conservative scenario survive. Returns at most `max_options` (default 3)
    ranked options, or 0 options when no safe option exists.
    """
    baseline = project_digital_twin(
        actual_balance_rp=actual_balance_rp,
        reserve_rp=reserve_rp,
        events=events,
        today=today,
        horizon_days=horizon_days,
        purchase=purchase,
    )
    event_tuple = tuple(events)
    end_date = today + timedelta(days=horizon_days - 1)
    penalties = rejection_penalties or {}
    actions = tuple(a for a in PURCHASE_ACTIONS if allowed_actions is None or a in set(allowed_actions))
    for action in actions:
        if action not in PURCHASE_ACTIONS:
            raise ValueError(f"Invalid action_type: {action!r}")

    # Up to 8 non-recurring, unpaid flexible goals affecting the current horizon.
    eligible = [
        ev
        for ev in event_tuple
        if ev.kind == "goal"
        and ev.realized_tx_id is None
        and (ev.recurrence or "none").lower() == "none"
        and ev.due_date <= end_date
    ]
    # If more than 8 exist, pick the lowest-priority (most flexible) goals first.
    eligible.sort(key=lambda g: (g.priority, g.due_date, -g.amount_rp, g.id))
    eligible = eligible[:MAX_FLEXIBLE_GOALS]
    eligible_ids = tuple(g.id for g in eligible)

    # Precompute base scenario buckets (no goals deferred) and each eligible goal's day index.
    base_buckets: dict[ScenarioName, tuple[list[int], list[int]]] = {
        name: _build_scenario_buckets(event_tuple, today, horizon_days, name)
        for name in SCENARIO_NAMES
    }
    goal_idx = {g.id: (0 if g.due_date < today else (g.due_date - today).days) for g in eligible}

    purchase_base_idx = (purchase.purchase_date - today).days
    raw_survivors: list[tuple[float, int, int, str, ActionType, int, date, tuple[AgendaEvent, ...]]] = []
    seen_keys: set[tuple[ActionType, int, date, tuple[str, ...]]] = set()
    evaluated_combinations = 0
    evaluated_candidates = 0

    for subset_size in range(len(eligible) + 1):
        for deferred_goals in combinations(eligible, subset_size):
            evaluated_combinations += 1
            # Copy conservative outflows minus the deferred goals' contributions.
            cons_inc, cons_out = base_buckets["conservative"]
            if deferred_goals:
                cons_out = cons_out.copy()
                for g in deferred_goals:
                    cons_out[goal_idx[g.id]] -= g.amount_rp

            priority_cost = float(sum(g.priority for g in deferred_goals))
            defer_penalty = float(penalties.get("defer_goal", 0.0)) * 5.0 if deferred_goals else 0.0
            deferred_id_tuple = tuple(sorted(g.id for g in deferred_goals))

            for action in actions:
                if action == "keep":
                    cand_amt = purchase.amount_rp
                    cand_date = purchase.purchase_date
                    action_cost = 0.0
                elif action == "cap":
                    headroom = _safe_headroom(
                        actual_balance_rp, reserve_rp, cons_inc, cons_out, purchase_base_idx
                    )
                    if headroom <= 0 or headroom >= purchase.amount_rp:
                        continue
                    cand_amt = headroom
                    cand_date = purchase.purchase_date
                    reduction_ratio = (purchase.amount_rp - cand_amt) / purchase.amount_rp
                    action_cost = 0.5 + reduction_ratio * 2.0
                elif action == "delay_7":
                    cand_amt = purchase.amount_rp
                    cand_date = purchase.purchase_date + timedelta(days=7)
                    action_cost = 2.0 + (1.0 if cand_date > end_date else 0.0)
                else:  # delay_14
                    cand_amt = purchase.amount_rp
                    cand_date = purchase.purchase_date + timedelta(days=14)
                    action_cost = 3.5 + (1.0 if cand_date > end_date else 0.0)

                dedup_key = (action, cand_amt, cand_date, deferred_id_tuple)
                if dedup_key in seen_keys:
                    continue
                seen_keys.add(dedup_key)
                evaluated_candidates += 1

                cand_idx = (cand_date - today).days
                cons_min = _min_balance_from_deltas(
                    actual_balance_rp, cons_inc, cons_out, cand_idx, cand_amt
                )
                if cons_min < reserve_rp:
                    continue

                action_penalty = float(penalties.get(action, 0.0)) * 5.0
                score = priority_cost + action_cost + action_penalty + defer_penalty
                opt_id = _make_option_id(action, cand_amt, cand_date, deferred_id_tuple)
                raw_survivors.append(
                    (score, -cons_min, len(deferred_goals), opt_id, action, cand_amt, cand_date, deferred_goals)
                )

    raw_survivors.sort(key=lambda item: (item[0], item[1], item[2], item[3]))

    # Recompute full 3-scenario projections only for the winning top options.
    options: list[ResolutionOption] = []
    for score, _neg_min, _n_def, opt_id, action, cand_amt, cand_date, deferred_goals in raw_survivors[:max_options]:
        deferred_ids = tuple(sorted(g.id for g in deferred_goals))
        cand_purchase = PurchaseCandidate(amount_rp=cand_amt, purchase_date=cand_date)
        proj = project_digital_twin(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=reserve_rp,
            events=event_tuple,
            today=today,
            horizon_days=horizon_days,
            purchase=cand_purchase,
            deferred_goal_ids=deferred_ids,
        )
        summary, conditions = _describe_option(
            action, cand_amt, purchase.amount_rp, cand_date, list(deferred_goals), end_date
        )
        options.append(
            ResolutionOption(
                option_id=opt_id,
                action_type=action,
                purchase_amount_rp=cand_amt,
                purchase_date=cand_date,
                deferred_goal_ids=deferred_ids,
                score=score,
                conservative_min_balance_rp=proj.scenarios["conservative"].min_balance_rp,
                scheduled_min_balance_rp=proj.scenarios["scheduled"].min_balance_rp,
                delayed_min_balance_rp=proj.scenarios["delayed"].min_balance_rp,
                projection=proj,
                conditions=conditions,
                summary=summary,
            )
        )

    cons_baseline = baseline.scenarios["conservative"]
    return ResolutionResult(
        baseline=baseline,
        options=tuple(options),
        evaluated_combinations=evaluated_combinations,
        evaluated_candidates=evaluated_candidates,
        eligible_goal_ids=eligible_ids,
        first_breach_date=cons_baseline.first_breach_date,
        max_shortfall_rp=cons_baseline.max_shortfall_rp,
    )
