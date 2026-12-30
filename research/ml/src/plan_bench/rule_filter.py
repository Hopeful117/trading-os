"""Learn from the past trades which ones to skip. One simple model is shared by all the ideas."""
from __future__ import annotations

import numpy as np
import pandas as pd

from . import verdict
from .simulate import MARKET_ZONE, Bench

# A change in the facts, the model or these settings needs a new name, so that its past results stay true.
NAME = "SHARED_RIDGE_V1"
FACTS = ("hour_sine", "hour_cosine", "volatility_change", "volatility", "move_4h", "move_24h", "move_120h",
         "distance_from_average", "size_of_last_day")
TOWARDS_THE_TRADE = [FACTS.index(name) for name in ("move_4h", "move_24h", "move_120h", "distance_from_average")]
PENALTY = 30.0
FIRST_WEEKS = 16
BLOCK_WEEKS = 4
MINIMUM_PAST_TRADES = 60
MIXES = 200
BEATS_MIXED_DATA = 0.05
WEEK = np.timedelta64(7, "D")


def facts(bench: Bench, trades: pd.DataFrame) -> np.ndarray:
    """What was known at each entry, from finished hours only. The moves are positive when they go with the trade."""
    hours = bench.hours
    close, atr = hours.close, hours.atr
    hour = (hours.index + pd.Timedelta(hours=1)).tz_convert(MARKET_ZONE).hour.to_numpy()
    known = pd.DataFrame({
        "hour_sine": np.sin(2 * np.pi * hour / 24), "hour_cosine": np.cos(2 * np.pi * hour / 24),
        "volatility_change": np.log(atr / atr.rolling(480).mean()), "volatility": np.log(atr / bench.pip),
        **{f"move_{span}h": (close - close.shift(span)) / (atr * np.sqrt(span)) for span in (4, 24, 120)},
        "distance_from_average": (close - close.rolling(100).mean()) / atr,
        "size_of_last_day": (hours.high.rolling(24).max() - hours.low.rolling(24).min()) / atr,
    }, index=hours.index)[list(FACTS)]
    opened = pd.DatetimeIndex(trades["at"]).tz_localize("UTC") - pd.Timedelta(hours=1)
    values = known.reindex(opened).to_numpy(float)
    values[:, TOWARDS_THE_TRADE] *= trades["side"].to_numpy(float)[:, None]
    return values


def _blocks(trades: pd.DataFrame, longest: np.timedelta64) -> list[tuple[np.ndarray, np.ndarray]]:
    """The past trades and the next ones, block after block. A past trade was closed before its block starts."""
    opened = trades["at"].to_numpy("datetime64[ns]")
    # 1970-01-05 was a Monday.
    monday = np.datetime64("1970-01-05", "ns")
    first = monday + (opened.min() - monday) // WEEK * WEEK + FIRST_WEEKS * WEEK
    result = []
    for start in np.arange(first, opened.max() + np.timedelta64(1, "ns"), BLOCK_WEEKS * WEEK):
        past = np.flatnonzero(opened <= start - longest)
        following = np.flatnonzero((opened >= start) & (opened < start + BLOCK_WEEKS * WEEK))
        if len(past) >= MINIMUM_PAST_TRADES and len(following):
            result.append((past, following))
    return result


def _kept(values: np.ndarray, ideas: np.ndarray, net: np.ndarray, blocks) -> np.ndarray:
    """The trades with an expected result above zero, from a ridge regression on the past trades."""
    kept = np.zeros(len(net), bool)
    table = np.hstack([values, ideas])
    for past, following in blocks:
        middle, width = table[past].mean(axis=0), table[past].std(axis=0)
        width[width < 1e-12] = 1.0
        known, usual = (table[past] - middle) / width, net[past].mean()
        weights = np.linalg.solve(known.T @ known + PENALTY * np.eye(table.shape[1]), known.T @ (net[past] - usual))
        kept[following] = usual + (table[following] - middle) / width @ weights > 0
    return kept


def _mixed(values: np.ndarray, ideas: np.ndarray, random: np.random.Generator) -> np.ndarray:
    """The facts of another trade of the same idea: what the model could learn from them is lost."""
    result = values.copy()
    for idea in range(ideas.shape[1]):
        rows = np.flatnonzero(ideas[:, idea])
        result[rows] = values[random.permutation(rows)]
    return result


def study(trades: pd.DataFrame, values: np.ndarray, max_hours: int) -> dict:
    """Compare the kept trades with all the trades of the same weeks, and with a model that learned from mixed facts."""
    usable = np.isfinite(values).all(axis=1)
    trades, values = trades[usable].reset_index(drop=True), values[usable]
    ideas = pd.get_dummies(trades["idea"]).to_numpy(float)
    net = trades["net"].to_numpy(float)
    blocks = _blocks(trades, np.timedelta64(max_hours, "h")) if len(trades) else []
    seen = np.zeros(len(trades), bool)
    for _, following in blocks:
        seen[following] = True
    kept = _kept(values, ideas, net, blocks)
    everything = verdict.measure(trades[seen])
    result = verdict.measure(trades[kept])
    random = np.random.default_rng(0)
    # The total counts, so a model that keeps one lucky trade does not win.
    total = net[kept].sum()
    better = sum(net[_kept(_mixed(values, ideas, random), ideas, net, blocks)].sum() >= total for _ in range(MIXES)) \
        if blocks else MIXES
    return result | {"allTrades": everything["trades"], "allNet": everything["net"],
                     "chanceWithMixedFacts": (better + 1) / (MIXES + 1)}


def decide(result: dict, chance: float) -> str:
    """A proven gain is not enough: the facts must have helped."""
    decision = verdict.decide(result, chance, verdict.WORTH_A_FINAL_CHECK)
    if decision == verdict.WORTH_A_FINAL_CHECK and result["chanceWithMixedFacts"] > BEATS_MIXED_DATA:
        return verdict.NO_ADVANTAGE
    return decision
