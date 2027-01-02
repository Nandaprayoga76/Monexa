"""Pengujian unit untuk mesin keuangan deterministik (F01, RRULE, target, dan kelayakan)."""

from __future__ import annotations

import unittest
from datetime import date, timedelta

from engine import (
    AgendaEvent,
    PurchaseCandidate,
    RepeatRule,
    SavingsGoal,
    Transaction,
    calculate_actual_balance,
    compute_safe_to_spend,
    evaluate_goal_feasibility,
    expand_agenda_occurrences,
    parse_repeat_rule,
    project_digital_twin,
    resolve_conflicts,
)

H = date(2026, 12, 27)


def _f01_events() -> list[AgendaEvent]:
    return [
        AgendaEvent(id="rent", kind="bill", amount_rp=350_000, due_date=H + timedelta(days=1), priority=5),
        AgendaEvent(id="honor", kind="income_uncertain", amount_rp=300_000, due_date=H + timedelta(days=2)),
    ]


class EngineTests(unittest.TestCase):
    def test_actual_balance_only_uses_realized_transactions_with_as_of(self) -> None:
        txs = [
            Transaction(tx_type="income", amount_rp=150_000, tx_date=H),
            Transaction(tx_type="expense", amount_rp=50_000, tx_date=H),
            Transaction(tx_type="income", amount_rp=999_000, tx_date=H + timedelta(days=1)),
        ]
        self.assertEqual(calculate_actual_balance(400_000, txs, as_of=H), 500_000)
        self.assertEqual(calculate_actual_balance(400_000, txs), 1_499_000)

    def test_f01_buy_200k_today_matrix(self) -> None:
        result = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
        )
        cons = result.scenarios["conservative"]
        sched = result.scenarios["scheduled"]
        delayed = result.scenarios["delayed"]

        # Akhir H, H+1, H+2 pada skenario conservative (tanpa honor)
        self.assertEqual(cons.points[0].end_balance_rp, 300_000)
        self.assertEqual(cons.points[1].end_balance_rp, -50_000)
        self.assertEqual(cons.points[2].end_balance_rp, -50_000)
        self.assertEqual(cons.first_breach_date, H + timedelta(days=1))
        self.assertEqual(cons.first_breach_balance_rp, -50_000)
        self.assertEqual(cons.max_shortfall_rp, 150_000)

        # Skenario scheduled memasukkan honor Rp300rb pada H+2
        self.assertEqual(sched.points[0].end_balance_rp, 300_000)
        self.assertEqual(sched.points[1].end_balance_rp, -50_000)
        self.assertEqual(sched.points[2].end_balance_rp, 250_000)
        self.assertEqual(sched.first_breach_date, H + timedelta(days=1))

        # Skenario delayed menggeser honor Rp300rb sejauh +7 hari (ke H+9)
        self.assertEqual(delayed.points[8].end_balance_rp, -50_000)
        self.assertEqual(delayed.points[9].end_balance_rp, 250_000)

    def test_f01_cap_50k_today_is_exact_reserve_safe(self) -> None:
        result = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=50_000, purchase_date=H),
        )
        cons = result.scenarios["conservative"]
        sched = result.scenarios["scheduled"]

        # Nilai tepat == reserve_rp (100_000) harus dianggap aman.
        self.assertEqual(cons.points[0].end_balance_rp, 450_000)
        self.assertEqual(cons.points[1].end_balance_rp, 100_000)
        self.assertEqual(cons.points[2].end_balance_rp, 100_000)
        self.assertTrue(cons.is_safe)
        self.assertEqual(cons.max_shortfall_rp, 0)
        self.assertEqual(sched.points[2].end_balance_rp, 400_000)

    def test_f01_resolver_recommends_cap_50k_first_and_includes_wait(self) -> None:
        res = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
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
        # delay_7 menaruh Rp200rb pada H+7 dengan saldo conservative -50rb sehingga wajib gugur.
        self.assertNotIn("delay_7", [o.action_type for o in res.options])
        wait_opts = [o for o in res.options if o.action_type == "wait"]
        self.assertEqual(len(wait_opts), 1)
        self.assertEqual(wait_opts[0].purchase_amount_rp, 0)
        self.assertEqual(wait_opts[0].to_dict()["purchase_amount_rp"], 0)
        self.assertEqual(wait_opts[0].conservative_min_balance_rp, 150_000)
        self.assertEqual(res.baseline.actual_balance_rp, 500_000)

    def test_include_safe_cap_when_purchase_already_safe(self) -> None:
        res = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=30_000, purchase_date=H),
            include_safe_cap=True,
        )
        actions = [o.action_type for o in res.options]
        self.assertIn("keep", actions)
        self.assertIn("cap", actions)
        self.assertNotIn("wait", actions)
        cap_opt = next(o for o in res.options if o.action_type == "cap")
        self.assertEqual(cap_opt.purchase_amount_rp, 30_000)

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
        self.assertIn("g0", top.deferred_goal_ids)
        self.assertGreaterEqual(top.conservative_min_balance_rp, 100_000)

    def test_rejection_penalties_rerank_options(self) -> None:
        res_default = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
        )
        self.assertEqual(res_default.options[0].action_type, "cap")

        res_penalized = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
            purchase=PurchaseCandidate(amount_rp=200_000, purchase_date=H),
            rejection_penalties={"cap": 2},
        )
        self.assertEqual(res_penalized.options[0].action_type, "delay_14")

    def test_compute_safe_to_spend_respects_active_cap(self) -> None:
        baseline = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
        )
        self.assertEqual(compute_safe_to_spend(baseline), 50_000)
        self.assertEqual(compute_safe_to_spend(baseline, active_cap_rp=20_000), 20_000)
        self.assertEqual(compute_safe_to_spend(baseline, active_cap_rp=80_000), 50_000)

        deficit = project_digital_twin(
            actual_balance_rp=200_000,
            reserve_rp=100_000,
            events=_f01_events(),
            today=H,
            horizon_days=14,
        )
        self.assertEqual(compute_safe_to_spend(deficit, active_cap_rp=50_000), 0)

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
        with self.assertRaises(ValueError):
            SavingsGoal(id="g1", target_rp=100_000, saved_rp=120_000, due_date=H)
        with self.assertRaises(ValueError):
            SavingsGoal(id="g2", target_rp=100_000, saved_rp=0, due_date=None)
        with self.assertRaises(ValueError):
            RepeatRule(preset="custom", freq="weekly", interval=True)  # type: ignore[arg-type]


class RepeatRuleAndSavingsGoalTests(unittest.TestCase):
    def test_repeat_rule_serialization_and_parse(self) -> None:
        rule = RepeatRule(
            preset="custom",
            freq="weekly",
            interval=2,
            by_day=(5, 1, 3, 1),
            end_type="until",
            until=date(2027, 2, 28),
        )
        self.assertEqual(rule.by_day, (1, 3, 5))
        raw = rule.to_dict()
        self.assertEqual(raw["by_day"], [1, 3, 5])
        self.assertEqual(raw["until"], "2027-02-28")
        self.assertEqual(RepeatRule.from_dict(raw), rule)
        self.assertEqual(parse_repeat_rule("biweekly").preset, "biweekly")

    def test_weekdays_biweekly_yearly_and_clamping(self) -> None:
        # 2026-12-26 adalah Sabtu; weekdays dimulai Senin 2026-12-28.
        ev_weekdays = AgendaEvent(
            id="commute",
            kind="essential",
            amount_rp=20_000,
            due_date=date(2026, 12, 26),
            repeat_rule=RepeatRule(preset="weekdays", end_type="count", count=6),
        )
        occs = expand_agenda_occurrences(ev_weekdays, date(2026, 12, 26), date(2027, 1, 31))
        self.assertEqual(
            [o.due_date for o in occs],
            [
                date(2026, 12, 28),
                date(2026, 12, 29),
                date(2026, 12, 30),
                date(2026, 12, 31),
                date(2027, 1, 1),
                date(2027, 1, 4),
            ],
        )

        # Biweekly dengan end_type="until"
        ev_biweekly = AgendaEvent(
            id="laundry",
            kind="bill",
            amount_rp=30_000,
            due_date=date(2027, 1, 1),
            repeat_rule=RepeatRule(preset="biweekly", end_type="until", until=date(2027, 1, 30)),
        )
        bw = expand_agenda_occurrences(ev_biweekly, date(2027, 1, 1), date(2027, 3, 1))
        self.assertEqual(
            [o.due_date for o in bw],
            [date(2027, 1, 1), date(2027, 1, 15), date(2027, 1, 29)],
        )

        # Monthly clamping Jan 31 -> Feb 28 (2027 non-kabisat) -> Mar 31
        ev_monthly = AgendaEvent(
            id="rent_m",
            kind="bill",
            amount_rp=100_000,
            due_date=date(2027, 1, 31),
            repeat_rule=RepeatRule(preset="monthly", end_type="count", count=3),
        )
        m_occs = expand_agenda_occurrences(ev_monthly, date(2027, 1, 1), date(2027, 5, 1))
        self.assertEqual(
            [o.due_date for o in m_occs],
            [date(2027, 1, 31), date(2027, 2, 28), date(2027, 3, 31)],
        )

        # Yearly leap-day clamping Feb 29 2024 -> Feb 28 2025 -> Feb 28 2028 (2028 kabisat = Feb 29)
        ev_yearly = AgendaEvent(
            id="annual",
            kind="bill",
            amount_rp=50_000,
            due_date=date(2024, 2, 29),
            repeat_rule=RepeatRule(preset="yearly", end_type="count", count=5),
        )
        y_occs = expand_agenda_occurrences(ev_yearly, date(2024, 1, 1), date(2030, 1, 1))
        self.assertEqual(
            [o.due_date for o in y_occs],
            [
                date(2024, 2, 29),
                date(2025, 2, 28),
                date(2026, 2, 28),
                date(2027, 2, 28),
                date(2028, 2, 29),
            ],
        )

    def test_custom_interval_by_day_and_realized_dates_skip(self) -> None:
        ev = AgendaEvent(
            id="gym",
            kind="bill",
            amount_rp=25_000,
            due_date=date(2027, 1, 4),  # Senin (dow=1)
            repeat_rule=RepeatRule(
                preset="custom",
                freq="weekly",
                interval=2,
                by_day=(1, 4),  # Senin & Kamis setiap 2 minggu
                end_type="count",
                count=4,
            ),
            realized_dates=(date(2027, 1, 4),),
        )
        occs = expand_agenda_occurrences(
            ev,
            date(2027, 1, 1),
            date(2027, 2, 28),
            realized_dates=(date(2027, 1, 18),),
        )
        self.assertEqual(
            [(o.due_date, o.realized) for o in occs],
            [
                (date(2027, 1, 4), True),
                (date(2027, 1, 7), False),
                (date(2027, 1, 18), True),
                (date(2027, 1, 21), False),
            ],
        )

        # Pastikan realisasi satu siklus tidak menghapus siklus berikutnya di proyeksi.
        twin = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=[ev],
            today=date(2027, 1, 4),
            horizon_days=30,
        )
        cons = twin.scenarios["conservative"]
        self.assertEqual(cons.points[0].outflow_rp, 0)  # 2027-01-04 sudah lunas
        self.assertEqual(cons.points[3].outflow_rp, 25_000)  # 2027-01-07
        self.assertEqual(cons.points[14].outflow_rp, 25_000)  # 2027-01-18 belum lunas di ev
        self.assertEqual(cons.points[17].outflow_rp, 25_000)  # 2027-01-21

    def test_savings_goal_unfunded_projection_and_deferred_until(self) -> None:
        goals = [
            SavingsGoal(id="laptop", target_rp=500_000, saved_rp=300_000, due_date=H + timedelta(days=2), priority=2),
            SavingsGoal(id="done", target_rp=100_000, saved_rp=100_000, due_date=H + timedelta(days=1), priority=1),
            SavingsGoal(
                id="deferred",
                target_rp=200_000,
                saved_rp=0,
                due_date=H + timedelta(days=1),
                priority=1,
                deferred_until=H + timedelta(days=10),
            ),
            SavingsGoal(
                id="overdue_active",
                target_rp=80_000,
                saved_rp=30_000,
                due_date=H - timedelta(days=2),
                priority=3,
            ),
            SavingsGoal(
                id="overdue_deferred",
                target_rp=80_000,
                saved_rp=0,
                due_date=H - timedelta(days=3),
                priority=3,
                deferred_until=H,
            ),
        ]
        twin = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=[],
            goals=goals,
            today=H,
            horizon_days=14,
        )
        cons = twin.scenarios["conservative"]
        # overdue_active (50rb) + overdue_deferred (geser ke H = 80rb) -> 130rb di hari H.
        self.assertEqual(cons.points[0].outflow_rp, 130_000)
        self.assertEqual(cons.points[1].outflow_rp, 0)  # done + deferred digeser ke H+10
        self.assertEqual(cons.points[2].outflow_rp, 200_000)  # laptop sisa 200rb
        self.assertEqual(cons.points[10].outflow_rp, 200_000)  # deferred muncul di H+10
        self.assertEqual(cons.min_balance_rp, -30_000)

    def test_qa_engine_regressions(self) -> None:
        from engine import evaluate_goal_feasibility, has_overdue_unpaid_occurrence, is_scheduled_occurrence

        # #4: evaluate_goal_feasibility tidak boleh OverflowError saat surplus harian sangat kecil.
        huge_goal = SavingsGoal(
            id="huge",
            target_rp=(1 << 62),
            saved_rp=0,
            due_date=H + timedelta(days=30),
            priority=3,
        )
        tiny_surplus_tx = Transaction(tx_type="income", amount_rp=14, tx_date=H, category="honor")
        feas = evaluate_goal_feasibility(
            goals=[huge_goal],
            transactions=[tiny_surplus_tx],
            events=[],
            today=H,
            lookback_days=14,
        )
        self.assertIsNone(feas.items[0].projected_completion_date)

        # #5: tagihan daily > 500 hari lalu tetap diproyeksikan dalam horizon 14/30 hari.
        old_daily = AgendaEvent(
            id="old-daily",
            kind="bill",
            amount_rp=10_000,
            due_date=H - timedelta(days=700),
            priority=3,
            repeat_rule=RepeatRule(preset="daily"),
        )
        daily_occs = expand_agenda_occurrences(
            old_daily,
            range_start=H,
            range_end=H + timedelta(days=13),
            include_overdue=True,
        )
        # 1 tunggakan terbaru (H-1) + 14 kemunculan dalam horizon.
        self.assertEqual(len(daily_occs), 15)
        self.assertEqual(daily_occs[0].due_date, H - timedelta(days=1))
        self.assertEqual(daily_occs[1].due_date, H)
        self.assertEqual(daily_occs[-1].due_date, H + timedelta(days=13))

        # #7a: tagihan monthly+ membawa seluruh tunggakan belum lunas; weekly/daily maks 1.
        unpaid_monthly = AgendaEvent(
            id="monthly-overdue",
            kind="bill",
            amount_rp=100_000,
            due_date=date(2026, 9, 10),
            priority=5,
            repeat_rule=RepeatRule(preset="monthly"),
        )
        monthly_occs = expand_agenda_occurrences(
            unpaid_monthly,
            range_start=date(2026, 12, 15),
            range_end=date(2027, 1, 15),
            realized_dates=(date(2026, 10, 10),),
            include_overdue=True,
        )
        overdue_dates = [o.due_date for o in monthly_occs if o.due_date < date(2026, 12, 15)]
        self.assertEqual(overdue_dates, [date(2026, 9, 10), date(2026, 11, 10), date(2026, 12, 10)])

        # #6: validasi occurrence_date terhadap jadwal pengulangan.
        self.assertTrue(is_scheduled_occurrence(unpaid_monthly, date(2026, 12, 10)))
        self.assertFalse(is_scheduled_occurrence(unpaid_monthly, date(2026, 12, 11)))

        # #7c: deteksi tunggakan income_uncertain berulang selain due_date awal.
        recurring_income = AgendaEvent(
            id="inc-rec",
            kind="income_uncertain",
            amount_rp=300_000,
            due_date=date(2026, 11, 10),
            priority=2,
            repeat_rule=RepeatRule(preset="monthly"),
            realized_dates=(date(2026, 11, 10),),
        )
        self.assertTrue(has_overdue_unpaid_occurrence(recurring_income, date(2026, 12, 15)))
        self.assertFalse(
            has_overdue_unpaid_occurrence(
                recurring_income,
                date(2026, 12, 15),
                realized_dates=(date(2026, 12, 10),),
            )
        )

        # #7b: target deferred_until=H+14 tetap muncul di horizon 30/60/90 hari.
        deferred_goal = SavingsGoal(
            id="def30",
            target_rp=150_000,
            saved_rp=0,
            due_date=H + timedelta(days=2),
            priority=2,
            deferred_until=H + timedelta(days=14),
        )
        twin_14 = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=[],
            goals=[deferred_goal],
            today=H,
            horizon_days=14,
        )
        twin_30 = project_digital_twin(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=[],
            goals=[deferred_goal],
            today=H,
            horizon_days=30,
        )
        self.assertEqual(sum(p.outflow_rp for p in twin_14.scenarios["conservative"].points), 0)
        self.assertEqual(twin_30.scenarios["conservative"].points[14].outflow_rp, 150_000)

    def test_baseline_deficit_recovery_with_savings_goals(self) -> None:
        events = [AgendaEvent(id="rent", kind="bill", amount_rp=300_000, due_date=H + timedelta(days=1), priority=5)]
        goals = [
            SavingsGoal(id="fun", target_rp=200_000, saved_rp=50_000, due_date=H + timedelta(days=2), priority=1),
            SavingsGoal(id="camera", target_rp=100_000, saved_rp=0, due_date=H + timedelta(days=3), priority=3),
        ]
        # Saldo 500rb, sewa 300rb -> sisa 200rb. Dua target sisa 150rb + 100rb = 250rb -> defisit -50rb (shortfall 150rb).
        res = resolve_conflicts(
            actual_balance_rp=500_000,
            reserve_rp=100_000,
            events=events,
            goals=goals,
            today=H,
            horizon_days=14,
            purchase=None,
        )
        self.assertFalse(res.baseline.scenarios["conservative"].is_safe)
        self.assertEqual(res.max_shortfall_rp, 150_000)
        self.assertGreaterEqual(len(res.options), 1)
        top = res.options[0]
        self.assertEqual(top.action_type, "keep")
        self.assertEqual(top.purchase_amount_rp, 0)
        self.assertEqual(top.deferred_goal_ids, ("fun",))
        self.assertEqual(top.conservative_min_balance_rp, 100_000)


class GoalFeasibilityTests(unittest.TestCase):
    def test_all_five_verdicts_and_category_cut_suggestion(self) -> None:
        txs = [
            Transaction(tx_type="income", amount_rp=1_400_000, tx_date=H - timedelta(days=5), category="gaji"),
            Transaction(tx_type="expense", amount_rp=420_000, tx_date=H - timedelta(days=4), category="tagihan"),
            Transaction(tx_type="expense", amount_rp=560_000, tx_date=H - timedelta(days=3), category="makan"),
            Transaction(tx_type="expense", amount_rp=280_000, tx_date=H - timedelta(days=2), category="hiburan"),
        ]
        # lookback=14 -> income=1.400.000, expense=1.260.000, net=140.000 -> surplus=10.000/hari.
        events = [
            AgendaEvent(id="wifi", kind="bill", amount_rp=150_000, due_date=H + timedelta(days=5)),
        ]
        goals = [
            SavingsGoal(id="g_done", title="Selesai", target_rp=100_000, saved_rp=100_000, due_date=H + timedelta(days=10)),
            SavingsGoal(id="g_ok", title="Feasible", target_rp=100_000, saved_rp=0, due_date=H + timedelta(days=10)),
            SavingsGoal(id="g_tight", title="Tight", target_rp=140_000, saved_rp=0, due_date=H + timedelta(days=10)),
            SavingsGoal(id="g_hard", title="Impossible", target_rp=500_000, saved_rp=0, due_date=H + timedelta(days=10)),
        ]
        summary = evaluate_goal_feasibility(
            goals=goals,
            transactions=txs,
            events=events,
            today=H,
            lookback_days=14,
        )
        self.assertEqual(summary.avg_daily_income_rp, 100_000)
        self.assertEqual(summary.avg_daily_expense_rp, 90_000)
        self.assertEqual(summary.avg_daily_net_surplus_rp, 10_000)
        self.assertEqual(summary.recurring_obligation_30d_rp, 150_000)
        # Kategori tetap ("tagihan") tidak boleh masuk top discretionary.
        top_cats = [c["category"] for c in summary.top_discretionary_categories]
        self.assertEqual(top_cats, ["makan", "hiburan"])

        by_id = {item.goal_id: item for item in summary.items}
        self.assertEqual(by_id["g_done"].verdict, "achieved")
        self.assertEqual(by_id["g_done"].projected_completion_date, H)
        self.assertEqual(by_id["g_ok"].verdict, "feasible")
        self.assertEqual(by_id["g_ok"].daily_gap_rp, 0)
        self.assertEqual(by_id["g_tight"].verdict, "tight")
        self.assertEqual(by_id["g_tight"].daily_gap_rp, 4_000)
        self.assertEqual(by_id["g_tight"].weekly_gap_rp, 28_000)
        self.assertEqual(by_id["g_tight"].top_cut_category, "makan")
        self.assertEqual(by_id["g_tight"].suggested_weekly_cut_rp, 28_000)
        self.assertEqual(by_id["g_hard"].verdict, "impossible_at_current_habit")
        self.assertEqual(by_id["g_hard"].projected_completion_date, H + timedelta(days=50))
        # Kategori makan 560rb/14h = 280rb/minggu; saran potong dibatasi sebesar rate mingguan kategori.
        self.assertEqual(by_id["g_hard"].suggested_weekly_cut_rp, 280_000)

        # Verdict insufficient_data ketika tidak ada transaksi & tidak ada pemasukan tetap.
        empty_summary = evaluate_goal_feasibility(
            goals=[SavingsGoal(id="g_new", title="Baru", target_rp=300_000, due_date=H + timedelta(days=30))],
            transactions=[],
            events=[],
            today=H,
            lookback_days=14,
        )
        self.assertEqual(empty_summary.items[0].verdict, "insufficient_data")


if __name__ == "__main__":
    unittest.main()
