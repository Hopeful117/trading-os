import tempfile
import unittest
from pathlib import Path

import numpy as np
import pandas as pd

from plan_bench import widening


def found(rows) -> pd.DataFrame:
    """Invented windows: (real, categories, market), all with the V1 values 0.5, 1, 1.5 and 2."""
    return pd.DataFrame([{"p10": 0.5, "p50": 1.0, "p80": 1.5, "p90": 2.0, "real": real, "market": market,
                          "releases": {(name, number) for name in names}}
                         for number, (real, names, market) in enumerate(rows)])


def table(**values) -> pd.DataFrame:
    rows = {category: values.get(category, [0.0, 0.0, 0.0, 0.0]) for category in widening.CATEGORIES}
    return pd.DataFrame.from_dict(rows, orient="index", columns=widening.QUANTILES)


class WideningTest(unittest.TestCase):
    def test_learns_the_quantiles_of_each_category(self):
        rows = [(float(real), ["FED"], "eurusd") for real in range(11)]
        rows += [(100.0, [category], "eurusd") for category in widening.CATEGORIES if category != "FED"]
        learned = widening.learn(found(rows))
        self.assertEqual([1.0, 5.0, 8.0, 9.0, 11], list(learned.loc["FED"]))

    def test_is_never_under_v1_and_takes_the_largest_category_at_each_level(self):
        values = widening.widen(found([(1.0, ["FED", "ECB"], "eurusd")]),
                                table(FED=[0.1, 3.0, 4.0, 4.0], ECB=[0.2, 2.0, 5.0, 6.0]))
        np.testing.assert_allclose([[0.5, 3.0, 5.0, 6.0]], values)

    def test_passes_only_when_eight_times_out_of_ten_is_respected(self):
        rows = [(3.0 if number % 5 else 5.0, ["FED"], market)
                for number in range(50) for market in widening.MARKETS]
        self.assertEqual("PASSED", widening.check(found(rows), table(FED=[1.0, 2.5, 3.2, 4.0]))["verdict"])
        self.assertEqual("FAILED", widening.check(found(rows), table(FED=[1.0, 2.5, 6.0, 7.0]))["verdict"])

    def test_reads_back_the_table_it_writes(self):
        learned = widening.learn(found([(2.0, [category], "eurusd") for category in widening.CATEGORIES]))
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "table.csv"
            widening.write_table(learned, path, "abc")
            pd.testing.assert_frame_equal(learned, widening.read_table(path), check_names=False, check_dtype=False)


if __name__ == "__main__":
    unittest.main()
