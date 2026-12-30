"""The usual spread of each hour of the day, saved from GET /api/v1/markets/{marketId}/usual-spreads."""
from __future__ import annotations

import json
from dataclasses import dataclass
from pathlib import Path

import numpy as np

from .prices import InputError

ZONE = "America/New_York"


@dataclass(frozen=True)
class Spreads:
    """In price, with one value for each hour from 0 to 23 in New York."""
    average: np.ndarray
    maximum: np.ndarray
    fewest_days: int

    def summary(self) -> dict:
        return {"average": self.average.tolist(), "usualMaximum": self.maximum.tolist(), "fewestDays": self.fewest_days}


NONE = Spreads(np.zeros(24), np.zeros(24), 0)


def load(folder: str | Path, market: str) -> Spreads:
    path = Path(folder) / f"{market}.json"
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
        hours = {int(item["hour"]): item for item in value["hours"]}
        zone = value["timeZone"]
        missing = sorted(set(range(24)) - hours.keys())
        if missing or zone != ZONE:
            raise InputError(f"{path}: no spread for the hours {missing}, or a time zone other than {ZONE}")
        ordered = [hours[hour] for hour in range(24)]
        average = np.array([float(item["averageSpread"]) for item in ordered])
        maximum = np.array([float(item["usualMaximumSpread"]) for item in ordered])
        days = min(int(item["days"]) for item in ordered)
    except (KeyError, TypeError) as error:
        raise InputError(f"incomplete spreads in {path}: {error}") from error
    if not (np.isfinite(maximum).all() and (average >= 0).all() and (maximum >= average).all()) or days < 1:
        raise InputError(f"a spread in {path} is not coherent")
    return Spreads(average, maximum, days)
