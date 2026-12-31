"""RANGE_4H_V2: wider values when an economic announcement falls in the four hours (Story 0320).

The method, the periods and the thresholds are fixed in the story before the first run.

    python -m plan_bench.widening table --prices DIR --forecasts DIR --releases plans/announcements.csv \\
        --out TABLE --journal plans/journal.jsonl
    python -m plan_bench.widening filter --prices DIR --forecasts DIR --releases plans/announcements-2016-2020.csv \\
        --table TABLE --journal plans/journal.jsonl

``--prices`` holds the 15-minute candles, ``--forecasts`` the V1 forecasts written by RangeForecastReplayTest from the
hours of ``plan_bench.announcements hours``. ``table`` learns the frozen table; ``filter`` applies it to older prices.
"""
from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from . import prices
from .announcements import (AROUND, CATEGORIES, LEVELS, MARKETS, MINIMUM_GAIN, QUANTILES, load, loss, read_releases,
                            windows)
from .journal import Journal

LEARNING_START = pd.Timestamp("2020-04-01", tz="UTC")
FILTER_START = pd.Timestamp("2016-01-01", tz="UTC")
WITHIN_80 = (0.72, 0.88)


def holds(releases: pd.Series, category: str) -> np.ndarray:
    return releases.map(lambda found: any(name == category for name, _ in found)).to_numpy(bool)


def learn(found: pd.DataFrame) -> pd.DataFrame:
    """For each category, the quantiles of the real range divided by the V1 median. ``found`` holds both markets."""
    rows = {}
    for category in CATEGORIES:
        part = found[holds(found.releases, category)]
        ratio = (part.real / part.p50).to_numpy()
        rows[category] = [*np.quantile(ratio, LEVELS), len(part)]
    return pd.DataFrame.from_dict(rows, orient="index", columns=[*QUANTILES, "windows"])


def widen(found: pd.DataFrame, table: pd.DataFrame) -> np.ndarray:
    """The V2 values of each window: never under V1, and the largest value of its categories at each level."""
    values = found[QUANTILES].to_numpy(float).copy()
    median = found.p50.to_numpy(float)
    for category in CATEGORIES:
        inside = holds(found.releases, category)
        wider = median[inside, None] * table.loc[category, QUANTILES].to_numpy(float)
        values[inside] = np.maximum(values[inside], wider)
    return values


def check(found: pd.DataFrame, table: pd.DataFrame) -> dict:
    """Thresholds 1, 3 and 4 of the story, on windows that all hold a release."""
    real = found.real.to_numpy(float)
    new = widen(found, table)
    cost = pd.DataFrame({"market": found.market.to_numpy(), "old": loss(found[QUANTILES].to_numpy(float), real),
                         "new": loss(new, real)})
    by_market = {market: float(1 - part.new.sum() / part.old.sum()) for market, part in cost.groupby("market")}
    result = {"windows": len(found), "gain": float(1 - cost.new.sum() / cost.old.sum()), "byMarket": by_market,
              "within": {name: float((real <= new[:, column]).mean()) for column, name in enumerate(QUANTILES)},
              "within80Before": float((real <= found.p80.to_numpy(float)).mean())}
    result["verdict"] = "PASSED" if result["gain"] >= MINIMUM_GAIN and min(by_market.values()) > 0 \
        and WITHIN_80[0] <= result["within"]["p80"] <= WITHIN_80[1] else "FAILED"
    return result


def write_table(table: pd.DataFrame, path: str | Path, fingerprint: str) -> None:
    lines = ["# RANGE_4H_V2 (Story 0320). Frozen: never calculated again.",
             f"# Learned from April 2020 to June 2026, prices {fingerprint}.",
             "# Real range / V1 median, by category of announcement.",
             "category," + ",".join(QUANTILES) + ",windows"]
    for category, row in table.iterrows():
        lines.append(",".join([category, *(f"{row[name]:.6f}" for name in QUANTILES), str(int(row.windows))]))
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text("\n".join(lines) + "\n")


def read_table(path: str | Path) -> pd.DataFrame:
    return pd.read_csv(path, comment="#", index_col="category")


def with_releases(candles: dict[str, pd.DataFrame], forecasts: str, releases: pd.DataFrame,
                  start: pd.Timestamp) -> pd.DataFrame:
    """The windows of both markets that start at ``start`` or later and hold a release."""
    parts = []
    for market, value in candles.items():
        table = pd.read_csv(Path(forecasts) / f"{market}.csv")
        table.index = pd.to_datetime(table.pop("timestamp"), utc=True)
        table = windows(table, prices.hourly(value), releases, market)
        parts.append(table[(table.index >= start) & table.releases.map(bool)].assign(market=market))
    return pd.concat(parts)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="widening", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    for command, table in (("table", "--out"), ("filter", "--table")):
        sub = commands.add_parser(command)
        for name in ("--prices", "--forecasts", "--releases", table, "--journal"):
            sub.add_argument(name, required=True)
    options = parser.parse_args(argv)
    candles = {market: load(options.prices, market) for market in MARKETS}
    start = LEARNING_START
    if options.command == "filter":
        start = FILTER_START
        candles = {market: value[value.index < LEARNING_START] for market, value in candles.items()}
    found = with_releases(candles, options.forecasts, read_releases(options.releases), start)
    entry = {"kind": "STUDY", "attempts": 1, "from": found.index.min().isoformat(),
             "to": (found.index.max() + AROUND).isoformat(), "prices": prices.fingerprint(candles)}
    if options.command == "table":
        table = learn(found)
        write_table(table, options.out, entry["prices"])
        Journal(options.journal).add({**entry, "experiment": "widening-table", "table": table.to_dict("index")})
        print(table.to_string())
        return 0
    result = check(found, read_table(options.table))
    Journal(options.journal).add({**entry, "experiment": "widening-filter", "result": result})
    print(result)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
