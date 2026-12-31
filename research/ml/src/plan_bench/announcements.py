"""What surrounds an economic announcement, and whether its time improves the forecast (Story 0317).

The questions, categories, thresholds and periods are fixed in the story before the first run.

    python -m plan_bench.announcements hours --prices DIR --out DIR
    python -m plan_bench.announcements study --prices DIR --forecasts DIR --releases plans/announcements.csv \\
        --journal plans/journal.jsonl

``--prices`` holds the 15-minute candles (eurusd*.csv, gbpusd*.csv). ``hours`` writes the hours that the Java replay
(RangeForecastReplayTest) reads.
"""
from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from . import prices
from .after_situations import measure_of
from .journal import Journal
from .verdict import adjusted

MARKETS = ("eurusd", "gbpusd")
CATEGORIES = {"US_CPI": MARKETS, "US_JOBS": MARKETS, "FED": MARKETS, "ECB": ("eurusd",), "BOE": ("gbpusd",),
              "UK_CPI": ("gbpusd",)}
# The smallest useful size: a share of the usual range, or ATRs of one hour.
USEFUL = {"before": 0.10, "after_1h": 0.10, "after_4h": 0.10, "direction": 0.10}
END = pd.Timestamp("2026-07-01", tz="UTC")
CONFIRMATION = pd.Timestamp("2025-01-01", tz="UTC")
QUARTER, HOUR, AROUND = pd.Timedelta(minutes=15), pd.Timedelta(hours=1), pd.Timedelta(hours=4)
CELL = ["year", "time", "volatility"]
FEWEST_CONTROLS, FEWEST_EVENTS, FEWEST_WEEKS, FEWEST_CONFIRMATIONS = 20, 30, 26, 15
LEVELS = np.array([0.1, 0.5, 0.8, 0.9])
QUANTILES = ["p10", "p50", "p80", "p90"]
FEWEST_EARLIER = 12
MINIMUM_GAIN = 0.05


def read_releases(path: str | Path) -> pd.DataFrame:
    table = pd.read_csv(path)
    table["release_utc"] = pd.to_datetime(table.release_utc, utc=True)
    return table[table.release_utc < END].sort_values("release_utc").reset_index(drop=True)


def anchors(candles: pd.DataFrame, releases: pd.DataFrame) -> pd.DataFrame:
    """For each 15-minute time of the candles: the four measures around it, its cell, and whether it is ordinary."""
    grid = candles.reindex(pd.date_range(candles.index[0], candles.index[-1], freq=QUARTER))

    def extent(count: int, shift: int) -> pd.Series:
        """The range of ``count`` candles ending ``shift`` candles after the one before the time."""
        fewest = int(count * 0.9)
        high = grid.high.rolling(count, min_periods=fewest).max().shift(1 - shift)
        low = grid.low.rolling(count, min_periods=fewest).min().shift(1 - shift)
        return high - low

    hours = prices.hourly(candles)
    size = (hours.high - hours.low).rolling(24).mean()
    rank = size.rolling(480, min_periods=240).rank(pct=True)
    known = pd.DataFrame({"at": hours.index + HOUR, "atr": hours.atr.to_numpy(), "volatility": np.ceil(rank * 5)})
    result = pd.DataFrame(index=grid.index)
    result["before"] = extent(16, 0)
    result["after_1h"] = extent(4, 4)
    result["after_4h"] = extent(16, 16)
    first = np.sign(grid.close - grid.open)
    atr = pd.merge_asof(pd.DataFrame({"at": grid.index}), known[["at", "atr"]], on="at").atr.to_numpy()
    result["direction"] = (first * (grid.close.shift(-15) - grid.close) / atr).where(first != 0)
    # The volatility of the day that ended four hours earlier, so that the time before the release is not in it.
    result["volatility"] = pd.merge_asof(pd.DataFrame({"at": grid.index - AROUND}), known[["at", "volatility"]],
                                         on="at").volatility.to_numpy()
    local = grid.index.tz_convert("America/New_York")
    result["year"], result["time"] = grid.index.year, local.hour * 60 + local.minute
    near = np.zeros(len(grid), dtype=bool)
    for release in releases.release_utc:
        near[grid.index.searchsorted(release - AROUND):grid.index.searchsorted(release + AROUND, side="right")] = True
    result["ordinary"] = ~near & grid.close.notna().to_numpy()
    return result


def differences(table: pd.DataFrame, times: pd.Series, measure: str) -> pd.DataFrame:
    """One line for each release: how far it is from the ordinary times of its cell."""
    usual = table[table.ordinary].dropna(subset=[measure, *CELL]).groupby(CELL)[measure].agg(["mean", "size"])
    events = table.reindex(times).dropna(subset=[measure, *CELL]).join(usual, on=CELL)
    value = events[measure] - events["mean"] if measure == "direction" else events[measure] / events["mean"] - 1
    value = value.where(events["size"] >= FEWEST_CONTROLS)
    return pd.DataFrame({"value": value, "week": events.index.tz_localize(None).to_period("W")}).dropna()


def around(tables: dict[str, pd.DataFrame], releases: pd.DataFrame) -> list[dict]:
    """The 24 answers: development first, then the confirmation of the kept ones."""
    answers = []
    for category, markets in CATEGORIES.items():
        times = releases[releases.category == category].release_utc
        for measure, useful in USEFUL.items():
            found = {market: differences(tables[market], times, measure) for market in markets}
            dates = {market: value.index.to_series() for market, value in found.items()}
            early = {market: found[market][dates[market] < CONFIRMATION] for market in markets}
            late = {market: found[market][dates[market] >= CONFIRMATION] for market in markets}
            answers.append({"category": category, "measure": measure, "useful": useful,
                            **measure_of(pd.concat(early.values())),
                            "byMarket": {market: measure_of(value)["effect"] for market, value in early.items()},
                            "confirmation": measure_of(pd.concat(late.values()))})
    for answer, chance in zip(answers, adjusted([value["chance"] for value in answers], len(answers))):
        answer["chanceAfterAllAttempts"] = chance
        answer["verdict"] = verdict(answer)
    return answers


def verdict(answer: dict) -> str:
    effect = answer["effect"]
    if answer["events"] < FEWEST_EVENTS or answer["weeks"] < FEWEST_WEEKS or effect is None:
        return "NOT_ENOUGH_DATA"
    same_sign = all(value is not None and value * effect > 0 for value in answer["byMarket"].values())
    if not (answer["chanceAfterAllAttempts"] < 0.05 and same_sign and abs(effect) >= answer["useful"]):
        return "NO_EFFECT"
    later = answer["confirmation"]
    confirmed = later["events"] >= FEWEST_CONFIRMATIONS and later["effect"] is not None \
        and later["effect"] * effect > 0 and abs(later["effect"]) >= answer["useful"]
    return "CONFIRMED" if confirmed else "NOT_CONFIRMED"


def windows(forecasts: pd.DataFrame, hours: pd.DataFrame, releases: pd.DataFrame, market: str) -> pd.DataFrame:
    """Each forecast with its real range and the categories of the releases inside its four hours."""
    grid = hours.reindex(pd.date_range(hours.index[0], hours.index[-1], freq=HOUR))
    result = forecasts.copy()
    result["real"] = (grid.high.rolling(4).max().shift(-3) - grid.low.rolling(4).min().shift(-3)).reindex(result.index)
    result = result.dropna()
    result = result[(result.real > 0) & (result.index + AROUND <= END)].copy()
    inside = [set() for _ in range(len(result))]
    for category, release in releases[["category", "release_utc"]].itertuples(index=False):
        if market not in CATEGORIES[category]:
            continue
        first = result.index.searchsorted(release - AROUND, side="right")
        for index in range(first, result.index.searchsorted(release, side="right")):
            inside[index].add((category, release))
    result["releases"] = inside
    return result


def factors(table: pd.DataFrame) -> np.ndarray:
    """For each window, the factor learned from the windows that were already over when its forecast was given."""
    ratio = np.log(table.real / table.p50).to_numpy()
    ends = table.index + AROUND
    total = {category: 0.0 for category in CATEGORIES}
    count = dict.fromkeys(CATEGORIES, 0)
    seen = {category: set() for category in CATEGORIES}
    quiet_total, quiet_count, over = 0.0, 0, 0
    result = np.ones(len(table))
    found = table.releases.to_numpy()
    for index, start in enumerate(table.index):
        while over < index and ends[over] <= start:
            if not found[over]:
                quiet_total, quiet_count = quiet_total + ratio[over], quiet_count + 1
            for category, release in found[over]:
                total[category] += ratio[over]
                count[category] += 1
                seen[category].add(release)
            over += 1
        known = [np.exp(total[category] / count[category] - quiet_total / quiet_count)
                 for category, _ in found[index] if len(seen[category]) >= FEWEST_EARLIER and quiet_count]
        if known:
            result[index] = max(known)
    return result


def loss(values: np.ndarray, real: np.ndarray) -> np.ndarray:
    error = real[:, None] - values
    return np.maximum(LEVELS * error, (LEVELS - 1) * error).sum(axis=1)


def forecast_gain(table: pd.DataFrame) -> dict:
    """On the windows with a release: how much the factor lowers the loss. ``table`` holds both markets."""
    weeks = table.index.tz_localize(None).to_period("W")
    sums = table.groupby(weeks)[["old", "new"]].sum().to_numpy()
    draws = np.random.default_rng(317).integers(0, len(sums), size=(4000, len(sums)))
    drawn = sums[draws].sum(axis=1)
    low, high = np.quantile(1 - drawn[:, 1] / drawn[:, 0], [0.025, 0.975])
    by_market = {market: float(1 - part.new.sum() / part.old.sum()) for market, part in table.groupby("market")}
    return {"windows": len(table), "weeks": len(sums), "gain": float(1 - table.new.sum() / table.old.sum()),
            "low": float(low), "high": float(high), "byMarket": by_market,
            "within80": float((table.real <= table.p80 * table.factor).mean()),
            "within80Before": float((table.real <= table.p80).mean()), "meanFactor": float(table.factor.mean())}


def forecast_study(tables: dict[str, pd.DataFrame]) -> dict:
    parts = []
    for market, table in tables.items():
        table = table.assign(factor=factors(table), market=market)
        values = table[QUANTILES].to_numpy()
        table["old"] = loss(values, table.real.to_numpy())
        table["new"] = loss(values * table.factor.to_numpy()[:, None], table.real.to_numpy())
        parts.append(table[table.releases.map(bool)])
    found = pd.concat(parts)
    result = {"development": forecast_gain(found[found.index < CONFIRMATION]),
              "confirmation": forecast_gain(found[found.index >= CONFIRMATION])}
    result["verdict"] = "USEFUL" if all(
        part["gain"] >= MINIMUM_GAIN and min(part["byMarket"].values()) > 0 and 0.75 <= part["within80"] <= 0.85
        for part in result.values()) and result["development"]["low"] > 0 else "NOT_USEFUL"
    # Descriptive only: the windows of each category, both periods together.
    result["byCategory"] = {}
    for category in CATEGORIES:
        part = found[found.releases.map(lambda values: any(name == category for name, _ in values))]
        if len(part):
            result["byCategory"][category] = float(1 - part.new.sum() / part.old.sum())
    return result


def load(folder: str, market: str) -> pd.DataFrame:
    candles = prices.load(folder, market)
    return candles[candles.index < END]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="announcements", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    make = commands.add_parser("hours")
    make.add_argument("--prices", required=True)
    make.add_argument("--out", required=True, type=Path)
    run = commands.add_parser("study")
    for name in ("--prices", "--forecasts", "--releases", "--journal"):
        run.add_argument(name, required=True)
    options = parser.parse_args(argv)
    candles = {market: load(options.prices, market) for market in MARKETS}
    if options.command == "hours":
        options.out.mkdir(parents=True, exist_ok=True)
        for market, value in candles.items():
            prices.hourly(value)[["open", "high", "low", "close"]].to_csv(
                options.out / f"{market}.csv", index_label="timestamp", date_format="%Y-%m-%dT%H:%M:%SZ")
        return 0
    releases = read_releases(options.releases)
    answers = around({market: anchors(value, releases) for market, value in candles.items()}, releases)
    tables = {}
    for market, value in candles.items():
        forecasts = pd.read_csv(Path(options.forecasts) / f"{market}.csv")
        forecasts.index = pd.to_datetime(forecasts.pop("timestamp"), utc=True)
        tables[market] = windows(forecasts, prices.hourly(value), releases, market)
    forecast = forecast_study(tables)
    Journal(options.journal).add({
        "kind": "STUDY", "experiment": "announcements", "attempts": len(answers) + 1,
        "from": min(value.index[0] for value in candles.values()).isoformat(),
        "to": max(value.index[-1] for value in candles.values()).isoformat(),
        "prices": prices.fingerprint(candles), "answers": answers, "forecast": forecast})
    number = lambda value: "     -" if value is None else f"{value:+.3f}"
    for answer in answers:
        later = answer["confirmation"]
        print(f"{answer['category']:<8} {answer['measure']:<9} {answer['events']:>4} {number(answer['effect'])} "
              f"[{number(answer['low'])} ; {number(answer['high'])}] p={answer['chanceAfterAllAttempts']:.3f} "
              + " ".join(number(value) for value in answer["byMarket"].values())
              + f" | {later['events']:>3} {number(later['effect'])} {answer['verdict']}")
    print(forecast)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
