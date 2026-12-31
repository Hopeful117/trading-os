"""Judge hypotheses of the form "when these facts are true, the next four hours move more (or less) than V1 says".

The facts, periods and thresholds are fixed in Story 0321 before the first run.

    python -m plan_bench.conditions search --prices DIR --forecasts DIR --releases plans/announcements.csv \\
        --llm plans/conditions-llm.json --obvious plans/conditions-obvious.json --journal plans/journal.jsonl
    python -m plan_bench.conditions confirm --prices DIR --forecasts DIR --releases FILE --journal plans/journal.jsonl

``--prices`` holds candles of one hour or less, ``--forecasts`` the V1 forecasts of RangeForecastReplayTest.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from itertools import combinations
from pathlib import Path

import numpy as np
import pandas as pd
from pandas.tseries.holiday import USFederalHolidayCalendar
from scipy import stats

from . import prices
from .announcements import CATEGORIES, MARKETS, QUANTILES, loss, read_releases, windows
from .journal import Journal
from .verdict import adjusted

EXPERIMENT = "conditions-0321"
EVALUATION = pd.Timestamp("2024-01-01", tz="UTC")
FEWEST_LEARNING, FEWEST_EVALUATION, FEWEST_WEEKS = 200, 100, 26
CLAIMS = {"WIDER": 1, "NARROWER": -1}
USEFUL_FACTOR, MINIMUM_GAIN, ERROR = 0.10, 0.02, 0.05
FREQUENCY_CLASSES = (0.05, 0.15, 0.30)
LOTS, BEATEN = 10_000, 0.95
LLM_COUNT, OBVIOUS_COUNT, CONFIRMED_AT_MOST = 20, 8, 3
PAST = 480
HOUR = pd.Timedelta(hours=1)

FACTS = {
    "MONDAY": "the trading day is a Monday (a trading day starts at 17:00 in New York)",
    "TUESDAY": "the trading day is a Tuesday",
    "WEDNESDAY": "the trading day is a Wednesday",
    "THURSDAY": "the trading day is a Thursday",
    "FRIDAY": "the trading day is a Friday",
    "MONTH_END": "one of the last two weekdays of the month",
    "MONTH_START": "one of the first two weekdays of the month",
    "QUARTER_END": "one of the last five weekdays of March, June, September or December",
    "YEAR_END": "from 20 December to 3 January",
    "US_HOLIDAY": "a federal holiday of the United States",
    "DAY_BEFORE_US_HOLIDAY": "the last weekday before a federal holiday of the United States",
    "CLOCKS_APART": "the weeks when New York and London are not five hours apart",
    "ASIA": "the window starts from 00:00 to 06:59 in London",
    "LONDON_MORNING": "the window starts from 07:00 to 11:59 in London",
    "NEW_YORK_MORNING": "the window starts from 08:00 to 11:59 in New York",
    "NEW_YORK_AFTERNOON": "the window starts from 12:00 to 16:59 in New York",
    "LAST_4H_WIDE": "the range of the last 4 hours is in the top 20 % of the last 480 hours",
    "LAST_4H_CALM": "the range of the last 4 hours is in the bottom 20 % of the last 480 hours",
    "LAST_DAY_WIDE": "the range of the last 24 hours is in the top 25 % of the last 480 hours",
    "LAST_DAY_QUIET": "the range of the last 24 hours is in the bottom 25 % of the last 480 hours",
    "LARGE_LAST_HOUR": "the range of the last hour is more than 2 ATR of 14 hours",
    "STRONG_MOVE_24H": "the price moved more than 4 ATR in 24 hours, up or down",
    "BROKE_THE_DAY": "the last close is outside the prices of the 24 hours before it",
    "NEAR_DAY_LEVEL": "the price is within 1 ATR of the high or low of the previous trading day",
    "NEAR_WEEK_LEVEL": "the price is within 1 ATR of the high or low of the previous week",
    "OTHER_PAIR_WIDE": "LAST_4H_WIDE is true on the other pair",
    "OTHER_PAIR_CALM": "LAST_4H_CALM is true on the other pair",
    "PAIRS_DIVERGE": "in 24 hours one pair rose and the other fell, each by more than 1 ATR",
    "RELEASE_JUST_PASSED": "a major release of this pair came out in the last 4 hours",
    "RELEASE_YESTERDAY": "a major release of this pair came out 4 to 28 hours ago",
    "RELEASE_COMING": "a major release of this pair comes 4 to 28 hours after the start",
    "FED_JUST_PASSED": "a decision of the Fed came out in the last 24 hours",
    "FED_COMING": "a decision of the Fed comes 4 to 28 hours after the start",
}


def _released(times: pd.DatetimeIndex, releases: pd.Series, from_hours: int, to_hours: int) -> np.ndarray:
    """True when a release is in [time + from_hours, time + to_hours)."""
    moments = releases.sort_values()
    return moments.searchsorted(times + to_hours * HOUR) > moments.searchsorted(times + from_hours * HOUR)


def _price_facts(hours: pd.DataFrame) -> pd.DataFrame:
    """One line for each finished candle, from this candle and the ones before it only."""
    result = {}
    ranks = {count: (hours.high.rolling(count).max() - hours.low.rolling(count).min()).rolling(PAST).rank(pct=True)
             for count in (4, 24)}
    result["LAST_4H_WIDE"], result["LAST_4H_CALM"] = ranks[4] > 0.8, ranks[4] <= 0.2
    result["LAST_DAY_WIDE"], result["LAST_DAY_QUIET"] = ranks[24] > 0.75, ranks[24] <= 0.25
    result["known"] = ranks[24].notna()
    result["LARGE_LAST_HOUR"] = hours.high - hours.low > 2 * hours.atr
    moved = (hours.close - hours.close.shift(24)) / hours.atr
    result["STRONG_MOVE_24H"] = moved.abs() > 4
    result["moved"] = moved
    result["BROKE_THE_DAY"] = (hours.close > hours.high.rolling(24).max().shift()) \
        | (hours.close < hours.low.rolling(24).min().shift())
    local = (hours.index + pd.Timedelta(hours=7)).tz_convert("America/New_York")
    day = pd.Series(local.date, index=hours.index)
    week = pd.Series(local.tz_localize(None).to_period("W"), index=hours.index)
    for name, period in (("NEAR_DAY_LEVEL", day), ("NEAR_WEEK_LEVEL", week)):
        before = hours.groupby(period).agg(high=("high", "max"), low=("low", "min")).shift()
        distance = np.minimum(*(np.abs(hours.close.to_numpy() - before[side].reindex(period).to_numpy())
                                for side in ("high", "low")))
        result[name] = pd.Series(distance <= hours.atr.to_numpy(), index=hours.index)
    return pd.DataFrame(result, index=hours.index)


def _calendar_facts(times: pd.DatetimeIndex) -> pd.DataFrame:
    new_york, london = times.tz_convert("America/New_York"), times.tz_convert("Europe/London")
    day = (new_york.tz_localize(None) + pd.Timedelta(hours=7)).normalize()
    result = {name: day.dayofweek == number for number, name in enumerate(list(FACTS)[:5])}
    first = day.values.astype("datetime64[M]")
    left = np.busday_count(day.values.astype("datetime64[D]"), (first + 1).astype("datetime64[D]"))
    since = np.busday_count(first.astype("datetime64[D]"), day.values.astype("datetime64[D]") + 1)
    result["MONTH_END"], result["MONTH_START"] = left <= 2, since <= 2
    result["QUARTER_END"] = day.month.isin([3, 6, 9, 12]) & (left <= 5)
    result["YEAR_END"] = ((day.month == 12) & (day.day >= 20)) | ((day.month == 1) & (day.day <= 3))
    holidays = USFederalHolidayCalendar().holidays(day.min() - pd.Timedelta(days=7), day.max() + pd.Timedelta(days=14))
    result["US_HOLIDAY"] = day.isin(holidays)
    following = np.busday_offset(day.values.astype("datetime64[D]"), 1, roll="backward")
    result["DAY_BEFORE_US_HOLIDAY"] = np.isin(following, holidays.values.astype("datetime64[D]"))
    offset = (london.tz_localize(None) - new_york.tz_localize(None)) / HOUR
    result["CLOCKS_APART"] = offset != 5
    result["ASIA"] = london.hour < 7
    result["LONDON_MORNING"] = (london.hour >= 7) & (london.hour < 12)
    result["NEW_YORK_MORNING"] = (new_york.hour >= 8) & (new_york.hour < 12)
    result["NEW_YORK_AFTERNOON"] = (new_york.hour >= 12) & (new_york.hour < 17)
    return pd.DataFrame({name: np.asarray(value, bool) for name, value in result.items()}, index=times)


def table(hours: dict[str, pd.DataFrame], forecasts: dict[str, pd.DataFrame], releases: pd.DataFrame) -> pd.DataFrame:
    """One line for each window without a release: the V1 values, the real range and the facts known at its start."""
    price = {market: _price_facts(value) for market, value in hours.items()}
    parts = []
    for market, other in zip(MARKETS, reversed(MARKETS)):
        found = windows(forecasts[market], hours[market], releases, market)
        found = found[~found.releases.map(bool)]
        # A window starts when its last known candle ends.
        own, their = (price[name].set_axis(price[name].index + HOUR).reindex(found.index) for name in (market, other))
        known = own.known.eq(True) & their.known.eq(True)
        found, own, their = found[known], own[known], their[known]
        facts = _calendar_facts(found.index)
        for name in own.columns.intersection(list(FACTS)):
            facts[name] = own[name].astype(bool)
        facts["OTHER_PAIR_WIDE"] = their.LAST_4H_WIDE.astype(bool)
        facts["OTHER_PAIR_CALM"] = their.LAST_4H_CALM.astype(bool)
        facts["PAIRS_DIVERGE"] = (own.moved * their.moved < 0) & (own.moved.abs() > 1) & (their.moved.abs() > 1)
        mine = releases[releases.category.map(lambda name: market in CATEGORIES[name])].release_utc
        fed = releases[releases.category == "FED"].release_utc
        for name, moments, start, end in (
                ("RELEASE_JUST_PASSED", mine, -4, 0), ("RELEASE_YESTERDAY", mine, -28, -4),
                ("RELEASE_COMING", mine, 4, 28), ("FED_JUST_PASSED", fed, -24, 0), ("FED_COMING", fed, 4, 28)):
            facts[name] = _released(found.index, moments, start, end)
        parts.append(found[["real", *QUANTILES]].join(facts[list(FACTS)]).assign(market=market))
    return pd.concat(parts)


def read(path: str | Path, count: int) -> list[dict]:
    """The hypotheses of a file. A form error refuses the whole file, before any measure."""
    found = json.loads(Path(path).read_text(encoding="utf-8"))["hypotheses"]
    seen = set()
    for item in found:
        facts = tuple(sorted(item["facts"]))
        if not 1 <= len(set(facts)) == len(facts) <= 2 or set(facts) - FACTS.keys() or item["claim"] not in CLAIMS \
                or not item["mechanism"].strip() or (facts, item["claim"]) in seen:
            raise prices.InputError(f"hypothesis {item.get('id')}: one or two known facts, a claim, a mechanism, "
                                    "and no hypothesis twice")
        seen.add((facts, item["claim"]))
    if len(found) != count:
        raise prices.InputError(f"{path} holds {len(found)} hypotheses, and {count} are needed")
    return found


class Data:
    """The windows as arrays, because thousands of conditions read them."""

    def __init__(self, windows_table: pd.DataFrame):
        self.facts = {name: windows_table[name].to_numpy(bool) for name in FACTS}
        self.values = windows_table[QUANTILES].to_numpy(float)
        self.real = windows_table.real.to_numpy(float)
        self.ratio = self.real / windows_table.p50.to_numpy(float)
        self.market = windows_table.market.to_numpy()
        self.week = windows_table.index.tz_localize(None).to_period("W").asi8
        self.later = windows_table.index >= EVALUATION
        self.old = loss(self.values, self.real)

    def where(self, facts) -> np.ndarray:
        return np.logical_and.reduce([self.facts[name] for name in facts])


def _gain(data: Data, chosen: np.ndarray, factor: float) -> dict:
    """How much the factor lowers the loss on these windows, and the chance of such a gain without any."""
    old = data.old[chosen]
    new = loss(data.values[chosen] * factor, data.real[chosen])
    saved = pd.Series(old - new)
    week, market = data.week[chosen], data.market[chosen]
    weeks = len(np.unique(week))
    spread = (saved - saved.mean()).groupby(week).sum().to_numpy()
    error = float(np.sqrt((spread ** 2).sum() * weeks / (weeks - 1)) / len(saved))
    return {"gain": float(1 - new.sum() / old.sum()), "weeks": weeks,
            "chance": float(stats.t.sf(saved.mean() / error, weeks - 1)) if error > 0 else 1.0,
            "byMarket": {name: float(1 - new[market == name].sum() / old[market == name].sum())
                         for name in np.unique(market)}}


def measure(data: Data, facts) -> dict:
    """The factor is learned before 2024 and applied from 2024. The claimed direction plays no part here."""
    inside = data.where(facts)
    learning, evaluation = inside & ~data.later, inside & data.later
    result = {"share": float(inside.mean()) if len(inside) else 0.0, "learning": int(learning.sum()),
              "evaluation": int(evaluation.sum()), "factor": None, "gain": None, "chance": 1.0, "byMarket": {}}
    result["measurable"] = result["learning"] >= FEWEST_LEARNING and result["evaluation"] >= FEWEST_EVALUATION \
        and len(np.unique(data.week[evaluation])) >= FEWEST_WEEKS
    if result["measurable"]:
        factor = float(np.median(data.ratio[learning]) / np.median(data.ratio[~data.later]))
        result.update(factor=factor, **_gain(data, evaluation, factor))
    return result


def holds(result: dict, claim: str) -> bool:
    # The small margin keeps a factor of exactly 1.10 or 0.90.
    return result["measurable"] and CLAIMS[claim] * (result["factor"] - 1) >= USEFUL_FACTOR - 1e-9


def score(result: dict, claim: str) -> float:
    return result["gain"] if holds(result, claim) else 0.0


def survives(result: dict, claim: str, chance: float) -> bool:
    return holds(result, claim) and result["gain"] >= MINIMUM_GAIN and min(result["byMarket"].values()) > 0 \
        and chance < ERROR


def _class(share: float) -> int:
    return int(np.searchsorted(FREQUENCY_CLASSES, share, side="right"))


def judge(data: Data, llm: list[dict], obvious: list[dict]) -> dict:
    space = {tuple(sorted(facts)): None for size in (1, 2) for facts in combinations(FACTS, size)}
    for facts in space:
        space[facts] = measure(data, facts)
    listed = [("LLM", item) for item in llm] + [("OBVIOUS", item) for item in obvious]
    results = [space[tuple(sorted(item["facts"]))] for _, item in listed]
    chances = [result["chance"] if holds(result, item["claim"]) else 1.0
               for result, (_, item) in zip(results, listed)]
    hypotheses = [{**item, **result, "author": author, "chanceAfterAllAttempts": chance,
                   "score": score(result, item["claim"]), "survives": survives(result, item["claim"], chance)}
                  for (author, item), result, chance in zip(listed, results, adjusted(chances, len(listed)))]

    pools: dict[tuple, list[dict]] = {}
    for facts, result in space.items():
        if result["measurable"]:
            pools.setdefault((len(facts), _class(result["share"])), []).append(result)
    random = np.random.default_rng(321)
    total = np.zeros(LOTS)
    for item in llm:
        facts = tuple(sorted(item["facts"]))
        # A rare class can hold no measurable condition: the random side then gets the same 0 as the hypothesis.
        pool = pools.get((len(facts), _class(space[facts]["share"])), [])
        if pool:
            total += random.choice([score(result, item["claim"]) for result in pool], size=LOTS)
    average = {author: float(np.mean([found["score"] for found in hypotheses if found["author"] == author]))
               for author in ("LLM", "OBVIOUS")}
    beaten = float((total / len(llm) < average["LLM"]).mean())
    # An obvious idea that found nothing explains nothing, so only the surviving ones count.
    known = [found for found in hypotheses if found["author"] == "OBVIOUS" and found["survives"]]
    new = [found["id"] for found in hypotheses if found["author"] == "LLM" and found["survives"]
           and not any(set(item["facts"]) <= set(found["facts"]) and item["claim"] == found["claim"] for item in known)]

    everything = [(facts, claim, result) for facts, result in space.items() if result["measurable"] for claim in CLAIMS]
    corrected = adjusted([result["chance"] if holds(result, claim) else 1.0 for _, claim, result in everything],
                         len(everything))
    alone = sum(survives(result, claim, chance) for (_, claim, result), chance in zip(everything, corrected))
    return {"hypotheses": hypotheses, "average": average, "shareOfRandomLotsBeaten": beaten, "newSurvivors": new,
            "wholeList": {"tested": len(everything), "survivors": alone},
            "verdict": "LLM_ADDS_VALUE" if beaten > BEATEN and average["LLM"] > average["OBVIOUS"] and new
            else "NOT_SHOWN"}


def confirm(data: Data, kept: list[dict]) -> list[dict]:
    """The frozen factors on prices never used before."""
    results = []
    for item in kept:
        chosen = data.where(item["facts"])
        enough = chosen.sum() >= FEWEST_EVALUATION and len(np.unique(data.week[chosen])) >= FEWEST_WEEKS
        found = _gain(data, chosen, item["factor"]) if enough else {"gain": None, "chance": 1.0, "byMarket": {}}
        results.append({"id": item["id"], "author": item["author"], "facts": item["facts"], "claim": item["claim"],
                        "factor": item["factor"], "windows": int(chosen.sum()), **found})
    for result, chance in zip(results, adjusted([result["chance"] for result in results], len(results))):
        result["chanceAfterAllAttempts"] = chance
        result["verdict"] = "CONFIRMED" if result["gain"] is not None and result["gain"] >= MINIMUM_GAIN \
            and min(result["byMarket"].values()) > 0 and chance < ERROR else "NOT_CONFIRMED"
    return results


def best(hypotheses: list[dict]) -> list[dict]:
    """The survivors with the highest gain. The same hypothesis from both files counts once."""
    unique = {(tuple(sorted(item["facts"])), item["claim"]): item for item in hypotheses if item["survives"]}
    return sorted(unique.values(), key=lambda item: -item["gain"])[:CONFIRMED_AT_MOST]


def _file_digest(path: str) -> str:
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="conditions", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("search", "confirm"):
        command = commands.add_parser(name)
        for option in ("--prices", "--forecasts", "--releases", "--journal"):
            command.add_argument(option, required=True)
        if name == "search":
            command.add_argument("--llm", required=True)
            command.add_argument("--obvious", required=True)
    options = parser.parse_args(argv)
    journal = Journal(options.journal)
    done = {entry["kind"]: entry for entry in journal.entries if entry.get("experiment") == EXPERIMENT}
    kind = "STUDY" if options.command == "search" else "CONFIRMATION"
    if kind in done:
        raise SystemExit(f"the {options.command} already ran once")
    # Every refusal comes before the prices are read.
    if options.command == "search":
        llm, obvious = read(options.llm, LLM_COUNT), read(options.obvious, OBVIOUS_COUNT)
    else:
        if "STUDY" not in done:
            raise SystemExit("run the search first")
        kept = best(done["STUDY"]["hypotheses"])
        if not kept:
            raise SystemExit("no hypothesis survived the search: nothing to confirm")
    hours, forecasts = {}, {}
    for market in MARKETS:
        hours[market] = prices.hourly(prices.load(options.prices, market))
        forecasts[market] = pd.read_csv(Path(options.forecasts) / f"{market}.csv")
        forecasts[market].index = pd.to_datetime(forecasts[market].pop("timestamp"), utc=True)
    releases = read_releases(options.releases)
    data = Data(table(hours, forecasts, releases))
    entry = {"kind": kind, "experiment": EXPERIMENT, "prices": prices.fingerprint(hours),
             "from": min(value.index[0] for value in hours.values()).isoformat(),
             "to": max(value.index[-1] for value in hours.values()).isoformat(),
             "releases": _file_digest(options.releases)}
    if options.command == "search":
        found = judge(data, llm, obvious)
        entry |= {"attempts": len(found["hypotheses"]), "files": {"llm": _file_digest(options.llm),
                                                                  "obvious": _file_digest(options.obvious)}, **found}
    else:
        entry |= {"attempts": len(kept), "results": confirm(data, kept)}
    journal.add(entry)
    print(json.dumps(entry, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
