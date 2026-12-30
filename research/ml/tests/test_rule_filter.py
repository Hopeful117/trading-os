import contextlib
import io
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

import numpy as np
import pandas as pd

from plan_bench import bench, experiment, prices, rule_filter
from plan_bench.__main__ import main
from plan_bench.experiment import Market, Rule
from plan_bench.journal import Journal
from plan_bench.simulate import Bench
from plan_bench_prices import candles

RULES = Path(__file__).parents[1] / "plans" / "first-filter.json"


def invented_trades(advantage: float, count: int = 4000, weeks: int = 200, seed: int = 0):
    """Half of the trades are better and half are worse. Only the volatility says which ones."""
    random = np.random.default_rng(seed)
    facts = random.normal(size=(count, len(rule_filter.FACTS)))
    better = facts[:, rule_filter.FACTS.index("volatility_change")] > 0
    wins = random.random(count) < 1 / 3 + np.where(better, advantage, -advantage) / 3
    minutes = np.sort(random.integers(0, weeks * 7 * 24 * 60, count))
    trades = pd.DataFrame({
        "at": np.datetime64("2020-01-06", "ns") + minutes * np.timedelta64(1, "m"),
        "idea": random.choice(["A", "B"], count), "net": np.where(wins, 2.0, -1.0) - 0.05})
    trades["gross"], trades["week"] = trades.net + 0.05, minutes // (7 * 24 * 60)
    return trades, facts


class RuleFilterTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rules = experiment.read(RULES)
        cls.random = {"eurusd": candles(1), "gbpusd": candles(2)}

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.journal = Journal(self.folder / "journal.jsonl")

    def test_finds_an_advantage_hidden_in_the_facts(self):
        found = rule_filter.study(*invented_trades(0.3), 24)
        self.assertEqual("WORTH_A_FINAL_CHECK", rule_filter.decide(found, found["chance"] * 44))
        self.assertGreater(found["net"], found["allNet"] + 0.15)
        self.assertLess(found["chanceWithMixedFacts"], 0.01)

        nothing = rule_filter.study(*invented_trades(0.0), 24)
        self.assertNotEqual("WORTH_A_FINAL_CHECK", rule_filter.decide(nothing, nothing["chance"]))

    def test_an_advantage_of_every_trade_is_not_a_merit_of_the_filter(self):
        trades, facts = invented_trades(0.0)
        found = rule_filter.study(trades.assign(net=trades.net + 0.4), facts, 24)
        self.assertLess(found["chance"], 0.001)
        self.assertGreater(found["chanceWithMixedFacts"], 0.05)
        self.assertEqual("NO_ADVANTAGE", rule_filter.decide(found, found["chance"]))

    def test_learns_from_closed_trades_only(self):
        trades, _ = invented_trades(0.0)
        opened = trades["at"].to_numpy()
        blocks = rule_filter._blocks(trades, np.timedelta64(24, "h"))
        self.assertGreater(len(blocks), 40)
        for past, following in blocks:
            start = pd.Timestamp(opened[following].min()).to_period("W-SUN").start_time
            self.assertEqual(0, start.dayofweek)
            self.assertLessEqual(opened[past].max() + np.timedelta64(24, "h"), start.to_datetime64())
        together = np.concatenate([following for _, following in blocks])
        self.assertEqual(len(together), len(set(together)))

    def test_later_results_never_change_an_earlier_choice(self):
        trades, facts = invented_trades(0.3)
        ideas = pd.get_dummies(trades["idea"]).to_numpy(float)
        blocks = rule_filter._blocks(trades, np.timedelta64(24, "h"))
        net = trades.net.to_numpy()
        middle = blocks[20][1].min()
        changed, changed_facts = net.copy(), facts.copy()
        changed[middle:] *= -5
        changed_facts[blocks[20][1].max() + 1:] += 7
        first = rule_filter._kept(facts, ideas, net, blocks)
        second = rule_filter._kept(changed_facts, ideas, changed, blocks)
        end = blocks[20][1].max() + 1
        np.testing.assert_array_equal(first[:end], second[:end])
        self.assertFalse(np.array_equal(first[end:], second[end:]))

    def test_facts_never_use_a_later_price_and_follow_the_side(self):
        frame = self.random["eurusd"]
        rule = Rule("BREAKOUT_24H_V1", 3, 2, 24)
        whole = Bench(frame, prices.hourly(frame), Market(0.0001, 1.0))
        trades = whole.trades(rule)
        expected = rule_filter.facts(whole, trades)
        self.assertTrue(np.isfinite(expected).all())
        end = len(trades) // 2
        until = pd.Timestamp(trades["at"].iloc[end], tz="UTC")
        cut = frame[frame.index < until]
        short = Bench(cut, prices.hourly(cut), Market(0.0001, 1.0))
        np.testing.assert_allclose(expected[:end + 1], rule_filter.facts(short, trades.iloc[:end + 1]))
        other = rule_filter.facts(whole, trades.assign(side=-trades.side))
        moves = rule_filter.TOWARDS_THE_TRADE
        np.testing.assert_allclose(expected[:, moves], -other[:, moves])

    def test_counts_as_an_attempt_and_gives_the_same_result_twice(self):
        bench.run(experiment.read(RULES.with_name("first-rules.json")), self.random, self.journal)
        first = bench.run_filters(self.rules, self.random, self.journal)
        self.assertEqual(first, bench.run_filters(self.rules, self.random, self.journal))
        self.assertEqual(44, first["attempts"])
        self.assertEqual(44, len(Journal(self.journal.path).tried()))
        self.assertEqual(2, len(first["rules"]))
        self.assertNotIn("WORTH_A_FINAL_CHECK", {rule["verdict"] for rule in first["rules"]})

    def test_the_final_part_never_changes_a_filter(self):
        rules = replace(self.rules, final_from=pd.Timestamp("2023-12-01T00:00:00Z"))
        changed = {name: value.copy() for name, value in self.random.items()}
        for value in changed.values():
            value.loc["2023-12-01":] *= 3
        self.assertEqual(bench.run_filters(rules, self.random, self.journal),
                         bench.run_filters(rules, changed, self.journal))

    def test_too_few_trades_give_no_verdict(self):
        trades, facts = invented_trades(0.0, count=30, weeks=10)
        result = rule_filter.study(trades, facts, 24)
        self.assertEqual((0, 0), (result["trades"], result["allTrades"]))
        self.assertEqual("NOT_ENOUGH_DATA", rule_filter.decide(result, result["chance"]))

    def test_command(self):
        for name, value in self.random.items():
            value.rename_axis("timestamp").to_csv(self.folder / f"{name}.csv")
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = main(["filter", "--rules", str(RULES), "--prices", str(self.folder),
                         "--journal", str(self.journal.path)])
        self.assertEqual(0, code)
        self.assertEqual(2, output.getvalue().count("Trades gardés sur"))


if __name__ == "__main__":
    unittest.main()
