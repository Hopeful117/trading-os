"""Entry ideas. Each one gives +1 (buy), -1 (sell) or 0 at the end of each hour, from finished hours only.

A change in an idea needs a new name, so that its past results stay true.
"""
from __future__ import annotations

from collections.abc import Callable

import numpy as np
import pandas as pd


def _signal(buy, sell) -> np.ndarray:
    return np.where(np.asarray(buy, bool), 1, np.where(np.asarray(sell, bool), -1, 0))


def _average(hours: pd.DataFrame, span: int) -> pd.Series:
    return hours.close.ewm(span=span, adjust=False).mean()


def _trend(hours: pd.DataFrame) -> tuple[pd.Series, pd.Series]:
    middle, slow = _average(hours, 80), _average(hours, 200)
    return (middle > slow) & (middle > middle.shift(12)), (middle < slow) & (middle < middle.shift(12))


def _day_before(hours: pd.DataFrame) -> tuple[pd.Series, pd.Series]:
    return hours.high.rolling(24).max().shift(), hours.low.rolling(24).min().shift()


def pullback_in_trend(hours):
    up, down = _trend(hours)
    fast = _average(hours, 20)
    before, fast_before = hours.close.shift(), fast.shift()
    return _signal(up & (before < fast_before) & (hours.close > fast),
                   down & (before > fast_before) & (hours.close < fast))


def breakout_24h(hours):
    high, low = _day_before(hours)
    return _signal(hours.close > high, hours.close < low)


def breakout_24h_with_trend(hours):
    up, down = _trend(hours)
    high, low = _day_before(hours)
    return _signal((hours.close > high) & up, (hours.close < low) & down)


def failed_breakout_24h(hours):
    high, low = _day_before(hours)
    return _signal((hours.low < low) & (hours.close > low), (hours.high > high) & (hours.close < high))


def fade_far_from_average(hours):
    distance = (hours.close - _average(hours, 20)) / hours.atr
    return _signal((distance < -2) & (distance.shift() >= -2), (distance > 2) & (distance.shift() <= 2))


def london_breaks_the_night(hours):
    """Between 07:00 and 11:00 in London, a close outside the prices of the night, from 00:00 to 07:00."""
    local = hours.index.tz_convert("Europe/London")
    day, hour = local.strftime("%Y-%m-%d"), local.hour
    night = hours[hour < 7].groupby(day[hour < 7]).agg(high=("high", "max"), low=("low", "min")).reindex(day)
    morning = (hour >= 7) & (hour < 11)
    return _signal(morning & (hours.close.to_numpy() > night.high.to_numpy()),
                   morning & (hours.close.to_numpy() < night.low.to_numpy()))


def breakout_after_a_quiet_day(hours):
    """Quiet: the last 24 hours were among the 25 % smallest of the last 480."""
    size = hours.high.rolling(24).max() - hours.low.rolling(24).min()
    quiet = (size < size.rolling(480).quantile(0.25)).shift(fill_value=False)
    high, low = _day_before(hours)
    return _signal(quiet & (hours.close > high), quiet & (hours.close < low))


IDEAS: dict[str, Callable[[pd.DataFrame], np.ndarray]] = {
    function.__name__.upper() + "_V1": function for function in (
        pullback_in_trend, breakout_24h, breakout_24h_with_trend, failed_breakout_24h, fade_far_from_average,
        london_breaks_the_night, breakout_after_a_quiet_day)
}
