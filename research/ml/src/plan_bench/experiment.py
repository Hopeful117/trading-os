"""The list of rules, written in a file before the results are known."""
from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from itertools import product
from pathlib import Path

import pandas as pd

from .ideas import IDEAS
from .prices import InputError


@dataclass(frozen=True)
class Market:
    pip: float
    cost_pips: float
    # Commission and bad fills, when the spread of each hour replaces the fixed cost.
    other_cost_pips: float | None = None


@dataclass(frozen=True)
class Rule:
    idea: str
    stop_atr: float
    target_r: float
    max_hours: int

    @property
    def name(self) -> str:
        return f"{self.idea} stop={self.stop_atr:g}ATR target={self.target_r:g}R max={self.max_hours}h"


@dataclass(frozen=True)
class Experiment:
    name: str
    markets: dict[str, Market]
    final_from: pd.Timestamp
    rules: tuple[Rule, ...]

    def rule_id(self, rule: Rule) -> str:
        """The same rule on other markets is another attempt. The costs are not a part of the rule."""
        text = json.dumps([rule.name, sorted(self.markets)])
        return hashlib.sha256(text.encode()).hexdigest()[:12]

    def filters(self, model: str) -> list[Filter]:
        groups = {}
        for rule in self.rules:
            groups.setdefault((rule.stop_atr, rule.target_r, rule.max_hours), []).append(rule)
        return [Filter(model, tuple(rules)) for rules in groups.values()]

    def filter_id(self, value: Filter) -> str:
        text = json.dumps([value.name, sorted(rule.idea for rule in value.rules), sorted(self.markets)])
        return hashlib.sha256(text.encode()).hexdigest()[:12]


@dataclass(frozen=True)
class Filter:
    """One model for all the rules with the same stop, target and duration."""
    model: str
    rules: tuple[Rule, ...]

    @property
    def name(self) -> str:
        rule = self.rules[0]
        return (f"{self.model} {len(self.rules)} ideas stop={rule.stop_atr:g}ATR target={rule.target_r:g}R "
                f"max={rule.max_hours}h")


def read(path: str | Path) -> Experiment:
    value = json.loads(Path(path).read_text(encoding="utf-8"))
    try:
        markets = {name: Market(float(item["pip"]), float(item["costPips"]),
                                float(item["otherCostPips"]) if "otherCostPips" in item else None) for name, item in value["markets"].items()}
        rules = tuple(Rule(idea, float(stop), float(target), int(group["maxHours"]))
                      for group in value["rules"]
                      for idea, stop, target in product(group["ideas"], group["stopsInAtr"], group["targetsInR"]))
        final_from = pd.Timestamp(value["finalFrom"])
        name = str(value["name"])
    except (KeyError, TypeError) as error:
        raise InputError(f"incomplete rules file: {error}") from error
    unknown = {rule.idea for rule in rules} - IDEAS.keys()
    if unknown or not rules or len(set(rules)) != len(rules) or final_from.tzinfo is None:
        raise InputError(f"unknown idea {sorted(unknown)}, no rule, the same rule twice, or a date without time zone")
    if any(item.pip <= 0 or item.cost_pips <= 0 or (item.other_cost_pips is not None and item.other_cost_pips <= 0)
           for item in markets.values()) or not markets:
        raise InputError("each market needs a pip and a cost above zero")
    if any(rule.stop_atr <= 0 or rule.target_r <= 0 or rule.max_hours < 1 for rule in rules):
        raise InputError("a stop, a target or a duration is not above zero")
    return Experiment(name, markets, final_from, rules)
