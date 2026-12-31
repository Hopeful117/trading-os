"""Hourly bid candles of FXCM for the quick filter of Story 0320, and their comparison with cTrader.

    python -m plan_bench.fxcm fetch --raw DIR --from 2015-11-01 --to 2020-04-01 --out DIR
    python -m plan_bench.fxcm compare --prices DIR --other DIR

FXCM publishes one file for each pair and week (github.com/fxcm/MarketData), for personal use. ``--prices`` holds the
cTrader candles and ``--other`` the FXCM hours of the same year. The limits are those of the final check of Story 0291.
"""
from __future__ import annotations

import argparse
import gzip
import io
import subprocess
import time
from pathlib import Path

import pandas as pd

from . import prices
from .announcements import MARKETS

URL = "https://candledata.fxcorporate.com/H1/{pair}/{year}/{week}.csv.gz"
FEWEST_CORRELATION = 0.95
RANGE_RATIO = (0.90, 1.10)
SHIFTS = (-2, -1, 1, 2)


def hours_of(content: bytes) -> pd.DataFrame:
    """The bid candles of one weekly file, with the opening time in UTC."""
    table = pd.read_csv(io.BytesIO(gzip.decompress(content)))
    table.index = pd.to_datetime(table.pop("DateTime"), format="%m/%d/%Y %H:%M:%S.%f", utc=True)
    table = table[["BidOpen", "BidHigh", "BidLow", "BidClose"]]
    table.columns = prices.COLUMNS
    return table.rename_axis("timestamp")


def weekly(raw: Path, market: str, year: int, week: int) -> bytes | None:
    """One file, kept on disk so that it is asked only once. None when FXCM has no such week."""
    path = raw / f"{market.upper()}-{year}-{week}.csv.gz"
    if not path.exists():
        # curl, as in the first trials: the server refuses the default client of Python.
        answer = subprocess.run(["curl", "-sS", "--max-time", "60", "-w", "%{http_code}", "-o", str(path),
                                 URL.format(pair=market.upper(), year=year, week=week)],
                                check=True, capture_output=True, text=True).stdout
        if answer != "200":
            path.unlink(missing_ok=True)
            if answer == "404":
                return None
            raise RuntimeError(f"FXCM answered {answer} for {market} {year}/{week}")
        time.sleep(0.5)
    return path.read_bytes()


def fetch(raw: Path, out: Path, start: pd.Timestamp, end: pd.Timestamp) -> None:
    raw.mkdir(parents=True, exist_ok=True)
    out.mkdir(parents=True, exist_ok=True)
    for market in MARKETS:
        parts, missing = [], []
        # A week of early January or late December can sit in the file of the neighbouring year.
        for year in range(start.year, (end - pd.Timedelta(days=1)).year + 1):
            for week in range(1, 54):
                if pd.Timestamp(f"{year}-01-01", tz="UTC") + pd.Timedelta(weeks=week - 2) >= end \
                        or pd.Timestamp(f"{year}-01-01", tz="UTC") + pd.Timedelta(weeks=week + 1) < start:
                    continue
                content = weekly(raw, market, year, week)
                if content is None:
                    missing.append(f"{year}/{week}")
                else:
                    parts.append(hours_of(content))
        hours = pd.concat(parts).sort_index()
        hours = hours[~hours.index.duplicated()]
        hours = hours[(hours.index >= start) & (hours.index < end)]
        hours.to_csv(out / f"{market}.csv", date_format="%Y-%m-%dT%H:%M:%SZ")
        print(market, len(hours), "hours", hours.index[0], "to", hours.index[-1], "missing files:", missing)


def compare(own: pd.DataFrame, other: pd.DataFrame) -> dict:
    """The hourly ranges of two sources on the hours that both have."""
    first, second = own.high - own.low, other.high - other.low

    def correlation(shift: int) -> float:
        moved = second.copy()
        moved.index = moved.index + pd.Timedelta(hours=shift)
        both = pd.concat([first, moved], axis=1, join="inner").dropna()
        return float(both.corr().iloc[0, 1])

    both = pd.concat([first, second], axis=1, join="inner").dropna()
    result = {"hours": len(both), "correlation": correlation(0),
              "shifted": {shift: correlation(shift) for shift in SHIFTS},
              "rangeRatio": float(both.iloc[:, 1].mean() / both.iloc[:, 0].mean())}
    result["verdict"] = "PASSED" if result["correlation"] >= FEWEST_CORRELATION \
        and result["correlation"] > max(result["shifted"].values()) \
        and RANGE_RATIO[0] <= result["rangeRatio"] <= RANGE_RATIO[1] else "FAILED"
    return result


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="fxcm", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    get = commands.add_parser("fetch")
    get.add_argument("--raw", required=True, type=Path)
    get.add_argument("--out", required=True, type=Path)
    get.add_argument("--from", dest="start", required=True)
    get.add_argument("--to", dest="end", required=True)
    check = commands.add_parser("compare")
    check.add_argument("--prices", required=True)
    check.add_argument("--other", required=True)
    options = parser.parse_args(argv)
    if options.command == "fetch":
        fetch(options.raw, options.out, pd.Timestamp(options.start, tz="UTC"), pd.Timestamp(options.end, tz="UTC"))
        return 0
    for market in MARKETS:
        other = prices.load(options.other, market)
        own = prices.hourly(prices.load(options.prices, market))
        print(market, compare(own[own.index.isin(other.index)], other))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
