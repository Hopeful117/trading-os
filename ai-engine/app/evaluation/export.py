"""Turns recorded calls into case files. Standard library only, so that it runs without the engine.

Reads one JSON object per line on stdin: id, phase, mode and message, as psql gives them.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from app.message_format import expand

OBJECTIVE = "Research objective removed from the case."


def case_from(record: dict) -> dict:
    request = expand(json.loads(record["message"]))
    context = request["authorized_context"]
    sections = context.get("sections") or {}
    private = sorted(name for name, section in sections.items() if section.get("sensitivity") != "PUBLIC")
    if private:
        raise ValueError(f"record {record['id']} holds private sections: {', '.join(private)}")
    if context.get("objective"):
        context["objective"] = OBJECTIVE
    mode = str(record.get("mode") or "call").lower().replace("_", "-")
    return {
        "name": f"{mode}-{str(record['id'])[:8]}",
        "variantOf": None,
        "missing": sorted(name for name, section in sections.items() if section.get("status") != "AVAILABLE"),
        "request": request,
    }


def main(arguments: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", required=True, type=Path)
    out = parser.parse_args(arguments).out
    cases = [case_from(json.loads(line)) for line in sys.stdin if line.strip()]
    out.mkdir(parents=True, exist_ok=True)
    for case in cases:
        (out / f"{case['name']}.json").write_text(json.dumps(case, indent=1, sort_keys=True) + "\n")
    print(f"{len(cases)} case(s) written to {out}. Read them before any commit.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
