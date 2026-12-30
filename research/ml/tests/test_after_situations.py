import unittest

import numpy as np
import pandas as pd

from plan_bench import after_situations as after
from plan_bench import prices
from plan_bench_prices import candles


def hours_of(rows):
    index = pd.date_range("2027-01-04", periods=len(rows), freq="1h", tz="UTC")
    return pd.DataFrame(rows, columns=["high", "low", "close", "atr"], index=index)


def replay_of(hours, chosen, text):
    return pd.DataFrame({"status": "OK", "situations": np.where(chosen, text, "")}, index=hours.index)


class AfterSituationsTest(unittest.TestCase):
    def test_outcomes_count_a_candle_on_both_sides_against(self):
        hours = hours_of([(1.0, 1.0, 1.0, 0.1), (1.15, 0.85, 1.05, 0.1), (1.0, 1.0, 1.0, 0.1), (1.12, 1.0, 1.1, 0.1),
                          (1.1, 1.1, 1.1, 0.1)])
        both = after.outcomes(hours, 1).iloc[0]
        self.assertEqual((both.first_side_up, both.first_side_down), (0.0, 0.0))
        self.assertAlmostEqual(both.amplitude, 3.0)
        self.assertAlmostEqual(both.direction_up, 0.5)
        up = after.outcomes(hours, 1).iloc[2]
        self.assertEqual((up.first_side_up, up.first_side_down), (1.0, 0.0))
        self.assertTrue(after.outcomes(hours, 1).iloc[-1].isna().all())

    def test_the_sense_of_a_level_goes_to_the_level(self):
        found = after.present("NEAR_LEVEL|FOUR_HOURS||1.2;NEAR_LEVEL|ONE_HOUR||0.99;STRUCTURE_BREAK|ONE_HOUR|DOWN|1.1",
                              1.0)
        self.assertEqual(found, {"NEAR_LEVEL": -1, "STRUCTURE_BREAK": -1})

    def test_an_event_is_the_first_hour_after_an_absence(self):
        hours = hours_of([(1, 1, 1.0, 0.1)] * 5)
        replay = replay_of(hours, [True, False, True, True, False], "ALIGNED_TREND|FOUR_HOURS+ONE_HOUR|UP|")
        starts = after.situations(replay, hours).ALIGNED_TREND_starts
        self.assertEqual(starts.tolist(), [False, False, True, False, False])

    def test_random_prices_give_no_effect_and_a_planted_move_is_found(self):
        hours = prices.hourly(candles(1, 600))
        chosen = np.random.default_rng(7).random(len(hours)) < 0.05
        replay = replay_of(hours, chosen, "ALIGNED_TREND|FOUR_HOURS+ONE_HOUR|UP|")
        quiet = after.study({"eurusd": hours}, {"eurusd": replay})
        self.assertEqual(len(quiet), 30)
        self.assertNotIn("EFFECT", {answer["verdict"] for answer in quiet})

        planted = hours.copy()
        for place in np.flatnonzero(after.situations(replay, hours).ALIGNED_TREND_starts.to_numpy()):
            if place + 4 < len(planted):
                column = planted.columns.get_loc
                planted.iloc[place + 4, column("close")] = planted.close.iloc[place] + 3 * planted.atr.iloc[place]
        found = [answer for answer in after.study({"eurusd": planted}, {"eurusd": replay})
                 if answer["situation"] == "ALIGNED_TREND" and answer["horizon"] == 4
                 and answer["measure"] == "direction"][0]
        self.assertEqual(found["verdict"], "EFFECT")
        self.assertGreater(found["effect"], 1)


if __name__ == "__main__":
    unittest.main()
