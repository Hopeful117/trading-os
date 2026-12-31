"""How a request is written for a model: the same facts, in less text. Standard library only.

A list of candles is written once as column names and rows, with what all its candles share said once.
A source reference repeated in one string is said once, with how many times.
"""
from __future__ import annotations

import json
from typing import Any

SERIES = "candle_series"
REPEATED = "repeated_reference"
CANDLE_FIELDS = {"openTime", "open", "high", "low", "close"}

NOTES = {
    SERIES: (f"A '{SERIES}' is a list of candles: each row of 'rows' holds the values of 'columns' in order, "
             "and the fields of 'shared' apply to every candle."),
    REPEATED: f"A '{REPEATED}' is one source reference which applies 'times' times.",
}


def compact(value: Any) -> Any:
    if isinstance(value, list):
        return _series(value) if _is_series(value) else [compact(item) for item in value]
    if isinstance(value, dict):
        return {key: _reference(item) if key == "sourceReference" else compact(item) for key, item in value.items()}
    return value


def expand(value: Any) -> Any:
    """The reverse of compact. A value written without it is returned unchanged."""
    if isinstance(value, list):
        return [expand(item) for item in value]
    if not isinstance(value, dict):
        return value
    if set(value) == {SERIES}:
        series = value[SERIES]
        return [{**expand(series["shared"]), **{name: expand(cell) for name, cell in zip(series["columns"], row)}}
                for row in series["rows"]]
    if set(value) == {REPEATED}:
        return ",".join([value[REPEATED]["value"]] * value[REPEATED]["times"])
    return {key: expand(item) for key, item in value.items()}


def render(payload: dict) -> tuple[str, list[str]]:
    """The message of a request, and what the instruction must say to read it."""
    message = json.dumps(compact(payload), separators=(",", ":"))
    return message, [note for marker, note in NOTES.items() if f'"{marker}":' in message]


def _is_series(items: list) -> bool:
    return (len(items) > 1 and all(isinstance(item, dict) for item in items)
            and CANDLE_FIELDS <= set(items[0]) and all(set(item) == set(items[0]) for item in items))


def _series(candles: list[dict]) -> dict:
    # Compared as text: 1, 1.0 and true are equal in Python and are not the same fact.
    shared = [name for name in candles[0]
              if len({json.dumps(candle[name], sort_keys=True) for candle in candles}) == 1]
    columns = [name for name in candles[0] if name not in shared]
    return {SERIES: {"shared": {name: compact(candles[0][name]) for name in shared},
                     "columns": columns,
                     "rows": [[compact(candle[name]) for name in columns] for candle in candles]}}


def _reference(value: Any) -> Any:
    if not isinstance(value, str):
        return compact(value)
    parts = value.split(",")
    if len(parts) > 1 and len(set(parts)) == 1:
        return {REPEATED: {"value": parts[0], "times": len(parts)}}
    return value
