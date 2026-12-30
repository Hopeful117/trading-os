import contextlib
import io
import json
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

import numpy as np
import pandas as pd

from plan_bench import bench, experiment, prices, verdict
from plan_bench import spreads as spread_files
from plan_bench.__main__ import main
from plan_bench.experiment import Market, Rule
from plan_bench.ideas import IDEAS
from plan_bench.journal import Journal
from plan_bench.prices import InputError
from plan_bench.simulate import Bench
from plan_bench.spreads import Spreads
from plan_bench_prices import candles

RULES = Path(__file__).parents[1] / "plans" / "first-rules.json"


class PlanBenchTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.journal = Journal(self.folder / "journal.jsonl")

    @classmethod
    def setUpClass(cls):
        cls.rules = experiment.read(RULES)
        cls.random = {"eurusd": candles(1), "gbpusd": candles(2)}
        cls.moving = {"eurusd": candles(1, 100, 0.0002), "gbpusd": candles(2, 100, 0.0002)}

    def test_random_prices_give_no_advantage_and_the_same_result_twice(self):
        first = bench.run(self.rules, self.random, self.journal)
        second = bench.run(self.rules, self.random, self.journal)
        self.assertEqual(first, second)
        self.assertEqual(42, first["attempts"])
        self.assertNotIn("WORTH_A_FINAL_CHECK", {rule["verdict"] for rule in first["rules"]})

    def test_finds_a_known_advantage_then_judges_it_once(self):
        rules = replace(self.rules, final_from=pd.Timestamp("2024-01-01T00:00:00Z"))
        found = [rule for rule in bench.run(rules, self.moving, self.journal)["rules"]
                 if rule["verdict"] == "WORTH_A_FINAL_CHECK"]
        self.assertIn("BREAKOUT_24H_V1", {rule["rule"].split()[0] for rule in found})
        chosen = next(rule["id"] for rule in found if rule["rule"].startswith("BREAKOUT_24H_V1"))
        with self.assertRaisesRegex(InputError, "weeks"):
            bench.judge(rules, chosen, {name: value[:"2024-03-01"] for name, value in self.moving.items()}, self.journal)
        final = bench.judge(rules, chosen, self.moving, self.journal)
        self.assertEqual("PROVEN", final["rule"]["verdict"])
        with self.assertRaisesRegex(InputError, "already"):
            bench.judge(rules, chosen, self.moving, Journal(self.journal.path))

    def test_refuses_to_judge_a_rule_that_did_not_pass(self):
        entry = bench.run(self.rules, self.random, self.journal)
        with self.assertRaisesRegex(InputError, "did not pass"):
            bench.judge(self.rules, entry["rules"][0]["id"], self.random, self.journal)

    def test_the_final_part_never_changes_a_run(self):
        rules = replace(self.rules, final_from=pd.Timestamp("2023-12-01T00:00:00Z"))
        changed = {}
        for name, value in self.random.items():
            changed[name] = value.copy()
            changed[name].loc["2023-12-01":] *= 3
        self.assertEqual(bench.run(rules, self.random, self.journal), bench.run(rules, changed, self.journal))

    def test_ideas_never_use_a_later_price(self):
        hours = prices.hourly(self.random["eurusd"])
        for name, idea in IDEAS.items():
            whole = idea(hours)
            self.assertTrue(np.any(whole != 0), name)
            for end in (700, 1501, 3333):
                np.testing.assert_array_equal(whole[:end], idea(hours[:end]), name)

    def test_every_attempt_makes_the_verdict_stricter(self):
        self.assertEqual([0.03, 0.04], verdict.adjusted([0.01, 0.02], 3))
        self.assertEqual([1.0], verdict.adjusted([0.03], 100))
        self.assertEqual([0.02, 0.02], verdict.adjusted([0.01, 0.02], 2))

    def _one_trade(self, after: list[tuple[float, float, float, float]], side: int = 1, target: float = 2.0):
        """Flat hours, then the given ones. The risk is 0.0020: twice the ATR of 0.0010."""
        times = pd.date_range("2023-03-06", periods=600 + len(after) + 30, freq="1h", tz="UTC")
        flat = (1.1, 1.1005, 1.0995, 1.1)
        rows = [flat] * 600 + after + [(after[-1][3],) * 4] * 30
        frame = pd.DataFrame(rows, columns=prices.COLUMNS, index=times)
        machine = Bench(frame, prices.hourly(frame), Market(0.0001, 1.0))
        machine.signals["TEST"] = np.where(np.arange(len(frame)) == 599, side, 0)
        # The invented hours also cover weekends. Only the time before Friday matters here.
        machine.left[:] = 100
        return machine.trades(Rule("TEST", 2.0, target, 24)).iloc[0]

    def test_results_in_r_after_costs(self):
        reached = self._one_trade([(1.1, 1.1045, 1.0995, 1.104)])
        self.assertAlmostEqual(2.0, reached.gross)
        self.assertAlmostEqual(2.0 - 1 / 20, reached.net)
        self.assertAlmostEqual(2.0, self._one_trade([(1.1, 1.1005, 1.0955, 1.096)], side=-1).gross)
        self.assertAlmostEqual(-1.0, self._one_trade([(1.1, 1.1005, 1.0975, 1.098)]).gross)

    def test_keeps_the_worst_case_when_the_order_is_unknown(self):
        self.assertAlmostEqual(-1.0, self._one_trade([(1.1, 1.1050, 1.0970, 1.1)]).gross)
        jump = self._one_trade([(1.1, 1.1005, 1.0995, 1.1), (1.096, 1.0965, 1.0955, 1.096)])
        self.assertAlmostEqual(-2.0, jump.gross)

    def test_closes_after_the_maximum_time(self):
        slow = self._one_trade([(1.1, 1.1012, 1.0995, 1.101)])
        self.assertAlmostEqual(0.5, slow.gross)

    def test_never_keeps_a_position_during_the_weekend(self):
        machine = Bench(self.random["eurusd"], prices.hourly(self.random["eurusd"]), Market(0.0001, 1.0))
        machine.signals["TEST"] = np.ones(len(machine.hours), int)
        trades = machine.trades(Rule("TEST", 50, 50, 24))
        opened = pd.DatetimeIndex(trades["at"]).tz_localize("UTC").tz_convert("America/New_York")
        self.assertGreater(len(trades), 100)
        self.assertFalse(((opened.dayofweek == 4) & (opened.hour > 13)).any())
        self.assertFalse((opened.dayofweek == 5).any())
        self.assertFalse(opened.hour.isin([17, 18]).any())
        self.assertTrue(((opened.dayofweek == 6) & (opened.hour >= 19)).any())
        self.assertTrue((trades["at"].diff().dropna() >= pd.Timedelta(hours=3)).all())

    def spread_outcome(self, side, rows, average=0.0001, maximum=0.0016, target=2):
        frame = pd.DataFrame(rows, columns=["open", "high", "low", "close"],
                             index=pd.date_range("2026-01-06T21:00:00Z", periods=len(rows), freq="1h"))
        by_hour = np.zeros(24), np.zeros(24)
        by_hour[0][17], by_hour[1][17] = average, maximum
        machine = Bench(frame, prices.hourly(frame), Market(0.0001, 1.0, 0.5), Spreads(*by_hour, 5))
        self.assertEqual(0.5, machine.cost)
        return machine._outcome(0, len(rows), side, 0.0015, target)

    def test_the_spread_of_the_pause_reaches_the_stop_of_a_sale_only(self):
        # 16:00, 17:00 and 18:00 in New York. The price does not move.
        calm = [(1.1, 1.1, 1.1, 1.1)] * 3
        self.assertEqual((-1.0, 1), self.spread_outcome(-1, calm))
        self.assertEqual((0.0, 2), self.spread_outcome(1, calm))
        self.assertEqual((0.0, 2), self.spread_outcome(-1, calm, maximum=0.0014))

    def test_a_sale_pays_the_spread_when_it_closes(self):
        falling = [(1.1, 1.1, 1.1, 1.1), (1.1, 1.1, 1.09705, 1.0985)]
        # The BID passes the target, but the ASK does not.
        result, last = self.spread_outcome(-1, falling, maximum=0.0002)
        self.assertEqual(1, last)
        self.assertAlmostEqual((0.0015 - 0.0001) / 0.0015, result)

    def test_reads_the_spreads_of_market_data(self):
        hours = [{"hour": hour, "days": 3 + hour, "averageSpread": 0.0001, "usualMaximumSpread": 0.0002,
                  "largestSpread": 0.0003} for hour in range(24)]
        path = self.folder / "eurusd.json"

        def write(items, zone="America/New_York"):
            path.write_text(json.dumps({"marketId": "x", "timeZone": zone, "hours": items}))

        write(hours)
        known = spread_files.load(self.folder, "eurusd")
        self.assertEqual((24, 3), (len(known.average), known.fewest_days))
        entry = bench.run(self.rules, self.random, self.journal, {"eurusd": known, "gbpusd": known})
        self.assertEqual({"eurusd": 0.9, "gbpusd": 0.9}, entry["costPips"])
        self.assertEqual(3, entry["spreadByHour"]["eurusd"]["fewestDays"])
        for items, zone in ((hours[1:], "America/New_York"), (hours, "UTC"),
                            ([{**hours[0], "averageSpread": 1}, *hours[1:]], "America/New_York")):
            write(items, zone)
            with self.assertRaises(InputError):
                spread_files.load(self.folder, "eurusd")

    def test_refuses_wrong_files(self):
        value = json.loads(RULES.read_text(encoding="utf-8"))
        for change in ({"finalFrom": "2026-08-01"}, {"markets": {"eurusd": {"pip": 0.0001, "costPips": 0}}},
                       {"rules": value["rules"] * 2}, {"rules": [value["rules"][0] | {"ideas": ["UNKNOWN"]}]}):
            path = self.folder / "rules.json"
            path.write_text(json.dumps(value | change), encoding="utf-8")
            with self.assertRaises(InputError):
                experiment.read(path)
        (self.folder / "eurusd.csv").write_text(
            "timestamp,open,high,low,close,volume\n2026-01-01T00:00:00Z,1.1,1.0,1.0,1.1,0\n", encoding="utf-8")
        with self.assertRaisesRegex(InputError, "coherent"):
            prices.load(self.folder, "eurusd")
        with self.assertRaisesRegex(InputError, "no price file"):
            prices.load(self.folder, "gbpusd")

    def test_command_reads_yearly_files_and_keeps_every_attempt(self):
        for name, value in self.random.items():
            for part, rows in (("2023a", value[:3000]), ("2023b", value[2900:])):
                rows.to_csv(self.folder / f"{name}-{part}.csv", date_format="%Y-%m-%dT%H:%M:%SZ")
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = main(["run", "--rules", str(RULES), "--prices", str(self.folder), "--journal", str(self.journal.path)])
        self.assertEqual(0, code)
        self.assertIn("42 règles", output.getvalue())
        self.assertEqual(42, len(Journal(self.journal.path).tried()))


if __name__ == "__main__":
    unittest.main()
