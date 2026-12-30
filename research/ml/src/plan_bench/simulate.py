"""Simulate one rule on one market, one position at a time. Results are in R: 1 R is the amount risked."""
from __future__ import annotations

import numpy as np
import pandas as pd

from .experiment import Market, Rule
from .ideas import IDEAS
from .spreads import NONE, Spreads

WARM_UP_HOURS = 500
MARKET_ZONE = "America/New_York"
FRIDAY_CLOSE = 17
LAST_ENTRY_HOURS = 4
# Around the daily pause the spread was up to 100 times wider than in the day, so no trade starts there.
PAUSE_HOURS = (17, 18)


def _hours_to_weekend(times: pd.DatetimeIndex) -> np.ndarray:
    """Hours before the close of Friday at 17:00 in New York. Zero or less during the weekend."""
    local = times.tz_convert(MARKET_ZONE)
    return (4 - local.dayofweek.to_numpy()) * 24 + FRIDAY_CLOSE - local.hour.to_numpy()


def _monday(times: np.ndarray) -> np.ndarray:
    days = times.astype("datetime64[D]").astype(int)
    return (days + 3) // 7


class Bench:
    """Keeps the hours and the signals of one market, because all the rules use them."""

    def __init__(self, candles: pd.DataFrame, hours: pd.DataFrame, market: Market, spreads: Spreads | None = None):
        self.cost = market.cost_pips if spreads is None else market.other_cost_pips
        self.pip = market.pip
        hour = candles.index.tz_convert(MARKET_ZONE).hour.to_numpy()
        self.spread, self.widest = (values[hour] for values in ((spreads or NONE).average, (spreads or NONE).maximum))
        self.times = candles.index.tz_localize(None).to_numpy("datetime64[ns]")
        self.open, self.high, self.low, self.close = (candles[name].to_numpy(float)
                                                      for name in ("open", "high", "low", "close"))
        self.hours = hours
        decided = hours.index + pd.Timedelta(hours=1)
        self.decided = decided.tz_localize(None).to_numpy("datetime64[ns]")
        self.left = _hours_to_weekend(decided)
        # Sunday evening belongs to the next week.
        local = decided.tz_convert(MARKET_ZONE)
        sunday = (local.dayofweek == 6) & (local.hour >= FRIDAY_CLOSE)
        self.left = np.where(sunday, self.left + 7 * 24, self.left)
        self.pause = np.isin(local.hour.to_numpy(), PAUSE_HOURS)
        self.first = np.searchsorted(self.times, self.decided)
        self.atr = hours.atr.to_numpy(float)
        self.signals = {}

    def signal(self, idea: str) -> np.ndarray:
        if idea not in self.signals:
            self.signals[idea] = IDEAS[idea](self.hours)
        return self.signals[idea]

    def trades(self, rule: Rule) -> pd.DataFrame:
        signal = self.signal(rule.idea)
        usable = (signal != 0) & (np.arange(len(signal)) >= WARM_UP_HOURS) & (self.left >= LAST_ENTRY_HOURS) \
            & (self.atr > 0) & ~self.pause
        rows = []
        free_from = 0
        for index in np.flatnonzero(usable):
            start = self.first[index]
            if start < free_from or start >= len(self.times):
                continue
            decided = self.decided[index]
            # The order is sent at the next price. A hole in the prices gives no trade.
            if self.times[start] != decided:
                continue
            hours = min(rule.max_hours, self.left[index] - 1)
            deadline = decided + np.timedelta64(int(hours), "h")
            end = np.searchsorted(self.times, deadline)
            if end >= len(self.times):
                break
            result, last = self._outcome(start, end, int(signal[index]), rule.stop_atr * self.atr[index], rule.target_r)
            free_from = last + 1
            risk_pips = rule.stop_atr * self.atr[index] / self.pip
            rows.append((decided, int(signal[index]), risk_pips, result, result - self.cost / risk_pips))
        trades = pd.DataFrame(rows, columns=["at", "side", "risk_pips", "gross", "net"])
        return trades.assign(week=_monday(trades["at"].to_numpy("datetime64[ns]")) if len(trades) else [])

    def _outcome(self, start: int, end: int, side: int, risk: float, target: float) -> tuple[float, int]:
        """The candles are BID. A purchase pays the spread when it opens, and a sale when it closes. The widest usual
        spread of the hour can reach the stop of a sale: nobody knows if it came with the highest price, so it counts."""
        entry = self.open[start] + (self.spread[start] if side > 0 else 0)
        closing = np.zeros(end - start) if side > 0 else self.spread[start:end]
        if side > 0:
            against, towards = entry - self.low[start:end], self.high[start:end] - entry
        else:
            against, towards = self.high[start:end] + self.widest[start:end] - entry, entry - self.low[start:end] - closing
        stopped = np.flatnonzero(against >= risk)
        reached = np.flatnonzero(towards >= target * risk)
        stop = stopped[0] if len(stopped) else end
        goal = reached[0] if len(reached) else end
        # In the same candle, nobody knows which one came first: the loss is kept.
        if stop <= goal and stop < end:
            opened = side * (self.open[start + stop] + closing[stop] - entry) / risk
            return min(-1.0, opened), start + stop
        if goal < end:
            return target, start + goal
        return side * (self.close[end - 1] + closing[-1] - entry) / risk, end - 1
