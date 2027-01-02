"""Mesin keuangan deterministik (pure Python, tanpa dependensi Django atau SDK LLM).

Cakupan utama:
- Aritmetika Rupiah berbasis bilangan bulat (selaras dengan PostgreSQL BIGINT).
- Tanggal bisnis dalam format YYYY-MM-DD (Asia/Jakarta, UTC+7, tanpa DST) dan cap waktu UTC.
- Ekspansi aturan perulangan agenda bergaya kalender (RepeatRule).
- Proyeksi harian Digital Twin 3 skenario (conservative, scheduled, delayed) & target tabungan.
- Penyelesai konflik penundaan target hingga 2^8 = 256 kombinasi beserta opsi wait dan recovery.
- Evaluasi kelayakan target tabungan berbasis kebiasaan transaksi (7/14/30 hari).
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

REPEAT_PRESETS: tuple[str, ...] = (
    "none",
    "daily",
    "weekdays",
    "weekly",
    "biweekly",
    "monthly",
    "yearly",
    "custom",
)
REPEAT_FREQS: tuple[str, ...] = ("daily", "weekly", "monthly", "yearly")
REPEAT_END_TYPES: tuple[str, ...] = ("never", "until", "count")
MAX_EXPANSION_STEPS = 500

TxType = Literal["income", "expense"]
EventKind = Literal["bill", "essential", "goal", "income_fixed", "income_uncertain"]
ScenarioName = Literal["conservative", "scheduled", "delayed"]
ActionType = Literal["keep", "cap", "delay_7", "delay_14", "wait"]

OBLIGATION_KINDS = frozenset({"bill", "essential", "goal"})
INCOME_KINDS = frozenset({"income_fixed", "income_uncertain"})
VALID_EVENT_KINDS = OBLIGATION_KINDS | INCOME_KINDS
SCENARIO_NAMES: tuple[ScenarioName, ...] = ("conservative", "scheduled", "delayed")
PURCHASE_ACTIONS: tuple[ActionType, ...] = ("keep", "cap", "delay_7", "delay_14", "wait")

FEASIBILITY_LOOKBACK_DAYS: tuple[int, ...] = (7, 14, 30)
FEASIBILITY_VERDICTS: tuple[str, ...] = (
    "achieved",
    "insufficient_data",
    "feasible",
    "tight",
    "impossible_at_current_habit",
)
FIXED_OR_SAVINGS_CATEGORIES = frozenset({
    "tagihan",
    "bill",
    "bills",
    "essential",
    "tabungan",
    "savings",
    "sewa",
    "rent",
    "debt",
    "cicilan",
})
DISCRETIONARY_EXCLUDED_CATEGORIES = FIXED_OR_SAVINGS_CATEGORIES


def _require_int(
    value: object,
    field: str,
    *,
    min_value: int | None = None,
    max_value: int | None = None,
) -> int:
    # bool adalah subclass int di Python; tolak secara eksplisit di batas validasi.
    if isinstance(value, bool) or not isinstance(value, int):
        raise ValueError(f"{field} must be an integer Rupiah/number value, got {type(value).__name__}")
    if min_value is not None and value < min_value:
        raise ValueError(f"{field} must be >= {min_value}, got {value}")
    if max_value is not None and value > max_value:
        raise ValueError(f"{field} must be <= {max_value}, got {value}")
    return value


def today_jakarta() -> date:
    return datetime.now(JAKARTA_TZ).date()


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


def parse_date(value: str | date) -> date:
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


def _day_of_week_sun0(d: date) -> int:
    # Selaras dengan JS getUTCDay(): 0=Min .. 6=Sab.
    return (d.weekday() + 1) % 7


@dataclass(frozen=True)
class RepeatRule:
    """Aturan perulangan agenda bergaya kalender (0=Min .. 6=Sab)."""

    preset: str = "none"
    freq: str = "weekly"
    interval: int = 1
    by_day: tuple[int, ...] = ()
    end_type: str = "never"
    until: date | None = None
    count: int | None = None

    def __post_init__(self) -> None:
        if self.preset not in REPEAT_PRESETS:
            raise ValueError(f"Invalid repeat preset: {self.preset!r}")
        if self.freq not in REPEAT_FREQS:
            raise ValueError(f"Invalid repeat freq: {self.freq!r}")
        _require_int(self.interval, "interval", min_value=1, max_value=99)

        if isinstance(self.by_day, (str, bytes)):
            raise ValueError("by_day must be an iterable of integers 0..6")
        validated_days = tuple(
            sorted({_require_int(d, "by_day", min_value=0, max_value=6) for d in self.by_day})
        )
        object.__setattr__(self, "by_day", validated_days)

        if self.end_type not in REPEAT_END_TYPES:
            raise ValueError(f"Invalid repeat end_type: {self.end_type!r}")
        if self.until is not None and (
            not isinstance(self.until, date) or isinstance(self.until, datetime)
        ):
            raise ValueError("until must be a datetime.date or None")
        if self.end_type == "until" and self.until is None:
            raise ValueError("until is required when end_type is 'until'")
        if self.end_type == "count":
            _require_int(self.count, "count", min_value=1, max_value=365)
        elif self.count is not None:
            _require_int(self.count, "count", min_value=1, max_value=365)

    def to_dict(self) -> dict[str, object]:
        return {
            "preset": self.preset,
            "freq": self.freq,
            "interval": self.interval,
            "by_day": list(self.by_day),
            "end_type": self.end_type,
            "until": self.until.isoformat() if self.until is not None else None,
            "count": self.count,
        }

    @classmethod
    def from_dict(
        cls,
        raw: Mapping[str, object] | None,
        fallback_recurrence: str = "none",
    ) -> RepeatRule:
        if not raw:
            return parse_repeat_rule(fallback_recurrence)

        raw_preset = raw.get("preset", fallback_recurrence or "none")
        preset = str(raw_preset).strip().lower() if raw_preset is not None else "none"
        raw_freq = raw.get("freq", "weekly")
        freq = str(raw_freq).strip().lower() if raw_freq is not None else "weekly"
        interval = raw.get("interval", 1)
        raw_by_day = raw.get("by_day", ())
        if raw_by_day is None:
            by_day: tuple[int, ...] = ()
        elif isinstance(raw_by_day, (str, bytes)):
            raise ValueError("by_day must be an iterable of integers 0..6")
        else:
            by_day = tuple(raw_by_day)  # type: ignore[arg-type]

        raw_end_type = raw.get("end_type", "never")
        end_type = str(raw_end_type).strip().lower() if raw_end_type is not None else "never"

        raw_until = raw.get("until")
        if raw_until is None or raw_until == "":
            until: date | None = None
        elif isinstance(raw_until, datetime):
            raise ValueError("until must be an ISO date string or datetime.date")
        elif isinstance(raw_until, date):
            until = raw_until
        elif isinstance(raw_until, str):
            until = parse_date(raw_until)
        else:
            raise ValueError(f"Invalid until value: {raw_until!r}")

        raw_count = raw.get("count")
        count = raw_count if raw_count is not None else None

        return cls(
            preset=preset,
            freq=freq,
            interval=interval,  # type: ignore[arg-type]
            by_day=by_day,
            end_type=end_type,
            until=until,
            count=count,  # type: ignore[arg-type]
        )


def parse_repeat_rule(raw: RepeatRule | Mapping[str, object] | str | None) -> RepeatRule:
    """Konversi representasi dict/string/RepeatRule ke RepeatRule tervalidasi."""
    if isinstance(raw, RepeatRule):
        return raw
    if raw is None:
        return RepeatRule()
    if isinstance(raw, Mapping):
        return RepeatRule.from_dict(raw)
    if isinstance(raw, str):
        norm = raw.strip().lower() or "none"
        if norm not in REPEAT_PRESETS:
            raise ValueError(f"Unsupported recurrence: {raw!r}")
        return RepeatRule(preset=norm)
    raise ValueError(f"Unsupported repeat rule type: {type(raw).__name__}")


@dataclass(frozen=True)
class Transaction:
    """Transaksi kas yang sudah terealisasi dan memengaruhi saldo aktual."""

    tx_type: TxType
    amount_rp: int
    tx_date: date | None = None
    category: str = "general"

    def __post_init__(self) -> None:
        if self.tx_type not in ("income", "expense"):
            raise ValueError(f"Invalid tx_type: {self.tx_type!r}")
        _require_int(self.amount_rp, "amount_rp", min_value=1)


@dataclass(frozen=True)
class AgendaEvent:
    """Agenda masa depan atau tertunggak; tidak pernah mengubah saldo aktual."""

    id: str
    kind: EventKind
    amount_rp: int
    due_date: date
    priority: int = 3
    recurrence: str = "none"
    realized_tx_id: str | None = None
    repeat_rule: RepeatRule | Mapping[str, object] | None = None
    realized_dates: tuple[date, ...] = ()

    def __post_init__(self) -> None:
        if self.kind not in VALID_EVENT_KINDS:
            raise ValueError(f"Invalid event kind: {self.kind!r}")
        _require_int(self.amount_rp, "amount_rp", min_value=1)
        _require_int(self.priority, "priority", min_value=1, max_value=5)
        if not isinstance(self.due_date, date) or isinstance(self.due_date, datetime):
            raise ValueError("due_date must be a datetime.date")
        if self.repeat_rule is not None and not isinstance(self.repeat_rule, RepeatRule):
            object.__setattr__(self, "repeat_rule", parse_repeat_rule(self.repeat_rule))
        if self.realized_dates:
            normalized = tuple(
                parse_date(d) if isinstance(d, str) else d for d in self.realized_dates
            )
            object.__setattr__(self, "realized_dates", normalized)


@dataclass(frozen=True)
class AgendaOccurrence:
    """Satu kejadian hasil ekspansi aturan perulangan agenda."""

    event_id: str
    due_date: date
    realized: bool


@dataclass(frozen=True)
class SavingsGoal:
    """Target tabungan kumulatif; hanya sisa target belum terdanai yang masuk proyeksi."""

    id: str
    target_rp: int
    saved_rp: int = 0
    due_date: date | None = None
    priority: int = 3
    deferred_until: date | None = None
    title: str = ""

    def __post_init__(self) -> None:
        _require_int(self.target_rp, "target_rp", min_value=1)
        _require_int(self.saved_rp, "saved_rp", min_value=0, max_value=self.target_rp)
        _require_int(self.priority, "priority", min_value=1, max_value=5)
        if self.due_date is None or not isinstance(self.due_date, date) or isinstance(self.due_date, datetime):
            raise ValueError("due_date must be a datetime.date")
        if self.deferred_until is not None and (
            not isinstance(self.deferred_until, date) or isinstance(self.deferred_until, datetime)
        ):
            raise ValueError("deferred_until must be a datetime.date or None")

    @property
    def remaining_rp(self) -> int:
        return max(0, self.target_rp - self.saved_rp)


@dataclass(frozen=True)
class PurchaseCandidate:
    """Kandidat pembelian hipotetis yang dievaluasi oleh Digital Twin."""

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


@dataclass(frozen=True)
class GoalFeasibilityItem:
    goal_id: str
    title: str
    target_rp: int
    saved_rp: int
    remaining_rp: int
    due_date: date
    days_left: int
    required_daily_rp: int
    avg_daily_net_surplus_rp: int
    daily_gap_rp: int
    weekly_gap_rp: int
    verdict: str
    projected_completion_date: date | None
    top_cut_category: str | None
    suggested_weekly_cut_rp: int

    def to_dict(self) -> dict[str, object]:
        return {
            "goal_id": self.goal_id,
            "title": self.title,
            "target_rp": self.target_rp,
            "saved_rp": self.saved_rp,
            "remaining_rp": self.remaining_rp,
            "due_date": self.due_date.isoformat(),
            "days_left": self.days_left,
            "required_daily_rp": self.required_daily_rp,
            "avg_daily_net_surplus_rp": self.avg_daily_net_surplus_rp,
            "daily_gap_rp": self.daily_gap_rp,
            "weekly_gap_rp": self.weekly_gap_rp,
            "verdict": self.verdict,
            "projected_completion_date": (
                self.projected_completion_date.isoformat()
                if self.projected_completion_date is not None
                else None
            ),
            "top_cut_category": self.top_cut_category,
            "suggested_weekly_cut_rp": self.suggested_weekly_cut_rp,
        }


@dataclass(frozen=True)
class GoalFeasibilitySummary:
    today: date
    lookback_days: int
    realized_income_rp: int
    realized_expense_rp: int
    avg_daily_income_rp: int
    avg_daily_expense_rp: int
    avg_daily_net_surplus_rp: int
    recurring_obligation_30d_rp: int
    top_discretionary_categories: tuple[dict[str, object], ...]
    items: tuple[GoalFeasibilityItem, ...]

    def to_dict(self) -> dict[str, object]:
        return {
            "today": self.today.isoformat(),
            "lookback_days": self.lookback_days,
            "realized_income_rp": self.realized_income_rp,
            "realized_expense_rp": self.realized_expense_rp,
            "avg_daily_income_rp": self.avg_daily_income_rp,
            "avg_daily_expense_rp": self.avg_daily_expense_rp,
            "avg_daily_net_surplus_rp": self.avg_daily_net_surplus_rp,
            "recurring_obligation_30d_rp": self.recurring_obligation_30d_rp,
            "top_discretionary_categories": [dict(c) for c in self.top_discretionary_categories],
            "items": [item.to_dict() for item in self.items],
        }


@dataclass(frozen=True)
class _DeferrableGoal:
    id: str
    amount_rp: int
    due_date: date
    priority: int
    is_savings_goal: bool


def calculate_actual_balance(
    opening_rp: int,
    transactions: Iterable[Transaction],
    as_of: date | None = None,
) -> int:
    """Hitung saldo kas terealisasi: opening + pemasukan terealisasi - pengeluaran terealisasi."""
    balance = _require_int(opening_rp, "opening_rp")
    for tx in transactions:
        if as_of is not None and tx.tx_date is not None and tx.tx_date > as_of:
            continue
        if tx.tx_type == "income":
            balance += tx.amount_rp
        else:
            balance -= tx.amount_rp
    return balance


def _event_rule(event: AgendaEvent) -> RepeatRule:
    if isinstance(event.repeat_rule, RepeatRule):
        return event.repeat_rule
    if event.repeat_rule is not None:
        return parse_repeat_rule(event.repeat_rule)
    return parse_repeat_rule(event.recurrence)


def _next_weekday(d: date) -> date:
    dow = _day_of_week_sun0(d)
    if dow == 5:  # Jumat -> Senin
        return d + timedelta(days=3)
    if dow == 6:  # Sabtu -> Senin
        return d + timedelta(days=2)
    return d + timedelta(days=1)


def _first_weekday_on_or_after(d: date) -> date:
    dow = _day_of_week_sun0(d)
    if dow == 6:  # Sabtu -> Senin
        return d + timedelta(days=2)
    if dow == 0:  # Minggu -> Senin
        return d + timedelta(days=1)
    return d


def _iter_rule_dates(start: date, rule: RepeatRule, limit_date: date) -> list[date]:
    """Hasilkan tanggal kejadian terurut mulai dari `start` hingga `limit_date`."""
    if rule.end_type == "until" and rule.until is not None:
        effective_limit = min(limit_date, rule.until)
    else:
        effective_limit = limit_date

    if effective_limit < start:
        return []

    max_count = rule.count if rule.end_type == "count" else None
    results: list[date] = []

    if rule.preset == "none":
        return [start]

    if rule.preset == "weekdays":
        current = _first_weekday_on_or_after(start)
        steps = 0
        while current <= effective_limit and steps < MAX_EXPANSION_STEPS:
            results.append(current)
            if max_count is not None and len(results) >= max_count:
                break
            current = _next_weekday(current)
            steps += 1
        return results

    if rule.preset == "custom" and rule.freq == "weekly" and rule.by_day:
        week_start = start - timedelta(days=_day_of_week_sun0(start))
        steps = 0
        week_idx = 0
        while steps < MAX_EXPANSION_STEPS:
            current_week = week_start + timedelta(days=7 * rule.interval * week_idx)
            if current_week > effective_limit:
                break
            for dow in rule.by_day:
                occ = current_week + timedelta(days=dow)
                if occ < start:
                    continue
                if occ > effective_limit:
                    return results
                results.append(occ)
                steps += 1
                if max_count is not None and len(results) >= max_count:
                    return results
                if steps >= MAX_EXPANSION_STEPS:
                    return results
            week_idx += 1
        return results

    for step in range(MAX_EXPANSION_STEPS):
        if rule.preset == "daily":
            occ = start + timedelta(days=step)
        elif rule.preset == "weekly":
            occ = start + timedelta(days=7 * step)
        elif rule.preset == "biweekly":
            occ = start + timedelta(days=14 * step)
        elif rule.preset == "monthly":
            occ = _add_months(start, step)
        elif rule.preset == "yearly":
            occ = _add_months(start, 12 * step)
        elif rule.preset == "custom":
            if rule.freq == "daily":
                occ = start + timedelta(days=rule.interval * step)
            elif rule.freq == "weekly":
                occ = start + timedelta(days=7 * rule.interval * step)
            elif rule.freq == "monthly":
                occ = _add_months(start, rule.interval * step)
            else:  # yearly
                occ = _add_months(start, 12 * rule.interval * step)
        else:
            raise ValueError(f"Unsupported repeat preset: {rule.preset!r}")

        if occ > effective_limit:
            break
        results.append(occ)
        if max_count is not None and len(results) >= max_count:
            break
    return results


def _is_high_freq_rule(rule: RepeatRule) -> bool:
    """Aturan berfrekuensi tinggi (harian/mingguan) dibatasi 1 tunggakan agar proyeksi tidak meledak."""
    if rule.preset in ("daily", "weekdays", "weekly", "biweekly"):
        return True
    if rule.preset == "custom" and rule.freq in ("daily", "weekly"):
        return True
    return False


def _prev_weekday(d: date) -> date:
    dow = _day_of_week_sun0(d)
    if dow == 1:  # Senin -> Jumat
        return d - timedelta(days=3)
    if dow == 0:  # Minggu -> Jumat
        return d - timedelta(days=2)
    return d - timedelta(days=1)


def _last_weekday_on_or_before(d: date) -> date:
    dow = _day_of_week_sun0(d)
    if dow == 0:  # Minggu -> Jumat
        return d - timedelta(days=2)
    if dow == 6:  # Sabtu -> Jumat
        return d - timedelta(days=1)
    return d


def _first_occurrence_on_or_after(start: date, rule: RepeatRule, target: date) -> date | None:
    """Lompat O(1) ke kemunculan pertama >= max(start, target) untuk aturan tanpa batas count."""
    if target <= start:
        return _first_weekday_on_or_after(start) if rule.preset == "weekdays" else start

    if rule.preset == "none":
        return None

    if rule.preset == "weekdays":
        return _first_weekday_on_or_after(target)

    if rule.preset == "daily" or (rule.preset == "custom" and rule.freq == "daily"):
        step_days = 1 if rule.preset == "daily" else rule.interval
        delta = (target - start).days
        steps = (delta + step_days - 1) // step_days
        return start + timedelta(days=steps * step_days)

    if rule.preset in ("weekly", "biweekly") or (
        rule.preset == "custom" and rule.freq == "weekly" and not rule.by_day
    ):
        step_days = 7 if rule.preset == "weekly" else (14 if rule.preset == "biweekly" else 7 * rule.interval)
        delta = (target - start).days
        steps = (delta + step_days - 1) // step_days
        return start + timedelta(days=steps * step_days)

    if rule.preset == "custom" and rule.freq == "weekly" and rule.by_day:
        start_week = start - timedelta(days=_day_of_week_sun0(start))
        target_week = target - timedelta(days=_day_of_week_sun0(target))
        weeks_delta = (target_week - start_week).days // 7
        week_idx = max(0, weeks_delta // rule.interval)
        for _ in range(2):
            current_week = start_week + timedelta(days=7 * rule.interval * week_idx)
            for dow in rule.by_day:
                occ = current_week + timedelta(days=dow)
                if occ >= start and occ >= target:
                    return occ
            week_idx += 1
        return None

    if rule.preset == "monthly" or (rule.preset == "custom" and rule.freq == "monthly"):
        month_step = 1 if rule.preset == "monthly" else rule.interval
        months_diff = (target.year - start.year) * 12 + (target.month - start.month)
        k = max(0, (months_diff + month_step - 1) // month_step)
        while True:
            occ = _add_months(start, month_step * k)
            if occ >= target:
                return occ
            k += 1

    if rule.preset == "yearly" or (rule.preset == "custom" and rule.freq == "yearly"):
        year_step = 1 if rule.preset == "yearly" else rule.interval
        years_diff = target.year - start.year
        k = max(0, (years_diff + year_step - 1) // year_step)
        while True:
            occ = _add_months(start, 12 * year_step * k)
            if occ >= target:
                return occ
            k += 1

    raise ValueError(f"Unsupported repeat preset: {rule.preset!r}")


def _iter_rule_dates_in_range(
    start: date,
    rule: RepeatRule,
    range_start: date,
    range_end: date,
) -> list[date]:
    """Hasilkan tanggal kejadian terurut di dalam [range_start, range_end] dengan lompatan O(1)."""
    if rule.end_type == "until" and rule.until is not None:
        effective_limit = min(range_end, rule.until)
    else:
        effective_limit = range_end

    if effective_limit < start or effective_limit < range_start:
        return []

    if rule.preset == "none":
        return [start] if range_start <= start <= effective_limit else []

    effective_start = max(start, range_start)
    if rule.end_type == "count":
        all_dates = _iter_rule_dates(start, rule, effective_limit)
        return [occ for occ in all_dates if effective_start <= occ <= effective_limit]

    results: list[date] = []
    if rule.preset == "weekdays":
        current = _first_weekday_on_or_after(effective_start)
        steps = 0
        while current <= effective_limit and steps < MAX_EXPANSION_STEPS:
            results.append(current)
            current = _next_weekday(current)
            steps += 1
        return results

    if rule.preset == "custom" and rule.freq == "weekly" and rule.by_day:
        start_week = start - timedelta(days=_day_of_week_sun0(start))
        first = _first_occurrence_on_or_after(start, rule, effective_start)
        if first is None or first > effective_limit:
            return []
        first_week = first - timedelta(days=_day_of_week_sun0(first))
        week_idx = max(0, ((first_week - start_week).days // 7) // rule.interval)
        steps = 0
        while steps < MAX_EXPANSION_STEPS:
            current_week = start_week + timedelta(days=7 * rule.interval * week_idx)
            if current_week > effective_limit:
                break
            for dow in rule.by_day:
                occ = current_week + timedelta(days=dow)
                if occ < effective_start:
                    continue
                if occ > effective_limit:
                    return results
                results.append(occ)
                steps += 1
                if steps >= MAX_EXPANSION_STEPS:
                    return results
            week_idx += 1
        return results

    first = _first_occurrence_on_or_after(start, rule, effective_start)
    if first is None or first > effective_limit:
        return []

    if rule.preset == "daily" or (rule.preset == "custom" and rule.freq == "daily"):
        step_days = 1 if rule.preset == "daily" else rule.interval
        current = first
        steps = 0
        while current <= effective_limit and steps < MAX_EXPANSION_STEPS:
            results.append(current)
            current = current + timedelta(days=step_days)
            steps += 1
        return results

    if rule.preset in ("weekly", "biweekly") or (rule.preset == "custom" and rule.freq == "weekly"):
        step_days = 7 if rule.preset == "weekly" else (14 if rule.preset == "biweekly" else 7 * rule.interval)
        current = first
        steps = 0
        while current <= effective_limit and steps < MAX_EXPANSION_STEPS:
            results.append(current)
            current = current + timedelta(days=step_days)
            steps += 1
        return results

    if rule.preset == "monthly" or (rule.preset == "custom" and rule.freq == "monthly"):
        month_step = 1 if rule.preset == "monthly" else rule.interval
        base_months = (first.year - start.year) * 12 + (first.month - start.month)
        base_k = max(0, base_months // month_step)
        for offset in range(MAX_EXPANSION_STEPS):
            occ = _add_months(start, month_step * (base_k + offset))
            if occ < effective_start:
                continue
            if occ > effective_limit:
                break
            results.append(occ)
        return results

    if rule.preset == "yearly" or (rule.preset == "custom" and rule.freq == "yearly"):
        year_step = 1 if rule.preset == "yearly" else rule.interval
        base_k = max(0, (first.year - start.year) // year_step)
        for offset in range(MAX_EXPANSION_STEPS):
            occ = _add_months(start, 12 * year_step * (base_k + offset))
            if occ < effective_start:
                continue
            if occ > effective_limit:
                break
            results.append(occ)
        return results

    raise ValueError(f"Unsupported repeat preset: {rule.preset!r}")


def _latest_unpaid_before(
    start: date,
    rule: RepeatRule,
    cutoff: date,
    realized_set: set[date],
) -> date | None:
    """Cari tanggal jadwal belum lunas paling baru sebelum `cutoff`."""
    if cutoff <= start:
        return None
    effective_last = cutoff - timedelta(days=1)
    if rule.end_type == "until" and rule.until is not None:
        effective_last = min(effective_last, rule.until)
    if effective_last < start:
        return None

    if rule.preset == "none":
        return start if start not in realized_set else None

    if rule.end_type == "count":
        all_dates = _iter_rule_dates(start, rule, effective_last)
        for occ_date in reversed(all_dates):
            if occ_date not in realized_set:
                return occ_date
        return None

    if rule.preset == "weekdays":
        current = _last_weekday_on_or_before(effective_last)
        steps = 0
        while current >= start and steps < MAX_EXPANSION_STEPS:
            if current not in realized_set:
                return current
            current = _prev_weekday(current)
            steps += 1
        return None

    if rule.preset == "custom" and rule.freq == "weekly" and rule.by_day:
        start_week = start - timedelta(days=_day_of_week_sun0(start))
        last_week = effective_last - timedelta(days=_day_of_week_sun0(effective_last))
        weeks_delta = (last_week - start_week).days // 7
        week_idx = max(0, weeks_delta // rule.interval)
        reversed_days = tuple(reversed(rule.by_day))
        steps = 0
        while week_idx >= 0 and steps < MAX_EXPANSION_STEPS:
            current_week = start_week + timedelta(days=7 * rule.interval * week_idx)
            for dow in reversed_days:
                occ = current_week + timedelta(days=dow)
                if occ > effective_last:
                    continue
                if occ < start:
                    return None
                if occ not in realized_set:
                    return occ
                steps += 1
                if steps >= MAX_EXPANSION_STEPS:
                    return None
            week_idx -= 1
        return None

    if rule.preset == "daily" or (rule.preset == "custom" and rule.freq == "daily"):
        step_days = 1 if rule.preset == "daily" else rule.interval
        k = (effective_last - start).days // step_days
        for offset in range(MAX_EXPANSION_STEPS):
            idx = k - offset
            if idx < 0:
                break
            occ = start + timedelta(days=idx * step_days)
            if occ not in realized_set:
                return occ
        return None

    if rule.preset in ("weekly", "biweekly") or (rule.preset == "custom" and rule.freq == "weekly"):
        step_days = 7 if rule.preset == "weekly" else (14 if rule.preset == "biweekly" else 7 * rule.interval)
        k = (effective_last - start).days // step_days
        for offset in range(MAX_EXPANSION_STEPS):
            idx = k - offset
            if idx < 0:
                break
            occ = start + timedelta(days=idx * step_days)
            if occ not in realized_set:
                return occ
        return None

    if rule.preset == "monthly" or (rule.preset == "custom" and rule.freq == "monthly"):
        month_step = 1 if rule.preset == "monthly" else rule.interval
        months_diff = (effective_last.year - start.year) * 12 + (effective_last.month - start.month)
        k = max(0, months_diff // month_step)
        while k >= 0 and _add_months(start, month_step * k) > effective_last:
            k -= 1
        for offset in range(MAX_EXPANSION_STEPS):
            idx = k - offset
            if idx < 0:
                break
            occ = _add_months(start, month_step * idx)
            if occ not in realized_set:
                return occ
        return None

    if rule.preset == "yearly" or (rule.preset == "custom" and rule.freq == "yearly"):
        year_step = 1 if rule.preset == "yearly" else rule.interval
        k = max(0, (effective_last.year - start.year) // year_step)
        while k >= 0 and _add_months(start, 12 * year_step * k) > effective_last:
            k -= 1
        for offset in range(MAX_EXPANSION_STEPS):
            idx = k - offset
            if idx < 0:
                break
            occ = _add_months(start, 12 * year_step * idx)
            if occ not in realized_set:
                return occ
        return None

    return None


def is_scheduled_occurrence(event: AgendaEvent, target_date: date) -> bool:
    """Validasi apakah `target_date` benar-benar termasuk jadwal pengulangan agenda."""
    rule = _event_rule(event)
    matches = _iter_rule_dates_in_range(event.due_date, rule, target_date, target_date)
    return target_date in matches


def has_overdue_unpaid_occurrence(
    event: AgendaEvent,
    today: date,
    realized_dates: Iterable[date] = (),
) -> bool:
    """Periksa apakah ada kejadian jadwal < today yang belum direalisasikan."""
    rule = _event_rule(event)
    realized_set: set[date] = set(event.realized_dates)
    for d in realized_dates:
        realized_set.add(parse_date(d) if isinstance(d, str) else d)
    if event.realized_tx_id is not None and rule.preset == "none":
        realized_set.add(event.due_date)
    return _latest_unpaid_before(event.due_date, rule, today, realized_set) is not None


def expand_agenda_occurrences(
    event: AgendaEvent,
    range_start: date,
    range_end: date,
    realized_dates: Iterable[date] = (),
    include_overdue: bool = False,
) -> list[AgendaOccurrence]:
    """Ekspansi kejadian agenda dalam [range_start, range_end] beserta status realisasinya."""
    if range_end < range_start:
        return []

    rule = _event_rule(event)
    realized_set: set[date] = set(event.realized_dates)
    for d in realized_dates:
        realized_set.add(parse_date(d) if isinstance(d, str) else d)

    if event.realized_tx_id is not None and rule.preset == "none":
        realized_set.add(event.due_date)

    occurrences: list[AgendaOccurrence] = []

    if include_overdue and event.kind in OBLIGATION_KINDS and event.due_date < range_start:
        if _is_high_freq_rule(rule):
            latest_unpaid = _latest_unpaid_before(event.due_date, rule, range_start, realized_set)
            if latest_unpaid is not None:
                occurrences.append(
                    AgendaOccurrence(event_id=event.id, due_date=latest_unpaid, realized=False)
                )
        else:
            overdue_end = range_start - timedelta(days=1)
            overdue_dates = _iter_rule_dates_in_range(event.due_date, rule, event.due_date, overdue_end)
            for occ_date in overdue_dates:
                if occ_date not in realized_set:
                    occurrences.append(
                        AgendaOccurrence(event_id=event.id, due_date=occ_date, realized=False)
                    )

    in_range_dates = _iter_rule_dates_in_range(event.due_date, rule, range_start, range_end)
    for occ_date in in_range_dates:
        occurrences.append(
            AgendaOccurrence(
                event_id=event.id,
                due_date=occ_date,
                realized=occ_date in realized_set,
            )
        )
    return occurrences


def _effective_goal_due_date(goal: SavingsGoal) -> date:
    """Kembalikan tanggal efektif target setelah memperhitungkan penundaan `deferred_until`."""
    assert goal.due_date is not None
    if goal.deferred_until is not None and goal.deferred_until > goal.due_date:
        return goal.deferred_until
    return goal.due_date


def _event_day_indices(
    event: AgendaEvent,
    today: date,
    horizon_days: int,
    scenario: ScenarioName,
    deferred_ids: frozenset[str],
) -> list[int]:
    """Kembalikan indeks hari berbasis 0 dalam [0, horizon_days - 1] saat agenda jatuh tempo."""
    end_date = today + timedelta(days=horizon_days - 1)
    is_income = event.kind in INCOME_KINDS

    if event.kind == "goal" and event.id in deferred_ids:
        # Target fleksibel yang ditunda digeser ke horizon + 1 (di luar [today, end_date]).
        return []

    if event.kind == "income_uncertain":
        if scenario == "conservative":
            return []
        base_shift = DELAYED_INCOME_DAYS if scenario == "delayed" else 0
    else:
        base_shift = 0

    if is_income:
        # Pemasukan tertunggak yang belum diterima tidak pernah dihitung sebagai kas.
        search_start = today - timedelta(days=base_shift)
        occurrences = expand_agenda_occurrences(
            event,
            range_start=today,
            range_end=end_date,
            include_overdue=False,
        )
        if base_shift == 0:
            return [(occ.due_date - today).days for occ in occurrences if not occ.realized]

        # Untuk skenario delayed, ambil kejadian >= today lalu geser +7 hari.
        shifted_occurrences = expand_agenda_occurrences(
            event,
            range_start=max(today, search_start),
            range_end=end_date - timedelta(days=base_shift),
            include_overdue=False,
        )
        indices: list[int] = []
        for occ in shifted_occurrences:
            if occ.realized:
                continue
            effective = occ.due_date + timedelta(days=base_shift)
            if today <= effective <= end_date:
                indices.append((effective - today).days)
        return indices

    occurrences = expand_agenda_occurrences(
        event,
        range_start=today,
        range_end=end_date,
        include_overdue=True,
    )
    indices = []
    for occ in occurrences:
        if occ.realized:
            continue
        if occ.due_date < today:
            # Kewajiban belum lunas yang lewat jatuh tempo digeser ke hari H tepat sekali.
            indices.append(0)
        elif occ.due_date <= end_date:
            indices.append((occ.due_date - today).days)
    return indices


def _build_scenario_buckets(
    events: tuple[AgendaEvent, ...],
    today: date,
    horizon_days: int,
    scenario: ScenarioName,
    deferred_ids: frozenset[str] = frozenset(),
    goals: tuple[SavingsGoal, ...] = (),
) -> tuple[list[int], list[int]]:
    incomes = [0] * horizon_days
    outflows = [0] * horizon_days
    end_date = today + timedelta(days=horizon_days - 1)

    for ev in events:
        target = incomes if ev.kind in INCOME_KINDS else outflows
        for idx in _event_day_indices(ev, today, horizon_days, scenario, deferred_ids):
            target[idx] += ev.amount_rp

    for goal in goals:
        if goal.remaining_rp <= 0 or goal.id in deferred_ids:
            continue
        effective_due = _effective_goal_due_date(goal)
        if effective_due < today:
            outflows[0] += goal.remaining_rp
        elif effective_due <= end_date:
            outflows[(effective_due - today).days] += goal.remaining_rp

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
    goals: Iterable[SavingsGoal] = (),
) -> DigitalTwinResult:
    """Proyeksikan saldo akhir hari untuk skenario conservative, scheduled, dan delayed (+7 hari)."""
    actual_balance_rp = _require_int(actual_balance_rp, "actual_balance_rp")
    reserve_rp = _require_int(reserve_rp, "reserve_rp", min_value=0)
    horizon_days = _require_int(horizon_days, "horizon_days")
    if horizon_days not in ALLOWED_HORIZONS:
        raise ValueError(f"horizon_days must be one of {ALLOWED_HORIZONS}, got {horizon_days}")
    if purchase is not None and purchase.purchase_date < today:
        raise ValueError("purchase_date cannot be before today")

    event_tuple = tuple(events)
    goal_tuple = tuple(goals)
    deferred_set = frozenset(deferred_goal_ids)
    scenarios: dict[ScenarioName, ScenarioProjection] = {}
    for name in SCENARIO_NAMES:
        inc, out = _build_scenario_buckets(
            event_tuple, today, horizon_days, name, deferred_set, goal_tuple
        )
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


def compute_safe_to_spend(
    baseline: DigitalTwinResult,
    active_cap_rp: int | None = None,
) -> int:
    """Hitung batas belanja aman berdasarkan saldo minimum conservative dan cap harian aktif."""
    raw = max(0, baseline.scenarios["conservative"].min_balance_rp - baseline.reserve_rp)
    if active_cap_rp is None:
        return raw
    cap = _require_int(active_cap_rp, "active_cap_rp", min_value=0)
    return max(0, min(raw, cap))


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
    """Batas pembelian terbesar pada purchase_idx agar saldo conservative tetap >= reserve_rp."""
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

    # Jika hari sebelum pembelian sudah menembus reserve, membatasi pembelian tidak membantu.
    if purchase_idx > 0 and min_pre < reserve_rp:
        return -1
    assert min_post is not None
    return min_post - reserve_rp


def _make_option_id(
    action_type: ActionType,
    amount_rp: int,
    target_date: date,
    deferred_ids: tuple[str, ...],
) -> str:
    payload = f"{action_type}|{amount_rp}|{target_date.isoformat()}|{','.join(deferred_ids)}"
    return sha256(payload.encode("utf-8")).hexdigest()[:16]


def compute_option_id(
    action_type: ActionType,
    amount_rp: int,
    target_date: date,
    deferred_ids: tuple[str, ...],
) -> str:
    """Hitung ID deterministik opsi untuk verifikasi ulang tanda tangan saat commit."""
    return _make_option_id(action_type, amount_rp, target_date, deferred_ids)


def _format_rp(amount_rp: int) -> str:
    sign = "-" if amount_rp < 0 else ""
    return f"{sign}Rp{abs(amount_rp):,}".replace(",", ".")


def _describe_option(
    action_type: ActionType,
    purchase_amount_rp: int,
    original_amount_rp: int,
    purchase_date: date,
    deferred_goals: list[_DeferrableGoal],
    horizon_end: date,
    *,
    is_baseline_recovery: bool = False,
) -> tuple[str, tuple[str, ...]]:
    conditions: list[str] = []
    if is_baseline_recovery:
        summary = "Preserve reserve without extra purchase"
    elif action_type == "keep":
        summary = f"Keep purchase {_format_rp(purchase_amount_rp)} on {purchase_date.isoformat()}"
    elif action_type == "cap":
        summary = f"Cap purchase at {_format_rp(purchase_amount_rp)} on {purchase_date.isoformat()}"
        if original_amount_rp > purchase_amount_rp:
            conditions.append(
                f"Reduces purchase by {_format_rp(original_amount_rp - purchase_amount_rp)} to preserve reserve."
            )
    elif action_type == "wait":
        summary = f"Wait on purchase {_format_rp(original_amount_rp)} (spend Rp0 on {purchase_date.isoformat()})"
        conditions.append(
            f"Skips {_format_rp(original_amount_rp)} planned purchase for now to preserve reserve."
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
    purchase: PurchaseCandidate | None = None,
    horizon_days: int = 14,
    rejection_penalties: Mapping[str, float] | None = None,
    allowed_actions: Iterable[ActionType] | None = None,
    max_options: int = MAX_RETURNED_OPTIONS,
    goals: Iterable[SavingsGoal] = (),
    include_safe_cap: bool = False,
) -> ResolutionResult:
    """Evaluasi hingga 2^8 kombinasi penundaan target yang disilangkan dengan aksi pembelian.

    Saat `purchase=None`, hanya evaluasi penundaan target untuk pemulihan defisit dasar.
    Hanya kandidat dengan saldo >= reserve_rp di seluruh hari skenario conservative
    yang lolos. Mengembalikan maksimal `max_options` (bawaan 3) opsi terurut.
    """
    event_tuple = tuple(events)
    goal_tuple = tuple(goals)
    baseline = project_digital_twin(
        actual_balance_rp=actual_balance_rp,
        reserve_rp=reserve_rp,
        events=event_tuple,
        today=today,
        horizon_days=horizon_days,
        purchase=purchase,
        goals=goal_tuple,
    )
    end_date = today + timedelta(days=horizon_days - 1)
    penalties = rejection_penalties or {}
    allowed_set = set(allowed_actions) if allowed_actions is not None else None
    if allowed_set is not None:
        for action in allowed_set:
            if action not in PURCHASE_ACTIONS:
                raise ValueError(f"Invalid action_type: {action!r}")

    if purchase is None:
        actions: tuple[ActionType, ...] = ("keep",)
    else:
        baseline_safe = baseline.scenarios["conservative"].is_safe
        action_list: list[ActionType] = []
        for a in PURCHASE_ACTIONS:
            if allowed_set is not None:
                if a in allowed_set:
                    action_list.append(a)
            else:
                if a == "wait" and baseline_safe:
                    continue
                action_list.append(a)
        actions = tuple(action_list)

    # Kumpulkan target fleksibel non-berulang yang belum terdanai dalam horizon (maksimal 8).
    eligible_items: list[_DeferrableGoal] = []
    for ev in event_tuple:
        if (
            ev.kind == "goal"
            and ev.realized_tx_id is None
            and _event_rule(ev).preset == "none"
            and ev.due_date <= end_date
        ):
            eligible_items.append(
                _DeferrableGoal(
                    id=ev.id,
                    amount_rp=ev.amount_rp,
                    due_date=ev.due_date,
                    priority=ev.priority,
                    is_savings_goal=False,
                )
            )
    for g in goal_tuple:
        effective_due = _effective_goal_due_date(g)
        if g.remaining_rp > 0 and effective_due <= end_date:
            eligible_items.append(
                _DeferrableGoal(
                    id=g.id,
                    amount_rp=g.remaining_rp,
                    due_date=effective_due,
                    priority=g.priority,
                    is_savings_goal=True,
                )
            )

    # Jika lebih dari 8, pilih target dengan prioritas terendah (paling fleksibel) lebih dulu.
    eligible_items.sort(key=lambda g: (g.priority, g.due_date, -g.amount_rp, g.id))
    eligible = eligible_items[:MAX_FLEXIBLE_GOALS]
    eligible_ids = tuple(g.id for g in eligible)

    # Hitung awal bucket skenario conservative dan indeks hari tiap target kandidat.
    cons_inc_base, cons_out_base = _build_scenario_buckets(
        event_tuple, today, horizon_days, "conservative", goals=goal_tuple
    )
    goal_idx = {g.id: (0 if g.due_date < today else (g.due_date - today).days) for g in eligible}

    purchase_base_idx = (purchase.purchase_date - today).days if purchase is not None else -1
    original_amount_rp = purchase.amount_rp if purchase is not None else 0
    raw_survivors: list[
        tuple[float, int, int, str, ActionType, int, date, tuple[_DeferrableGoal, ...]]
    ] = []
    seen_keys: set[tuple[ActionType, int, date, tuple[str, ...]]] = set()
    evaluated_combinations = 0
    evaluated_candidates = 0

    for subset_size in range(len(eligible) + 1):
        for deferred_goals in combinations(eligible, subset_size):
            evaluated_combinations += 1
            cons_out = cons_out_base
            if deferred_goals:
                cons_out = cons_out_base.copy()
                for g in deferred_goals:
                    cons_out[goal_idx[g.id]] -= g.amount_rp

            priority_cost = float(sum(g.priority for g in deferred_goals))
            defer_penalty = float(penalties.get("defer_goal", 0.0)) * 5.0 if deferred_goals else 0.0
            deferred_id_tuple = tuple(sorted(g.id for g in deferred_goals))

            for action in actions:
                if purchase is None:
                    cand_amt = 0
                    cand_date = today
                    cand_idx = -1
                    action_cost = 0.0
                elif action == "keep":
                    cand_amt = purchase.amount_rp
                    cand_date = purchase.purchase_date
                    cand_idx = purchase_base_idx
                    action_cost = 0.0
                elif action == "cap":
                    headroom = _safe_headroom(
                        actual_balance_rp, reserve_rp, cons_inc_base, cons_out, purchase_base_idx
                    )
                    if headroom <= 0:
                        continue
                    if headroom >= purchase.amount_rp:
                        if not include_safe_cap:
                            continue
                        cand_amt = purchase.amount_rp
                    else:
                        cand_amt = headroom
                    cand_date = purchase.purchase_date
                    cand_idx = purchase_base_idx
                    reduction_ratio = (purchase.amount_rp - cand_amt) / purchase.amount_rp
                    action_cost = 0.5 + reduction_ratio * 2.0
                elif action == "delay_7":
                    cand_amt = purchase.amount_rp
                    cand_date = purchase.purchase_date + timedelta(days=7)
                    cand_idx = (cand_date - today).days
                    action_cost = 2.0 + (1.0 if cand_date > end_date else 0.0)
                elif action == "delay_14":
                    cand_amt = purchase.amount_rp
                    cand_date = purchase.purchase_date + timedelta(days=14)
                    cand_idx = (cand_date - today).days
                    action_cost = 3.5 + (1.0 if cand_date > end_date else 0.0)
                else:  # wait
                    cand_amt = 0
                    cand_date = purchase.purchase_date
                    cand_idx = -1
                    # Skor wait berada sedikit di atas delay_14 (4.5 di luar horizon) agar urutan kanonis F01 tetap cap -> delay_14 -> wait.
                    action_cost = 5.0

                dedup_key = (action, cand_amt, cand_date, deferred_id_tuple)
                if dedup_key in seen_keys:
                    continue
                seen_keys.add(dedup_key)
                evaluated_candidates += 1

                cons_min = _min_balance_from_deltas(
                    actual_balance_rp, cons_inc_base, cons_out, cand_idx, cand_amt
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

    # Hitung ulang proyeksi penuh 3 skenario hanya untuk opsi teratas yang lolos.
    options: list[ResolutionOption] = []
    for score, _neg_min, _n_def, opt_id, action, cand_amt, cand_date, deferred_goals in raw_survivors[:max_options]:
        deferred_ids = tuple(sorted(g.id for g in deferred_goals))
        cand_purchase = (
            PurchaseCandidate(amount_rp=cand_amt, purchase_date=cand_date)
            if cand_amt > 0
            else None
        )
        proj = project_digital_twin(
            actual_balance_rp=actual_balance_rp,
            reserve_rp=reserve_rp,
            events=event_tuple,
            today=today,
            horizon_days=horizon_days,
            purchase=cand_purchase,
            deferred_goal_ids=deferred_ids,
            goals=goal_tuple,
        )
        summary, conditions = _describe_option(
            action,
            cand_amt,
            original_amount_rp,
            cand_date,
            list(deferred_goals),
            end_date,
            is_baseline_recovery=(purchase is None),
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


def evaluate_goal_feasibility(
    *,
    goals: Iterable[SavingsGoal],
    transactions: Iterable[Transaction],
    events: Iterable[AgendaEvent],
    today: date,
    lookback_days: int = 14,
) -> GoalFeasibilitySummary:
    """Evaluasi kelayakan target tabungan berbasis kebiasaan transaksi dengan aritmetika integer murni."""
    lookback_days = _require_int(lookback_days, "lookback_days")
    if lookback_days not in FEASIBILITY_LOOKBACK_DAYS:
        raise ValueError(
            f"lookback_days must be one of {FEASIBILITY_LOOKBACK_DAYS}, got {lookback_days}"
        )

    window_start = today - timedelta(days=lookback_days - 1)
    realized_income_rp = 0
    realized_expense_rp = 0
    tx_count = 0
    discretionary_by_category: dict[str, int] = {}

    for tx in transactions:
        if tx.tx_date is None or tx.tx_date < window_start or tx.tx_date > today:
            continue
        tx_count += 1
        if tx.tx_type == "income":
            realized_income_rp += tx.amount_rp
        else:
            realized_expense_rp += tx.amount_rp
            cat = (tx.category or "general").strip().lower() or "general"
            if cat not in FIXED_OR_SAVINGS_CATEGORIES:
                discretionary_by_category[cat] = discretionary_by_category.get(cat, 0) + tx.amount_rp

    # Pembagian lantai integer Python menjaga konsistensi tipe int untuk nilai positif maupun negatif.
    avg_daily_income_rp = realized_income_rp // lookback_days
    avg_daily_expense_rp = realized_expense_rp // lookback_days
    avg_daily_net_surplus_rp = (realized_income_rp - realized_expense_rp) // lookback_days

    horizon_30_end = today + timedelta(days=29)
    recurring_obligation_30d_rp = 0
    has_fixed_income = False
    for ev in events:
        if ev.kind == "income_fixed":
            occs = expand_agenda_occurrences(
                ev, range_start=today, range_end=horizon_30_end, include_overdue=False
            )
            if any(not occ.realized for occ in occs):
                has_fixed_income = True
        elif ev.kind in ("bill", "essential"):
            occs = expand_agenda_occurrences(
                ev, range_start=today, range_end=horizon_30_end, include_overdue=True
            )
            for occ in occs:
                if not occ.realized:
                    recurring_obligation_30d_rp += ev.amount_rp

    sorted_cats = sorted(discretionary_by_category.items(), key=lambda kv: (-kv[1], kv[0]))[:3]
    top_discretionary_categories: tuple[dict[str, object], ...] = tuple(
        {
            "category": cat,
            "total_rp": total_rp,
            "daily_rp": total_rp // lookback_days,
            "weekly_rp": (total_rp * 7) // lookback_days,
        }
        for cat, total_rp in sorted_cats
    )

    items: list[GoalFeasibilityItem] = []
    for goal in goals:
        assert goal.due_date is not None
        remaining_rp = goal.remaining_rp
        days_left = max(0, (goal.due_date - today).days)
        required_daily_rp = (
            (remaining_rp + days_left - 1) // days_left if days_left > 0 else remaining_rp
        )

        if remaining_rp == 0:
            verdict = "achieved"
        elif tx_count == 0 and not has_fixed_income:
            verdict = "insufficient_data"
        elif avg_daily_net_surplus_rp >= required_daily_rp:
            verdict = "feasible"
        elif avg_daily_net_surplus_rp > 0 and avg_daily_net_surplus_rp * 10 >= required_daily_rp * 7:
            verdict = "tight"
        else:
            verdict = "impossible_at_current_habit"

        daily_gap_rp = max(0, required_daily_rp - avg_daily_net_surplus_rp)
        weekly_gap_rp = daily_gap_rp * 7

        if remaining_rp == 0:
            projected_completion_date: date | None = today
        elif avg_daily_net_surplus_rp > 0:
            days_needed = (remaining_rp + avg_daily_net_surplus_rp - 1) // avg_daily_net_surplus_rp
            max_days = (date.max - today).days
            projected_completion_date = (
                today + timedelta(days=days_needed) if days_needed <= max_days else None
            )
        else:
            projected_completion_date = None

        if weekly_gap_rp > 0 and top_discretionary_categories:
            top_cat = top_discretionary_categories[0]
            top_cut_category: str | None = str(top_cat["category"])
            suggested_weekly_cut_rp = min(weekly_gap_rp, int(top_cat["weekly_rp"]))
        else:
            top_cut_category = None
            suggested_weekly_cut_rp = 0

        items.append(
            GoalFeasibilityItem(
                goal_id=goal.id,
                title=goal.title,
                target_rp=goal.target_rp,
                saved_rp=goal.saved_rp,
                remaining_rp=remaining_rp,
                due_date=goal.due_date,
                days_left=days_left,
                required_daily_rp=required_daily_rp,
                avg_daily_net_surplus_rp=avg_daily_net_surplus_rp,
                daily_gap_rp=daily_gap_rp,
                weekly_gap_rp=weekly_gap_rp,
                verdict=verdict,
                projected_completion_date=projected_completion_date,
                top_cut_category=top_cut_category,
                suggested_weekly_cut_rp=suggested_weekly_cut_rp,
            )
        )

    return GoalFeasibilitySummary(
        today=today,
        lookback_days=lookback_days,
        realized_income_rp=realized_income_rp,
        realized_expense_rp=realized_expense_rp,
        avg_daily_income_rp=avg_daily_income_rp,
        avg_daily_expense_rp=avg_daily_expense_rp,
        avg_daily_net_surplus_rp=avg_daily_net_surplus_rp,
        recurring_obligation_30d_rp=recurring_obligation_30d_rp,
        top_discretionary_categories=top_discretionary_categories,
        items=tuple(items),
    )
