"""Read exported candles: timestamp,open,high,low,close,volume, with the opening time in UTC."""
from __future__ import annotations

import hashlib
from pathlib import Path

import pandas as pd

COLUMNS = ["open", "high", "low", "close"]


class InputError(ValueError):
    pass


def files_of(folder: str | Path, market: str) -> list[Path]:
    root = Path(folder)
    files = sorted([*root.glob(f"{market}/*.csv"), *root.glob(f"{market}*.csv")])
    if not files:
        raise InputError(f"no price file for {market} in {root}")
    return files


def load(folder: str | Path, market: str) -> pd.DataFrame:
    frames = [pd.read_csv(path) for path in files_of(folder, market)]
    candles = pd.concat(frames, ignore_index=True)
    candles["timestamp"] = pd.to_datetime(candles["timestamp"], utc=True)
    candles = candles[["timestamp", *COLUMNS]].drop_duplicates().set_index("timestamp").sort_index()
    if candles.index.has_duplicates:
        raise InputError(f"two different candles of {market} have the same time")
    body = candles[["open", "close"]]
    if candles.isna().any().any() or (candles <= 0).any().any() \
            or (candles.high < body.max(axis=1)).any() or (candles.low > body.min(axis=1)).any():
        raise InputError(f"a candle of {market} is not coherent")
    return candles


def hourly(candles: pd.DataFrame) -> pd.DataFrame:
    hours = candles.resample("1h").agg({"open": "first", "high": "max", "low": "min", "close": "last"}).dropna()
    previous = hours.close.shift()
    true_range = pd.concat([hours.high, previous], axis=1).max(axis=1) - pd.concat([hours.low, previous], axis=1).min(axis=1)
    return hours.assign(atr=true_range.rolling(14).mean())


def fingerprint(candles: dict[str, pd.DataFrame]) -> str:
    digest = hashlib.sha256()
    for market in sorted(candles):
        digest.update(market.encode())
        digest.update(candles[market].index.asi8.tobytes())
        digest.update(candles[market][COLUMNS].to_numpy(float).tobytes())
    return digest.hexdigest()
