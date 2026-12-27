"""Unit tests for the deterministic Monexa financial engine (F01 + edge cases)."""

from __future__ import annotations

import unittest
from datetime import date, timedelta

from engine import (
    AgendaEvent,
    PurchaseCandidate,
    Transaction,
    calculate_actual_balance,
    project_digital_twin,
    resolve_conflicts,
)

H = date(2026, 12, 27)


def f01_events() -> list[AgendaEvent]:
    return [
        AgendaEvent(id="rent", kind="bill", amount_rp=350_000, due_date=H + timedelta(days=1), priority=5),
        AgendaEvent(id="honor", kind="income_uncertain", amount_rp=300_000, due_date=H + timedelta(days=2)),
    ]


class EngineTests(unittest.TestCase):
    def test_actual_balance_only_uses_realized_transactions(self) -> None:
        txs = [
            Transaction(tx_type="income", amount_rp=150_000, tx_date=H),
            Transaction(tx_type="expense", amount_rp=50_000, tx_date=H),
        ]
        self.assertEqual(calculate_actual_balance(400_000, txs), 500_000)

    def test_f01_buy_200k_today_matrix(self) -> None:
        result = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
        )
        cons = result.scenarios["conservative"]
        sched = result.scenarios["scheduled"]
        delayed = result.scenarios["delayed"]

        # End of H, H+1, H+2 under Conservative (no honor)
        self.assertEqual(cons.points[0].end_balance_rp, 300_000)
        self.assertEqual(cons.points[1].end_balance_rp, -50_000)
        self.assertEqual(cons.points[2].end_balance_rp, -50_000)
        self.assertEqual(cons.first_breach_date, H + timedelta(days=1))
        self.assertEqual(cons.first_breach_balance_rp, -50_000)
        self.assertEqual(cons.max_shortfall_rp, 150_000)

        # Scheduled includes Rp300k honor at H+2
        self.assertEqual(sched.points[0].end_balance_rp, 300_000)
        self.assertEqual(sched.points[1].end_balance_rp, -50_000)
        self.assertEqual(sched.points[2].end_balance_rp, 250_000)
        self.assertEqual(sched.first_breach_date, H + timedelta(days=1))

        # Delayed shifts Rp300k honor by +7 days (to H+9)
        self.assertEqual(delayed.points[8].end_balance_rp, -50_000)
        self.assertEqual(delayed.points[9].end_balance_rp, 250_000)

    def test_f01_cap_50k_today_is_exact_reserve_safe(self) -> None:
        result = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=50_000, purchase_date=H),
        )
        cons = result.scenarios["conservative"]
        sched = result.scenarios["scheduled"]

        # Exact equality == reserve_rp (100_000) must be treated as valid/safe.
        self.assertEqual(cons.points[0].end_balance_rp, 450_000)
        self.assertEqual(cons.points[1].end_balance_rp, 100_000)
        self.assertEqual(cons.points[2].end_balance_rp, 100_000)
        self.assertTrue(cons.is_safe)
        self.assertEqual(cons.max_shortfall_rp, 0)
        self.assertEqual(sched.points[2].end_balance_rp, 400_000)

    def test_f01_resolver_recommends_cap_50k_first(self) -> None:
        res = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
        )
        self.assertGreaterEqual(len(res.options), 1)
        self.assertLessEqual(len(res.options), 3)
        top = res.options[0]
        self.assertEqual(top.action_type, "cap")
        self.assertEqual(top.purchase_amount_rp, 50_000)
        self.assertEqual(top.conservative_min_balance_rp, 100_000)
        # delay_7 puts Rp200k on H+7 with conservative balance -50k, so it must be excluded.
        self.assertNotIn("delay_7", [o.action_type for o in res.options])
        # Actual balance in baseline is untouched.
        self.assertEqual(res.baseline.actual_balance_rp, 500_000)

    def test_overdue_obligation_once_and_overdue_income_excluded(self) -> None:
        events = [
            AgendaEvent(id="late_bill", kind="bill", amount_rp=100_000, due_date=H - timedelta(days=3)),
            AgendaEvent(id="late_fixed", kind="income_fixed", amount_rp=500_000, due_date=H - timedelta(days=2)),
            AgendaEvent(id="late_uncertain", kind="income_uncertain", amount_rp=300_000, due_date=H - timedelta(days=1)),
            AgendaEvent(id="already_paid", kind="bill", amount_rp=200_000, due_date=H, realized_tx_id="tx-1"),
        ]
        result = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=events,
            today=H,
            horizon_days=14,
        )
        for scenario in result.scenarios.values():
            self.assertEqual(scenario.points[0].outflow_rp, 100_000)
            self.assertEqual(scenario.points[0].income_rp, 0)
            self.assertEqual(scenario.points[0].end_balance_rp, 400_000)
            self.assertTrue(all(p.income_rp == 0 for p in scenario.points))

    def test_zero_safe_options_reports_exact_shortfall(self) -> None:
        events = [AgendaEvent(id="rent", kind="bill", amount_rp=450_000, due_date=H + timedelta(days=1))]
        res = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=events,
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
            allowed_actions=("keep", "cap", "delay_7"),
        )
        self.assertEqual(res.options, ())
        self.assertEqual(res.first_breach_date, H + timedelta(days=1))
        self.assertEqual(res.max_shortfall_rp, 250_000)

    def test_256_combinations_and_counter_keep_purchase(self) -> None:
        goals = [
            AgendaEvent(
                id=f"g{i}",
                kind="goal",
                amount_rp=50_000,
                due_date=H + timedelta(days=1 + i),
                priority=1 if i == 0 else 4,
            )
            for i in range(8)
        ]
        # Adding a 9th recurring goal must not expand past 256 combinations.
        goals.append(
            AgendaEvent(
                id="g_rec",
                kind="goal",
                amount_rp=10_000,
                due_date=H + timedelta(days=2),
                priority=1,
                recurrence="weekly",
            )
        )
        # Actual 500k, reserve 100k, buy 200k today, 8 non-rec goals of 50k (400k), rec goal 10k x4 (40k).
        # Total outflow if no goal deferred = 200k + 400k + 40k = 640k -> balance -140k (shortfall 240k).
        # Need to defer at least 5 goals (250k) to stay >= 100k.
        res = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=goals,
            today=H,
            horizon_days=30,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
            allowed_actions=("keep",),
        )
        self.assertEqual(res.evaluated_combinations, 256)
        self.assertEqual(len(res.eligible_goal_ids), 8)
        self.assertGreaterEqual(len(res.options), 1)
        top = res.options[0]
        self.assertEqual(top.action_type, "keep")
        self.assertEqual(len(top.deferred_goal_ids), 5)
        # Lowest-priority goal g0 should be deferred first.
        self.assertIn("g0", top.deferred_goal_ids)
        self.assertGreaterEqual(top.conservative_min_balance_rp, 100_000)

    def test_rejection_penalties_rerank_options(self) -> None:
        res_default = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
        )
        self.assertEqual(res_default.options[0].action_type, "cap")

        res_penalized = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
            rejection_penalties={"cap": 2},
        )
        self.assertEqual(res_penalized.options[0].action_type, "delay_14")

    def test_validation_rejects_bool_and_invalid_horizon(self) -> None:
        with self.assertRaises(ValueError):
            calculate_actual_balance(True, [])
        with self.assertRaises(ValueError):
            Transaction(tx_type="expense", amount_rp=0)
        with self.assertRaises(ValueError):
            project_digital_twin(
                actual_balance_rp=500_000,
                reserve_rp=100_000,
                events=[],
                today=H,
                horizon_days=7,
            )


if __name__ == "__main__":
    unittest.main()
