"""Invented prices for the tests of plan_bench."""
import numpy as np
import pandas as pd

# With few steps, the price jumps over a stop, and a stop filled at its exact price would create a false gain.
STEPS = 600


def candles(seed: int, weeks: int = 60, push: float = 0.0, start: str = "2023-01-02") -> pd.DataFrame:
    """Hours of a random walk, closed on weekends. With a push, a close outside the last 24 hours continues for a day."""
    random = np.random.default_rng(seed)
    times = pd.date_range(start, periods=weeks * 7 * 24, freq="1h", tz="UTC")
    local = times.tz_convert("America/New_York")
    times = times[(local.dayofweek < 4) | ((local.dayofweek == 4) & (local.hour < 17)) | ((local.dayofweek == 6) & (local.hour >= 17))]
    steps = random.normal(0, 0.0014 / STEPS ** 0.5, (len(times), STEPS))
    price, rows, side, until = 1.1, [], 0, -1
    highs, lows = np.zeros(len(times)), np.zeros(len(times))
    for index in range(len(times)):
        drift = side * push if index <= until else 0.0
        path = price + np.cumsum(steps[index] + drift / STEPS)
        highs[index], lows[index] = max(price, path.max()), min(price, path.min())
        rows.append((price, highs[index], lows[index], path[-1]))
        price = path[-1]
        if index >= 24:
            if price > highs[index - 24:index].max():
                side, until = 1, index + 24
            elif price < lows[index - 24:index].min():
                side, until = -1, index + 24
    return pd.DataFrame(rows, columns=["open", "high", "low", "close"], index=times.rename("timestamp"))
