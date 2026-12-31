"""Replays frozen cases through the configured provider and writes a report. Run by hand only: it costs model calls.

    python -m app.evaluation --cases DIR --report FILE [--repeat 3]
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from statistics import median
from uuid import uuid4

from app.application.service import InterpretationService, InvalidInterpretation
from app.config import Settings, settings
from app.domain.models import InterpretationDraft, InterpretationRequest
from app.evaluation.checks import check
from app.infrastructure.provider_registry import build_provider

CHECKS = ("references", "numbers", "missingData", "noOrder")
AUTHORIZATION = re.compile(r"authoriz|HTTP 40[13]|credential", re.IGNORECASE)


class Unauthorized(RuntimeError):
    pass


def load(directory: Path, config: Settings) -> list[tuple[dict, InterpretationRequest]]:
    cases = []
    for path in sorted(directory.glob("*.json")):
        case = json.loads(path.read_text())
        # The record keeps what the model read; the limits are those of the running engine.
        request = InterpretationRequest.model_validate({
            **case["request"],
            "policy": {"maximum_duration_ms": 30_000, "maximum_ai_requests": 1,
                       "context_limit_bytes": config.max_context_bytes,
                       "max_output_tokens": config.max_output_tokens},
            "trace": {"request_id": str(uuid4()), "trace_id": str(uuid4()), "contract_version": "v1"},
        })
        cases.append((case, request))
    return cases


def run_once(service: InterpretationService, case: dict, request: InterpretationRequest) -> dict:
    started = time.monotonic()
    draft, error = None, None
    try:
        draft = service.interpret(request)
    except Exception as failure:  # every failure of a provider is a result of the measure
        if AUTHORIZATION.search(str(failure)):
            raise Unauthorized(str(failure)) from failure
        error = f"{type(failure).__name__}: {str(failure)[:300]}"
        raw = getattr(failure, "raw_output", None)
        if isinstance(failure, InvalidInterpretation) and raw:
            draft = InterpretationDraft.model_validate_json(raw)
    flagged = check(request, case.get("missing", []), draft) if draft else {}
    return {
        "completed": error is None,
        "error": error,
        "seconds": round(time.monotonic() - started, 1),
        "flagged": flagged,
        "answer": draft.model_dump(mode="json") if draft else None,
    }


def summary(runs: list[dict]) -> dict:
    checked = [run for run in runs if run["answer"]]
    errors: dict[str, int] = {}
    for run in runs:
        if run["error"]:
            errors[run["error"]] = errors.get(run["error"], 0) + 1
    return {
        "runs": len(runs),
        "completed": sum(run["completed"] for run in runs),
        "checked": len(checked),
        "passed": {name: sum(not run["flagged"][name] for run in checked) for name in CHECKS},
        "medianSeconds": median(run["seconds"] for run in runs) if runs else None,
        "errors": errors,
    }


def evaluate(provider, config: Settings, cases: list, repeat: int) -> dict:
    service = InterpretationService(provider)
    results = [{"case": case["name"], "variantOf": case.get("variantOf"),
                "runs": [run_once(service, case, request) for _ in range(repeat)]} for case, request in cases]
    exchange = getattr(provider, "exchange", None)
    instruction = (exchange(cases[0][1]).instruction or "") if exchange and cases else ""
    return {
        "at": datetime.now(timezone.utc).isoformat(),
        "provider": provider.name,
        "model": provider.model,
        "timeoutSeconds": config.timeout_seconds,
        "maxOutputTokens": config.max_output_tokens,
        "firstInstructionDigest": hashlib.sha256(instruction.encode()).hexdigest(),
        "summary": summary([run for result in results for run in result["runs"]]),
        "cases": results,
    }


def main(arguments: list[str] | None = None, config: Settings = settings) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cases", required=True, type=Path)
    parser.add_argument("--report", required=True, type=Path)
    parser.add_argument("--repeat", type=int, default=3)
    options = parser.parse_args(arguments)
    if options.report.exists():
        print(f"{options.report} exists: a report is never overwritten", file=sys.stderr)
        return 2
    # A fallback provider would answer in place of the model and hide its failures.
    config = config.model_copy(update={"fallback_provider": None})
    cases = load(options.cases, config)
    if not cases:
        print(f"No case in {options.cases}", file=sys.stderr)
        return 2
    try:
        report = evaluate(build_provider(config), config, cases, options.repeat)
    except Unauthorized as error:
        print(f"Stopped, no report written: {error}", file=sys.stderr)
        return 3
    options.report.write_text(json.dumps(report, indent=1) + "\n")
    print(json.dumps(report["summary"], indent=1))
    return 0


if __name__ == "__main__":
    sys.exit(main())
