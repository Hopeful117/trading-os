from __future__ import annotations

import argparse
import sys

from . import bench, experiment, prices, spreads
from .journal import Journal

VERDICTS = {"WORTH_A_FINAL_CHECK": "mérite le contrôle final", "NO_ADVANTAGE": "pas d'avantage",
            "NOT_ENOUGH_DATA": "pas assez de données", "PROVEN": "avantage prouvé"}


def _number(value: float | None) -> str:
    return "     -" if value is None else f"{value:+6.2f}"


def _line(rule: dict) -> str:
    return (f"{rule['id']}  {rule['rule']:<62} {rule['trades']:>6} {_number(rule['net'])} "
            f"[{_number(rule['low'])} ;{_number(rule['high'])}]  {VERDICTS[rule['verdict']]}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="plan_bench", description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("run", "filter", "judge"):
        command = commands.add_parser(name)
        command.add_argument("--rules", required=True, help="JSON file, written before the results are known")
        command.add_argument("--prices", required=True, help="folder with eurusd*.csv or eurusd/*.csv")
        command.add_argument("--spreads", help="folder with eurusd.json, the usual spread of each hour. Without it, the cost is fixed")
        command.add_argument("--journal", required=True, help="JSONL file that keeps every attempt")
        if name == "judge":
            command.add_argument("--rule", required=True, help="identifier given by run")
    options = parser.parse_args(argv)
    try:
        rules = experiment.read(options.rules)
        candles = {market: prices.load(options.prices, market) for market in rules.markets}
        by_hour = {market: spreads.load(options.spreads, market) for market in rules.markets} if options.spreads else None
        journal = Journal(options.journal)
        if options.command == "run":
            entry = bench.run(rules, candles, journal, by_hour)
        elif options.command == "filter":
            entry = bench.run_filters(rules, candles, journal, by_hour)
        else:
            entry = bench.judge(rules, options.rule, candles, journal, by_hour)
    except (OSError, ValueError, KeyError) as error:
        print(f"plan_bench.error: {error}", file=sys.stderr)
        return 1
    print(f"{entry['experiment']} : prix du {entry['from'][:10]} au {entry['to'][:10]}, frais en pips {entry['costPips']}"
          + (", plus le spread habituel de chaque heure" if by_hour else ""))
    print("Résultat moyen par trade en R (1 R = la somme risquée), frais compris, avec son intervalle à 95 %.")
    listed = sorted(entry["rules"], key=lambda rule: -(rule["net"] or -9)) if "rules" in entry else [entry["rule"]]
    for rule in listed:
        print(_line(rule))
        if options.command == "filter":
            print(f"    Trades gardés sur {rule['allTrades']}. Moyenne sans filtre : {_number(rule['allNet'])} R. "
                  f"Un modèle qui apprend sur des données mélangées fait aussi bien {rule['chanceWithMixedFacts']:.0%} du temps.")
    if "rules" in entry:
        print(f"Le verdict tient compte des {entry['attempts']} règles essayées jusqu'ici.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
