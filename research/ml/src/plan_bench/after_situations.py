"""What price does after each situation of the comparison of markets, against ordinary hours (Story 0314).

The situations of each past hour come from the Java code of the live service (SituationReplayTest). The questions, the
number of attempts and the thresholds are fixed in the story before the first run.

    python -m plan_bench.after_situations --prices DIR --situations DIR --journal plans/journal.jsonl
"""
from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import pandas as pd
from scipy import stats

from . import prices
from .journal import Journal
from .verdict import adjusted

MARKETS = ("eurusd", "gbpusd")
TYPES = ("PULLBACK_IN_TREND", "ALIGNED_TREND", "NEAR_LEVEL", "STRUCTURE_BREAK", "NEAR_DAY_OR_WEEK_LEVEL")
LEVEL_TYPES = ("NEAR_LEVEL", "NEAR_DAY_OR_WEEK_LEVEL")
HORIZONS = (4, 24)
# The smallest useful difference: a share of the usual range, ATRs of one hour, and a share of the events.
USEFUL = {"amplitude": 0.10, "direction": 0.10, "first_side": 0.05}
END = pd.Timestamp("2026-07-01", tz="UTC")
CELL = ["year", "hour", "volatility"]
FEWEST_CONTROLS = 20
FEWEST_EVENTS = 100
FEWEST_WEEKS = 26


def outcomes(hours: pd.DataFrame, horizon: int) -> pd.DataFrame:
    """For each hour, what the next hours did, from its close. A candle that touches both sides counts against."""
    close, high, low = (hours[name].to_numpy(float) for name in ("close", "high", "low"))
    atr = hours.atr.to_numpy(float)
    result = np.full((len(hours), 5), np.nan)
    for index in range(len(hours) - horizon):
        if not atr[index] > 0:
            continue
        price, size = close[index], atr[index]
        above, below = high[index + 1:index + 1 + horizon], low[index + 1:index + 1 + horizon]
        move = (close[index + horizon] - price) / size
        up = above >= price + size
        down = below <= price - size
        first_up = int(np.argmax(up)) if up.any() else horizon
        first_down = int(np.argmax(down)) if down.any() else horizon
        if first_up == first_down:
            sides = (0.5, 0.5) if first_up == horizon else (0.0, 0.0)
        else:
            sides = (1.0, 0.0) if first_up < first_down else (0.0, 1.0)
        result[index] = ((above.max() - below.min()) / size, move, -move, *sides)
    return pd.DataFrame(result, index=hours.index,
                        columns=["amplitude", "direction_up", "direction_down", "first_side_up", "first_side_down"])


def cells(hours: pd.DataFrame) -> pd.DataFrame:
    """The year, the hour in New York, and how volatile this hour is against the 480 before it, in five classes."""
    local = (hours.index + pd.Timedelta(hours=1)).tz_convert("America/New_York")
    relative = hours.atr / hours.close
    rank = relative.rolling(480, min_periods=240).rank(pct=True)
    return pd.DataFrame({"year": hours.index.year, "hour": local.hour,
                         "volatility": np.ceil(rank * 5).to_numpy()}, index=hours.index)


def present(text: str, price: float) -> dict[str, int]:
    """The situations of one hour and their sense: +1 up, -1 down. For a level, the sense goes to the level."""
    found: dict[str, list[tuple[float, int]]] = {}
    for item in filter(None, text.split(";")):
        kind, interval, direction, level = item.split("|")
        if kind in LEVEL_TYPES:
            order, sense = abs(float(level) - price), 1 if float(level) >= price else -1
        else:
            order, sense = 0 if interval == "ONE_HOUR" else 1, 1 if direction == "UP" else -1
        found.setdefault(kind, []).append((order, sense))
    return {kind: min(values, key=lambda value: value[0])[1] for kind, values in found.items()}


def situations(replay: pd.DataFrame, hours: pd.DataFrame) -> pd.DataFrame:
    """For each hour and type: the sense when present (0 when absent), and whether it starts at this hour."""
    replay = replay.reindex(hours.index)
    known = replay.status.isin(["OK", "PARTIAL"]).to_numpy()
    senses = [present(text, price) if ok else {}
              for text, price, ok in zip(replay.situations.fillna(""), hours.close, known)]
    result = pd.DataFrame(index=hours.index)
    result["known"] = known
    for kind in TYPES:
        sense = np.array([value.get(kind, 0) for value in senses])
        result[kind] = sense
        absent_before = np.concatenate([[False], known[:-1] & (sense[:-1] == 0)])
        result[kind + "_starts"] = (sense != 0) & absent_before
    return result


def effects(table: pd.DataFrame, kind: str, measure: str) -> pd.DataFrame:
    """One line for each event: how far it is from the ordinary hours of its cell."""
    controls = table[table.known & (table[kind] == 0)]
    events = table[table[kind + "_starts"]]
    columns = ["amplitude"] if measure == "amplitude" else [measure + "_up", measure + "_down"]
    usual = controls.dropna(subset=columns + CELL).groupby(CELL)[columns].agg(["mean", "size"])
    usual.columns = [f"{column}:{statistic}" for column, statistic in usual.columns]
    events = events.dropna(subset=columns + CELL)
    joined = events.join(usual, on=CELL)
    values = []
    for column in columns:
        mean, size = joined[column + ":mean"], joined[column + ":size"]
        value = events[column] / mean - 1 if measure == "amplitude" else events[column] - mean
        values.append(value.where(size >= FEWEST_CONTROLS))
    value = values[0] if measure == "amplitude" else values[0].where(events[kind] > 0, values[1])
    return pd.DataFrame({"value": value, "week": events.index.tz_localize(None).to_period("W")}).dropna()


def measure_of(found: pd.DataFrame) -> dict:
    """The average effect, its 95 % interval and the chance of such a distance from zero by luck. One week is one."""
    count, weeks = len(found), int(found.week.nunique())
    result = {"events": count, "weeks": weeks, "effect": None, "low": None, "high": None, "chance": 1.0}
    if count == 0 or weeks < 2:
        return result
    effect = float(found.value.mean())
    difference = (found.value - effect).groupby(found.week).sum().to_numpy()
    error = float(np.sqrt((difference ** 2).sum() * weeks / (weeks - 1)) / count)
    result["effect"] = effect
    if error > 0:
        width = float(stats.t.ppf(0.975, weeks - 1)) * error
        result.update(low=effect - width, high=effect + width,
                      chance=float(2 * stats.t.sf(abs(effect) / error, weeks - 1)))
    return result


def study(hours: dict[str, pd.DataFrame], replays: dict[str, pd.DataFrame]) -> list[dict]:
    """The 30 answers, both markets together."""
    base = {market: pd.concat([cells(value), situations(replays[market], value)], axis=1)
            for market, value in hours.items()}
    answers = []
    for horizon in HORIZONS:
        tables = {market: pd.concat([base[market], outcomes(hours[market], horizon)], axis=1) for market in hours}
        for kind in TYPES:
            for name in USEFUL:
                found = {market: effects(tables[market], kind, name) for market in hours}
                answer = {"situation": kind, "horizon": horizon, "measure": name,
                          **measure_of(pd.concat(found.values()))}
                answer["byMarket"] = {market: measure_of(value)["effect"] for market, value in found.items()}
                answers.append(answer)
    for answer, chance in zip(answers, adjusted([value["chance"] for value in answers], len(answers))):
        answer["chanceAfterAllAttempts"] = chance
        answer["verdict"] = verdict(answer)
    return answers


def verdict(answer: dict) -> str:
    if answer["events"] < FEWEST_EVENTS or answer["weeks"] < FEWEST_WEEKS or answer["effect"] is None:
        return "NOT_ENOUGH_DATA"
    same_sense = all(value is not None and value * answer["effect"] > 0 for value in answer["byMarket"].values())
    if answer["chanceAfterAllAttempts"] < 0.05 and same_sense and abs(answer["effect"]) >= USEFUL[answer["measure"]]:
        return "EFFECT"
    return "NO_EFFECT"


def read_replay(path: Path) -> pd.DataFrame:
    replay = pd.read_csv(path, dtype={"situations": str})
    replay["timestamp"] = pd.to_datetime(replay.timestamp, utc=True)
    return replay.set_index("timestamp")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="after_situations", description=__doc__.splitlines()[0])
    parser.add_argument("--prices", required=True, help="folder with the 1-hour eurusd*.csv and gbpusd*.csv")
    parser.add_argument("--situations", required=True, help="folder with eurusd.csv and gbpusd.csv of the replay")
    parser.add_argument("--journal", required=True)
    options = parser.parse_args(argv)
    candles = {market: prices.load(options.prices, market) for market in MARKETS}
    candles = {market: value[value.index < END] for market, value in candles.items()}
    hours = {market: prices.hourly(value) for market, value in candles.items()}
    replays = {market: read_replay(Path(options.situations) / f"{market}.csv") for market in MARKETS}
    answers = study(hours, replays)
    Journal(options.journal).add({
        "kind": "STUDY", "experiment": "after-situations", "attempts": len(answers),
        "from": min(value.index[0] for value in hours.values()).isoformat(),
        "to": max(value.index[-1] for value in hours.values()).isoformat(),
        "prices": prices.fingerprint(candles), "answers": answers})
    for answer in answers:
        number = lambda value: "     -" if value is None else f"{value:+.3f}"
        print(f"{answer['situation']:<24} {answer['horizon']:>2}h {answer['measure']:<10} {answer['events']:>6} "
              f"{number(answer['effect'])} [{number(answer['low'])} ; {number(answer['high'])}] "
              f"p={answer['chanceAfterAllAttempts']:.3f} "
              + " ".join(number(value) for value in answer["byMarket"].values()) + f" {answer['verdict']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
