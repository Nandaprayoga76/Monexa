"""Pengujian QA berbasis fixture untuk F01, F02, dan kasus batas."""

from __future__ import annotations

import json
import unittest
from datetime import timedelta
from pathlib import Path

from engine import (
    AgendaEvent,
    PurchaseCandidate,
    parse_date,
    project_digital_twin,
    resolve_conflicts,
)

FIXTURES_DIR = Path(__file__).resolve().parent.parent.parent / "fixtures"


def _load_fixture(name: str) -> dict:
    with (FIXTURES_DIR / name).open("r", encoding="utf-8") as fh:
        return json.load(fh)


def _parse_events(raw_events: list[dict]) -> list[AgendaEvent]:
    return [
        AgendaEvent(
            id=ev["id"],
            kind=ev["kind"],
            amount_rp=ev["amount_rp"],
            due_date=parse_date(ev["due_date"]),
            priority=ev.get("priority", 3),
            recurrence=ev.get("recurrence", "none"),
            realized_tx_id=ev.get("realized_tx_id"),
        )
        for ev in raw_events
    ]


def _parse_purchase(raw: dict | None) -> PurchaseCandidate | None:
    if raw is None:
        return None
    return PurchaseCandidate(
        amount_rp=raw["amount_rp"],
        purchase_date=parse_date(raw["purchase_date"]),
    )


class F01FixtureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.f01 = _load_fixture("f01.json")
        cls.today = parse_date(cls.f01["today"])
        cls.events = _parse_events(cls.f01["events"])

    def _assert_scenario(self, proj, exp: dict) -> None:
        self.assertEqual(len(proj.points), self.f01["horizon_days"])
        for pt in proj.points:
            self.assertEqual(pt.below_reserve, pt.end_balance_rp < self.f01["reserve_rp"])
        for day_idx_str, expected_bal in exp["day_balances"].items():
            idx = int(day_idx_str)
            self.assertEqual(
                proj.points[idx].end_balance_rp,
                expected_bal,
                f"Scenario {proj.scenario} day H+{idx} mismatch",
            )
        self.assertEqual(proj.is_safe, exp["is_safe"])
        expected_breach = parse_date(exp["first_breach_date"]) if exp["first_breach_date"] else None
        self.assertEqual(proj.first_breach_date, expected_breach)
        if "first_breach_balance_rp" in exp:
            self.assertEqual(proj.first_breach_balance_rp, exp["first_breach_balance_rp"])
        self.assertEqual(proj.max_shortfall_rp, exp["max_shortfall_rp"])

    def test_f01_buy_200k_today(self) -> None:
        path = self.f01["paths"]["buy_200k_today"]
        res = project_digital_twin(
            actual_balance_rp=self.f01["actual_balance_rp"],
            reserve_rp=self.f01["reserve_rp"],
            events=self.events,
            today=self.today,
            horizon_days=self.f01["horizon_days"],
            purchase=_parse_purchase(path["purchase"]),
        )
        self.assertEqual(res.actual_balance_rp, self.f01["actual_balance_rp"])
        for scenario_name, exp in path["expected"].items():
            with self.subTest(scenario=scenario_name):
                self._assert_scenario(res.scenarios[scenario_name], exp)

    def test_f01_wait_until_honor_received_conditional(self) -> None:
        branches = self.f01["paths"]["wait_until_honor_received"]["conditional_branches"]
        for branch_name, cfg in branches.items():
            with self.subTest(branch=branch_name):
                res = project_digital_twin(
                    actual_balance_rp=self.f01["actual_balance_rp"],
                    reserve_rp=self.f01["reserve_rp"],
                    events=self.events,
                    today=self.today,
                    horizon_days=self.f01["horizon_days"],
                    purchase=_parse_purchase(cfg["purchase"]),
                )
                self._assert_scenario(res.scenarios[cfg["scenario"]], cfg["expected"])

    def test_f01_cap_50k_today(self) -> None:
        path = self.f01["paths"]["cap_50k_today"]
        res = project_digital_twin(
            actual_balance_rp=self.f01["actual_balance_rp"],
            reserve_rp=self.f01["reserve_rp"],
            events=self.events,
            today=self.today,
            horizon_days=self.f01["horizon_days"],
            purchase=_parse_purchase(path["purchase"]),
        )
        for scenario_name, exp in path["expected"].items():
            with self.subTest(scenario=scenario_name):
                self._assert_scenario(res.scenarios[scenario_name], exp)

    def test_f01_resolver_and_determinism(self) -> None:
        cfg = self.f01["resolver"]
        exp = cfg["expected"]
        purchase = _parse_purchase(cfg["purchase"])
        assert purchase is not None

        res1 = resolve_conflicts(
            actual_balance_rp=self.f01["actual_balance_rp"],
            reserve_rp=self.f01["reserve_rp"],
            events=self.events,
            today=self.today,
            horizon_days=self.f01["horizon_days"],
            purchase=purchase,
        )
        res2 = resolve_conflicts(
            actual_balance_rp=self.f01["actual_balance_rp"],
            reserve_rp=self.f01["reserve_rp"],
            events=self.events,
            today=self.today,
            horizon_days=self.f01["horizon_days"],
            purchase=purchase,
        )
        # Hasil harus deterministik untuk input yang identik.
        self.assertEqual(res1.to_dict(), res2.to_dict())

        self.assertGreaterEqual(len(res1.options), 1)
        self.assertLessEqual(len(res1.options), 3)
        top = res1.options[0]
        self.assertEqual(top.action_type, exp["top_action_type"])
        self.assertEqual(top.purchase_amount_rp, exp["top_purchase_amount_rp"])
        self.assertEqual(top.conservative_min_balance_rp, exp["top_conservative_min_balance_rp"])

        returned_actions = {opt.action_type for opt in res1.options}
        for forbidden in exp["excluded_actions"]:
            self.assertNotIn(forbidden, returned_actions)

        self.assertEqual(res1.baseline.actual_balance_rp, exp["baseline_actual_balance_rp"])
        self.assertEqual(res1.first_breach_date, parse_date(exp["first_breach_date"]))
        self.assertEqual(res1.max_shortfall_rp, exp["max_shortfall_rp"])


class F02FixtureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.f02 = _load_fixture("f02.json")
        cls.today = parse_date(cls.f02["today"])
        cls.events = _parse_events(cls.f02["events"])

    def _assert_scenario(self, proj, exp: dict) -> None:
        self.assertEqual(len(proj.points), self.f02["horizon_days"])
        for pt in proj.points:
            self.assertEqual(pt.below_reserve, pt.end_balance_rp < self.f02["reserve_rp"])
        for day_idx_str, expected_bal in exp["day_balances"].items():
            idx = int(day_idx_str)
            self.assertEqual(
                proj.points[idx].end_balance_rp,
                expected_bal,
                f"F02 scenario {proj.scenario} day H+{idx} mismatch",
            )
        self.assertEqual(proj.is_safe, exp["is_safe"])
        expected_breach = parse_date(exp["first_breach_date"]) if exp["first_breach_date"] else None
        self.assertEqual(proj.first_breach_date, expected_breach)
        if "first_breach_balance_rp" in exp:
            self.assertEqual(proj.first_breach_balance_rp, exp["first_breach_balance_rp"])
        self.assertEqual(proj.max_shortfall_rp, exp["max_shortfall_rp"])

    def test_f02_all_paths(self) -> None:
        for path_name, path in self.f02["paths"].items():
            with self.subTest(path=path_name):
                res = project_digital_twin(
                    actual_balance_rp=self.f02["actual_balance_rp"],
                    reserve_rp=self.f02["reserve_rp"],
                    events=self.events,
                    today=self.today,
                    horizon_days=self.f02["horizon_days"],
                    purchase=_parse_purchase(path["purchase"]),
                    deferred_goal_ids=path.get("deferred_goal_ids", ()),
                )
                self.assertEqual(res.actual_balance_rp, self.f02["actual_balance_rp"])
                for scenario_name, exp in path["expected"].items():
                    with self.subTest(scenario=scenario_name):
                        self._assert_scenario(res.scenarios[scenario_name], exp)

    def test_f02_resolver_multi_event_and_goal_deferral(self) -> None:
        cfg = self.f02["resolver"]
        exp = cfg["expected"]
        purchase = _parse_purchase(cfg["purchase"])
        assert purchase is not None

        res = resolve_conflicts(
            actual_balance_rp=self.f02["actual_balance_rp"],
            reserve_rp=self.f02["reserve_rp"],
            events=self.events,
            today=self.today,
            horizon_days=self.f02["horizon_days"],
            purchase=purchase,
        )
        self.assertEqual(res.evaluated_combinations, exp["evaluated_combinations"])
        self.assertEqual(list(res.eligible_goal_ids), exp["eligible_goal_ids"])
        self.assertGreaterEqual(len(res.options), 2)
        self.assertLessEqual(len(res.options), 3)

        top = res.options[0]
        self.assertEqual(top.action_type, exp["top_action_type"])
        self.assertEqual(top.purchase_amount_rp, exp["top_purchase_amount_rp"])
        self.assertEqual(list(top.deferred_goal_ids), exp["top_deferred_goal_ids"])
        self.assertEqual(top.conservative_min_balance_rp, exp["top_conservative_min_balance_rp"])

        returned_actions = {opt.action_type for opt in res.options}
        for required in exp["included_actions"]:
            self.assertIn(required, returned_actions)
        for forbidden in exp["excluded_actions"]:
            self.assertNotIn(forbidden, returned_actions)

        self.assertEqual(res.baseline.actual_balance_rp, exp["baseline_actual_balance_rp"])
        self.assertEqual(res.first_breach_date, parse_date(exp["first_breach_date"]))
        self.assertEqual(res.max_shortfall_rp, exp["max_shortfall_rp"])


class EdgeCaseFixtureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.cases = _load_fixture("edge_cases.json")["cases"]

    def test_exact_reserve_equal(self) -> None:
        c = self.cases["exact_reserve_equal"]
        res = project_digital_twin(
            actual_balance_rp=c["actual_balance_rp"],
            reserve_rp=c["reserve_rp"],
            events=_parse_events(c["events"]),
            today=parse_date(c["today"]),
            horizon_days=c["horizon_days"],
            purchase=_parse_purchase(c["purchase"]),
        )
        cons = res.scenarios["conservative"]
        exp = c["expected"]
        self.assertEqual(cons.min_balance_rp, exp["conservative_min_balance_rp"])
        self.assertEqual(cons.is_safe, exp["is_safe"])
        self.assertIsNone(cons.first_breach_date)
        self.assertEqual(cons.max_shortfall_rp, exp["max_shortfall_rp"])
        self.assertEqual(any(p.below_reserve for p in cons.points), exp["any_below_reserve"])

    def test_overdue_obligations_and_excluded_incomes(self) -> None:
        c = self.cases["overdue_obligations_and_excluded_incomes"]
        res = project_digital_twin(
            actual_balance_rp=c["actual_balance_rp"],
            reserve_rp=c["reserve_rp"],
            events=_parse_events(c["events"]),
            today=parse_date(c["today"]),
            horizon_days=c["horizon_days"],
        )
        exp = c["expected"]
        for name, scenario in res.scenarios.items():
            with self.subTest(scenario=name):
                self.assertEqual(scenario.points[0].outflow_rp, exp["day_0_outflow_rp"])
                self.assertEqual(scenario.points[0].end_balance_rp, exp["day_0_end_balance_rp"])
                self.assertEqual(scenario.points[1].outflow_rp, exp["day_1_outflow_rp"])
                self.assertEqual(scenario.points[1].end_balance_rp, exp["day_1_end_balance_rp"])
                self.assertEqual(scenario.points[8].outflow_rp, exp["day_8_outflow_rp"])
                self.assertEqual(scenario.points[8].end_balance_rp, exp["day_8_end_balance_rp"])
                self.assertEqual(
                    sum(p.income_rp for p in scenario.points),
                    exp["total_income_all_scenarios_rp"],
                )

    def test_zero_safe_options_shortfall(self) -> None:
        c = self.cases["zero_safe_options_shortfall"]
        purchase = _parse_purchase(c["purchase"])
        assert purchase is not None
        res = resolve_conflicts(
            actual_balance_rp=c["actual_balance_rp"],
            reserve_rp=c["reserve_rp"],
            events=_parse_events(c["events"]),
            today=parse_date(c["today"]),
            horizon_days=c["horizon_days"],
            purchase=purchase,
            allowed_actions=tuple(c["allowed_actions"]),
        )
        exp = c["expected"]
        self.assertEqual(len(res.options), exp["options_count"])
        self.assertEqual(res.first_breach_date, parse_date(exp["first_breach_date"]))
        self.assertEqual(res.max_shortfall_rp, exp["max_shortfall_rp"])

    def test_eight_goal_deferral_256(self) -> None:
        c = self.cases["eight_goal_deferral_256"]
        purchase = _parse_purchase(c["purchase"])
        assert purchase is not None
        res = resolve_conflicts(
            actual_balance_rp=c["actual_balance_rp"],
            reserve_rp=c["reserve_rp"],
            events=_parse_events(c["events"]),
            today=parse_date(c["today"]),
            horizon_days=c["horizon_days"],
            purchase=purchase,
            allowed_actions=tuple(c["allowed_actions"]),
        )
        exp = c["expected"]
        self.assertEqual(res.evaluated_combinations, exp["evaluated_combinations"])
        self.assertEqual(len(res.eligible_goal_ids), exp["eligible_goal_count"])
        for excluded_id in exp["excluded_eligible_ids"]:
            self.assertNotIn(excluded_id, res.eligible_goal_ids)

        self.assertGreaterEqual(len(res.options), 1)
        top = res.options[0]
        self.assertEqual(top.action_type, exp["top_action_type"])
        self.assertEqual(len(top.deferred_goal_ids), exp["top_deferred_count"])
        self.assertIn(exp["must_defer_id"], top.deferred_goal_ids)
        self.assertEqual(top.conservative_min_balance_rp, exp["top_conservative_min_balance_rp"])

    def test_zero_reserve_boundary(self) -> None:
        c = self.cases["zero_reserve_boundary"]
        today = parse_date(c["today"])
        safe_res = project_digital_twin(
            actual_balance_rp=c["actual_balance_rp"],
            reserve_rp=c["reserve_rp"],
            events=[
                AgendaEvent(
                    id="exact_zero",
                    kind="bill",
                    amount_rp=c["safe_bill_rp"],
                    due_date=today + timedelta(days=1),
                )
            ],
            today=today,
            horizon_days=c["horizon_days"],
        )
        self.assertTrue(safe_res.scenarios["conservative"].is_safe)
        self.assertEqual(safe_res.scenarios["conservative"].min_balance_rp, 0)
        self.assertEqual(safe_res.scenarios["conservative"].max_shortfall_rp, 0)

        breach_res = project_digital_twin(
            actual_balance_rp=c["actual_balance_rp"],
            reserve_rp=c["reserve_rp"],
            events=[
                AgendaEvent(
                    id="minus_one",
                    kind="bill",
                    amount_rp=c["breach_bill_rp"],
                    due_date=today + timedelta(days=1),
                )
            ],
            today=today,
            horizon_days=c["horizon_days"],
        )
        self.assertFalse(breach_res.scenarios["conservative"].is_safe)
        self.assertEqual(breach_res.scenarios["conservative"].min_balance_rp, -1)
        self.assertEqual(breach_res.scenarios["conservative"].max_shortfall_rp, 1)


if __name__ == "__main__":
    unittest.main()
