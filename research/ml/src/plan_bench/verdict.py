"""Separate an advantage from luck. The trades of one week count together, because they share the same market."""
from __future__ import annotations

import numpy as np
import pandas as pd
from scipy import stats

MINIMUM_TRADES = 100
MINIMUM_WEEKS = 26
USEFUL_R = 0.1
ERROR = 0.05

WORTH_A_FINAL_CHECK = "WORTH_A_FINAL_CHECK"
NO_ADVANTAGE = "NO_ADVANTAGE"
NOT_ENOUGH_DATA = "NOT_ENOUGH_DATA"
PROVEN = "PROVEN"


def measure(trades: pd.DataFrame) -> dict:
    """Average result after costs, its 95 % interval, and the chance of such a result without any advantage."""
    count, weeks = len(trades), int(trades.week.nunique())
    result = {"trades": count, "weeks": weeks, "wins": None, "gross": None, "net": None, "low": None, "high": None, "chance": 1.0}
    if count == 0:
        return result
    net = float(trades.net.mean())
    result.update(wins=float((trades.net > 0).mean()), gross=float(trades.gross.mean()), net=net)
    if weeks < 2:
        return result
    difference = (trades.net - net).groupby(trades.week).sum().to_numpy()
    error = float(np.sqrt((difference ** 2).sum() * weeks / (weeks - 1)) / count)
    if error == 0:
        return result
    width = float(stats.t.ppf(0.975, weeks - 1)) * error
    result.update(low=net - width, high=net + width, chance=float(stats.t.sf(net / error, weeks - 1)))
    return result


def adjusted(chances: list[float], attempts: int) -> list[float]:
    """Holm, with every rule ever tried: the more we try, the more luck looks like an advantage."""
    if attempts < len(chances):
        raise ValueError("there are fewer attempts than rules")
    order = np.argsort(chances, kind="stable")
    values, highest = [1.0] * len(chances), 0.0
    for rank, index in enumerate(order):
        highest = max(highest, min(1.0, chances[index] * (attempts - rank)))
        values[index] = highest
    return values


def decide(result: dict, chance: float, success: str) -> str:
    if result["trades"] < MINIMUM_TRADES or result["weeks"] < MINIMUM_WEEKS or result["high"] is None:
        return NOT_ENOUGH_DATA
    if chance < ERROR and result["net"] > 0:
        return success
    return NO_ADVANTAGE if result["high"] < USEFUL_R else NOT_ENOUGH_DATA
