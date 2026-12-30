"""Run a list of rules, filter their trades, or judge one rule once on the last part of the prices."""
from __future__ import annotations

import numpy as np
import pandas as pd

from . import prices, rule_filter, verdict
from .experiment import Experiment, Filter, Rule
from .journal import Journal
from .prices import InputError
from .simulate import WARM_UP_HOURS, Bench
from .spreads import Spreads

ByMarket = dict[str, Spreads] | None


def _trades(benches: dict[str, Bench], rule: Rule) -> pd.DataFrame:
    return pd.concat([bench.trades(rule).assign(market=market) for market, bench in benches.items()], ignore_index=True)


def _benches(experiment: Experiment, candles: dict[str, pd.DataFrame], spreads: ByMarket) -> dict[str, Bench]:
    if spreads and any(market.other_cost_pips is None for market in experiment.markets.values()):
        raise InputError("with the spread of each hour, each market needs otherCostPips")
    return {market: Bench(candles[market], prices.hourly(candles[market]), experiment.markets[market],
                          spreads[market] if spreads else None)
            for market in experiment.markets}


def _rounded(result: dict) -> dict:
    return {key: round(value, 6) if isinstance(value, float) else value for key, value in result.items()}


def _entry(kind: str, experiment: Experiment, candles: dict[str, pd.DataFrame], spreads: ByMarket) -> dict:
    return {"kind": kind, "experiment": experiment.name, "prices": prices.fingerprint(candles),
            "from": min(value.index[0] for value in candles.values()).isoformat(),
            "to": max(value.index[-1] for value in candles.values()).isoformat(),
            "costPips": {name: market.other_cost_pips if spreads else market.cost_pips
                         for name, market in experiment.markets.items()},
            **({"spreadByHour": {name: value.summary() for name, value in sorted(spreads.items())}} if spreads else {})}


def _before_the_final_part(experiment: Experiment, candles: dict[str, pd.DataFrame]) -> dict[str, pd.DataFrame]:
    """The prices of the final part are removed before any calculation."""
    known = {market: value[value.index < experiment.final_from] for market, value in candles.items()}
    if any(value.empty for value in known.values()):
        raise InputError("a market has no price before the final part")
    return known


def run(experiment: Experiment, candles: dict[str, pd.DataFrame], journal: Journal,
        spreads: ByMarket = None) -> dict:
    known = _before_the_final_part(experiment, candles)
    benches = _benches(experiment, known, spreads)
    ids = [experiment.rule_id(rule) for rule in experiment.rules]
    attempts = len(journal.tried() | set(ids))
    results = [verdict.measure(_trades(benches, rule)) for rule in experiment.rules]
    chances = verdict.adjusted([result["chance"] for result in results], attempts)
    entry = _entry("RUN", experiment, known, spreads) | {"attempts": attempts, "rules": [
        {"id": identity, "rule": rule.name, **_rounded(result), "chanceAfterAllAttempts": round(chance, 6),
         "verdict": verdict.decide(result, chance, verdict.WORTH_A_FINAL_CHECK)}
        for identity, rule, result, chance in zip(ids, experiment.rules, results, chances)]}
    journal.add(entry)
    return entry


def _filter(benches: dict[str, Bench], group: Filter) -> dict:
    trades, values = [], []
    for rule in group.rules:
        for bench in benches.values():
            found = bench.trades(rule)
            trades.append(found.assign(idea=rule.idea))
            values.append(rule_filter.facts(bench, found))
    return rule_filter.study(pd.concat(trades, ignore_index=True), np.vstack(values), group.rules[0].max_hours)


def run_filters(experiment: Experiment, candles: dict[str, pd.DataFrame], journal: Journal,
                spreads: ByMarket = None) -> dict:
    """Each filter is one more attempt, counted together with the rules."""
    known = _before_the_final_part(experiment, candles)
    benches = _benches(experiment, known, spreads)
    groups = experiment.filters(rule_filter.NAME)
    ids = [experiment.filter_id(group) for group in groups]
    attempts = len(journal.tried() | set(ids))
    results = [_filter(benches, group) for group in groups]
    chances = verdict.adjusted([result["chance"] for result in results], attempts)
    entry = _entry("FILTER", experiment, known, spreads) | {"attempts": attempts, "rules": [
        {"id": identity, "rule": group.name, **_rounded(result), "chanceAfterAllAttempts": round(chance, 6),
         "verdict": rule_filter.decide(result, chance)}
        for identity, group, result, chance in zip(ids, groups, results, chances)]}
    journal.add(entry)
    return entry


def judge(experiment: Experiment, rule_id: str, candles: dict[str, pd.DataFrame], journal: Journal,
          spreads: ByMarket = None) -> dict:
    """Once for each rule. Prices before the final part only prepare the averages."""
    rule = next((rule for rule in experiment.rules if experiment.rule_id(rule) == rule_id), None)
    if rule is None:
        raise InputError(f"no rule {rule_id} in this file")
    if rule_id in journal.judged():
        raise InputError(f"the rule {rule_id} already had its final check")
    if not journal.deserves_final_check(rule_id):
        raise InputError(f"the rule {rule_id} did not pass the first part")
    final = {market: value[value.index >= experiment.final_from - pd.Timedelta(hours=3 * WARM_UP_HOURS)]
             for market, value in candles.items()}
    weeks = min((value.index[-1] - experiment.final_from).days // 7 for value in final.values())
    if weeks < verdict.MINIMUM_WEEKS:
        raise InputError(f"the final part has {weeks} weeks, and {verdict.MINIMUM_WEEKS} are needed. Nothing was read")
    trades = _trades(_benches(experiment, final, spreads), rule)
    start = experiment.final_from.tz_convert("UTC").tz_localize(None)
    result = verdict.measure(trades[trades["at"] >= start])
    chance = min(1.0, result["chance"] * (len(journal.judged()) + 1))
    entry = _entry("FINAL_CHECK", experiment, final, spreads) | {"rule": {
        "id": rule_id, "rule": rule.name, **_rounded(result), "chanceAfterAllAttempts": round(chance, 6),
        "verdict": verdict.decide(result, chance, verdict.PROVEN)}}
    journal.add(entry)
    return entry
