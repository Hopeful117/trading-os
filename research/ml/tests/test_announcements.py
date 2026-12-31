import unittest

import numpy as np
import pandas as pd


from plan_bench import announcements


def candles(days: int = 120, loud: list = ()) -> pd.DataFrame:
    """Invented 15-minute candles: a flat price with a fixed range, five times larger in the hour of a loud time."""
    index = pd.date_range("2021-01-01", periods=days * 96, freq="15min", tz="UTC")
    half = np.full(len(index), 0.001)
    for time in loud:
        start = index.searchsorted(time)
        half[start:start + 4] = 0.005
    return pd.DataFrame({"open": 1.0, "high": 1.0 + half, "low": 1.0 - half, "close": 1.0 + half / 10}, index=index)


def listed(times) -> pd.DataFrame:
    return pd.DataFrame({"category": "US_CPI", "release_utc": times})


TIMES = [pd.Timestamp("2021-02-01 13:30", tz="UTC") + pd.Timedelta(days=7 * week) for week in range(10)]


class AroundTest(unittest.TestCase):
    def test_measures_the_range_after_a_release_and_not_before(self):
        releases = listed(TIMES)
        table = announcements.anchors(candles(loud=TIMES), releases)
        after = announcements.differences(table, releases.release_utc, "after_1h")
        before = announcements.differences(table, releases.release_utc, "before")
        self.assertEqual(10, len(after))
        self.assertAlmostEqual(4.0, after.value.mean(), places=6)
        self.assertAlmostEqual(0.0, before.value.mean(), places=6)

    def test_keeps_no_ordinary_time_within_four_hours_of_a_release(self):
        table = announcements.anchors(candles(), listed(TIMES[:1]))
        self.assertFalse(table.ordinary[TIMES[0] - pd.Timedelta(hours=4)])
        self.assertFalse(table.ordinary[TIMES[0] + pd.Timedelta(hours=4)])
        self.assertTrue(table.ordinary[TIMES[0] + pd.Timedelta(hours=4, minutes=15)])


class ForecastTest(unittest.TestCase):
    def table(self) -> pd.DataFrame:
        index = pd.date_range("2021-01-01", periods=2400, freq="1h", tz="UTC")
        releases = [set() for _ in index]
        real = np.full(len(index), 1.0)
        for number, start in enumerate(range(100, 2400, 100)):
            for position in range(start - 3, start + 1):
                releases[position] = {("US_CPI", index[start])}
                real[position] = 2.0
        return pd.DataFrame({"p10": 0.5, "p50": 1.0, "p80": 1.5, "p90": 2.0, "real": real,
                             "releases": releases}, index=index)

    def test_needs_twelve_earlier_releases(self):
        factor = announcements.factors(self.table())
        self.assertEqual(1.0, factor[1200 - 3])
        self.assertAlmostEqual(2.0, factor[1300 - 3])

    def test_never_uses_what_comes_later(self):
        table = self.table()
        changed = table.copy()
        changed.iloc[1500:, changed.columns.get_loc("real")] = 50.0
        np.testing.assert_allclose(announcements.factors(table)[:1504], announcements.factors(changed)[:1504])

    def test_finds_the_releases_inside_the_four_hours(self):
        hours = pd.DataFrame({"high": 1.1, "low": 1.0}, index=pd.date_range("2021-01-01", periods=24, freq="1h", tz="UTC"))
        forecasts = pd.DataFrame({"p50": 0.1}, index=hours.index)
        release = pd.Timestamp("2021-01-01 12:30", tz="UTC")
        found = announcements.windows(forecasts, hours, listed([release]), "eurusd")
        self.assertEqual([9, 10, 11, 12], [time.hour for time, values in found.releases.items() if values])


if __name__ == "__main__":
    unittest.main()
