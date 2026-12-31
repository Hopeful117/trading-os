import gzip
import unittest

import numpy as np
import pandas as pd

from plan_bench import fxcm


def hours(scale: float = 1.0, shift: int = 0) -> pd.DataFrame:
    index = pd.date_range("2021-01-04", periods=500, freq="1h", tz="UTC") + pd.Timedelta(hours=shift)
    half = np.random.default_rng(1).uniform(0.0005, 0.002, len(index)) * scale
    return pd.DataFrame({"high": 1 + half, "low": 1 - half}, index=index)


class FxcmTest(unittest.TestCase):
    def test_reads_the_bid_candles_in_utc(self):
        content = gzip.compress(b"DateTime,BidOpen,BidHigh,BidLow,BidClose,AskOpen,AskHigh,AskLow,AskClose\n"
                                b"01/03/2021 22:00:00.000,1.1,1.3,1.0,1.2,9,9,9,9\n")
        found = fxcm.hours_of(content)
        self.assertEqual(pd.Timestamp("2021-01-03 22:00", tz="UTC"), found.index[0])
        self.assertEqual([1.1, 1.3, 1.0, 1.2], list(found.iloc[0]))

    def test_accepts_a_close_source_and_refuses_another_scale_or_time(self):
        self.assertEqual("PASSED", fxcm.compare(hours(), hours(1.05))["verdict"])
        self.assertEqual("FAILED", fxcm.compare(hours(), hours(1.2))["verdict"])
        self.assertEqual("FAILED", fxcm.compare(hours(), hours(shift=1))["verdict"])


if __name__ == "__main__":
    unittest.main()
