import unittest

import numpy as np
import pandas as pd

from plan_bench import conditions, prices
from plan_bench.announcements import MARKETS
from plan_bench_prices import candles

VALUES = {"p10": 0.6, "p50": 1.0, "p80": 1.5, "p90": 1.8}


def windows_of(seed: int, planted: float = 1.0, weeks: int = 300) -> pd.DataFrame:
    """Invented windows: facts drawn at random, and a noise that the hours of one week share."""
    random = np.random.default_rng(seed)
    times = pd.date_range("2020-05-04", periods=weeks * 7 * 24, freq="1h", tz="UTC")
    times = times[times.dayofweek < 5]
    parts = []
    for market in MARKETS:
        facts = {name: random.random(len(times) // 24).repeat(24) < 0.2 for name in conditions.FACTS}
        noise = random.normal(0, 0.15, weeks).repeat(5 * 24) + random.normal(0, 0.4, len(times))
        real = np.exp(noise) * np.where(facts["MONDAY"], planted, 1.0)
        parts.append(pd.DataFrame({"real": real, **VALUES, **facts, "market": market}, index=times))
    return pd.concat(parts)


def hypotheses(first: list[str], count: int) -> list[dict]:
    """The wanted facts first, then others. MONDAY, where the effect is planted, only when it is wanted."""
    others = [name for name in conditions.FACTS if name not in [*first, "MONDAY"]]
    return [{"id": f"H{number}", "facts": [name], "claim": "WIDER", "mechanism": "test"}
            for number, name in enumerate([*first, *others][:count])]


def pairs(good: int) -> list[dict]:
    """20 hypotheses of two facts, of which ``good`` hold MONDAY."""
    others = [name for name in conditions.FACTS if name != "MONDAY"]
    chosen = [["MONDAY", name] for name in others[:good]] + [[others[0], name] for name in others[1:21 - good]]
    return [{"id": f"H{number}", "facts": facts, "claim": "WIDER", "mechanism": "test"}
            for number, facts in enumerate(chosen)]


class ConditionsTest(unittest.TestCase):
    def test_without_effect_nothing_survives_and_with_one_it_is_found(self):
        obvious = hypotheses(["FRIDAY", "TUESDAY"], 8)
        quiet = conditions.judge(conditions.Data(windows_of(1)), hypotheses([], 20), obvious)
        self.assertEqual([found["id"] for found in quiet["hypotheses"] if found["survives"]], [])
        self.assertEqual(quiet["verdict"], "NOT_SHOWN")

        one = conditions.judge(conditions.Data(windows_of(1, 1.3)), hypotheses(["MONDAY"], 20), obvious)
        found = one["hypotheses"][0]
        self.assertTrue(found["survives"])
        self.assertAlmostEqual(found["factor"], 1.3, delta=0.08)
        self.assertEqual(one["newSurvivors"], ["H0"])
        self.assertEqual(conditions.best(one["hypotheses"])[0]["id"], "H0")
        # One good idea out of 20 is found, but chance finds as much: not enough to say that the LLM adds value.
        self.assertEqual(one["verdict"], "NOT_SHOWN")

        several = conditions.judge(conditions.Data(windows_of(1, 1.3)), pairs(10), obvious)
        self.assertGreater(several["shareOfRandomLotsBeaten"], 0.95)
        self.assertEqual(several["verdict"], "LLM_ADDS_VALUE")

    def test_the_claimed_direction_must_hold(self):
        data = conditions.Data(windows_of(2, 1.3))
        result = conditions.measure(data, ["MONDAY"])
        self.assertTrue(conditions.holds(result, "WIDER"))
        self.assertEqual(conditions.score(result, "NARROWER"), 0.0)

    def test_confirmation_keeps_the_frozen_factor(self):
        kept = [{"id": "H0", "author": "LLM", "facts": ["MONDAY"], "claim": "WIDER", "factor": 1.3}]
        self.assertEqual(conditions.confirm(conditions.Data(windows_of(3, 1.3)), kept)[0]["verdict"], "CONFIRMED")
        self.assertEqual(conditions.confirm(conditions.Data(windows_of(3)), kept)[0]["verdict"], "NOT_CONFIRMED")

    def test_facts_use_no_later_price_and_release_windows_are_removed(self):
        hours = {market: prices.hourly(candles(seed, 12)) for seed, market in enumerate(MARKETS)}
        forecasts = {market: pd.DataFrame(0.002, index=value.index + pd.Timedelta(hours=1), columns=list(VALUES))
                     for market, value in hours.items()}
        release = pd.Timestamp("2023-02-15 13:00", tz="UTC")
        releases = pd.DataFrame({"category": ["FED"], "release_utc": [release]})
        full = conditions.table(hours, forecasts, releases)
        self.assertEqual(set(full.columns), {"real", "market", *VALUES, *conditions.FACTS})
        self.assertFalse(((full.index > release - pd.Timedelta(hours=4)) & (full.index <= release)).any())
        self.assertTrue(full.loc[release - pd.Timedelta(hours=4), "FED_COMING"].all())
        self.assertTrue(full.loc[release + pd.Timedelta(hours=1), "RELEASE_JUST_PASSED"].all())

        cut = pd.Timestamp("2023-03-01", tz="UTC")
        changed = {market: value.copy() for market, value in hours.items()}
        for value in changed.values():
            value.loc[value.index >= cut, ["open", "high", "low", "close"]] *= 1.05
        again = conditions.table(changed, forecasts, releases)
        names = list(conditions.FACTS)
        pd.testing.assert_frame_equal(full.loc[full.index <= cut, names], again.loc[again.index <= cut, names])

    def test_the_llm_receives_the_facts_of_the_judge(self):
        import json
        from pathlib import Path
        plans = Path(__file__).parents[1] / "plans"
        sent = json.loads((plans / "conditions-facts.json").read_text())
        self.assertEqual(sent, {"count": conditions.LLM_COUNT, "facts": list(conditions.FACTS)})
        dossier = (plans / "conditions-dossier.md").read_text()
        for name, meaning in conditions.FACTS.items():
            self.assertIn(f"- `{name}`: {meaning}", dossier)

    def test_a_file_with_a_form_error_is_refused(self):
        import json
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "file.json"
            for wrong in (hypotheses([], 2), [{"id": "H0", "facts": ["UNKNOWN"], "claim": "WIDER", "mechanism": "x"}]):
                path.write_text(json.dumps({"hypotheses": wrong}))
                with self.assertRaises(prices.InputError):
                    conditions.read(path, 1)
        conditions.read(Path(__file__).parents[1] / "plans" / "conditions-obvious.json", conditions.OBVIOUS_COUNT)


if __name__ == "__main__":
    unittest.main()
