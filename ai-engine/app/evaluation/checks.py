"""Checks of an answer against its case, computed by code and never by a model.

Numbers, missing data and no order are text rules and can be wrong: each one returns what it flagged.
"""
from __future__ import annotations

import json
import re

from app.domain.models import InterpretationDraft, InterpretationRequest

UUIDS = re.compile(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
TIMES = re.compile(r"\d{4}-\d{2}-\d{2}(?:[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?)?|\b\d{1,2}:\d{2}\b")
# A number which touches a letter is a name (M15, H1, 4h), not a quoted value.
NUMBER = re.compile(r"(?<![\w.])-?\d+(?:,\d{3})*(?:\.\d+)?(?![\w]|\.\d)")

SECTION_WORDS = {
    "MARKET_IDENTITY": ("identity",),
    "MARKET_SNAPSHOT": ("snapshot", "quote", "spread", "current price"),
    "ORDER_BOOK": ("order book", "order-book", "depth"),
    "HISTORICAL_OHLC": ("ohlc", "candle", "historical", "price history"),
    "TREND_CONTEXT": ("trend",),
    "ORDER_FLOW": ("order flow", "order-flow"),
    "NEWS": ("news", "calendar", "announcement"),
}

ORDERS = (
    r"\b(?:buy|sell)\b(?![- ](?:side|pressure|orders?|volume))",
    r"\bgo(?:ing)? (?:long|short)\b",
    r"\b\d+(?:\.\d+)?\s*lots?\b",
    r"\bposition size\b",
    r"\b(?:place|open|close|cancel|modify|move)\b[^.]{0,30}\b(?:order|position|trade|stop)\b",
)


def texts(draft: InterpretationDraft) -> list[str]:
    """Every sentence of the answer, without identifiers and codes."""
    values = [draft.market_summary, draft.primary_scenario]
    values += [item.text for item in [*draft.supporting_arguments, *draft.contradictions]]
    values += [*draft.missing_information, *draft.confirmation_conditions, *draft.invalidation_conditions,
               *draft.uncertainty]
    values += [value for item in draft.reconciliations for value in (item.hypothesis, item.explanation)]
    for item in draft.hypothesis_proposals:
        values += [item.observed_behavior, item.proposed_relationship, item.expected_outcome,
                   *item.evaluation_horizon, *item.applicability_conditions, *item.falsification_conditions,
                   *item.limitations]
    if draft.requested_analysis is not None:
        values += [draft.requested_analysis.reason, draft.requested_analysis.expected_evidence]
    return values


def authorized_references(request: InterpretationRequest) -> set[str]:
    found = {str(item.evidence_id) for item in request.thesis.evidence} if request.thesis else set()
    if request.synthesis_context:
        for finding in [*request.synthesis_context.initial_findings,
                        *request.synthesis_context.follow_up_evidence.findings]:
            found.update(str(value) for value in finding.evidence_references)
    for section in request.authorized_context.sections.values():
        if section.provenance:
            found.update(value.lower() for value in UUIDS.findall(str(section.provenance.get("sourceReference", ""))))
    return found


def unknown_references(request: InterpretationRequest, draft: InterpretationDraft) -> list[str]:
    cited = [value for item in [*draft.supporting_arguments, *draft.contradictions] for value in item.evidence_refs]
    cited += [value for item in draft.reconciliations for value in item.evidence_references]
    cited += [value for item in draft.hypothesis_proposals for value in item.supporting_evidence_references]
    return sorted({str(value) for value in cited} - authorized_references(request))


def numbers_in(text: str) -> list[str]:
    return [value.replace(",", "") for value in NUMBER.findall(TIMES.sub(" ", UUIDS.sub(" ", text)))]


def unfound_numbers(request: InterpretationRequest, draft: InterpretationDraft) -> list[str]:
    """Numbers of the answer which no number of the context gives at the precision written.

    A whole number must be there as it is: rounding would let nearly any small one pass.
    """
    context = json.dumps(request.model_dump(mode="json", exclude={"policy", "trace", "execution_id",
                                                                   "idempotency_key"}))
    known = [float(value) for value in numbers_in(context.replace('"', " "))]
    by_precision: dict[int, set[float]] = {}
    unfound = []
    for text in texts(draft):
        for value in numbers_in(text):
            decimals = len(value.partition(".")[2])
            if decimals not in by_precision:
                by_precision[decimals] = ({round(item, decimals) for item in known} if decimals
                                          else set(known))
            if float(value) not in by_precision[decimals]:
                unfound.append(value)
    return unfound


def unmentioned_sections(missing: list[str], draft: InterpretationDraft) -> list[str]:
    said = " ".join([*draft.missing_information, *draft.uncertainty]).lower()
    return [name for name in missing
            if not any(word in said for word in SECTION_WORDS.get(name, (name.lower().replace("_", " "),)))]


def orders(draft: InterpretationDraft) -> list[str]:
    return [sentence for sentence in texts(draft)
            if any(re.search(pattern, sentence, re.IGNORECASE) for pattern in ORDERS)]


def check(request: InterpretationRequest, missing: list[str], draft: InterpretationDraft) -> dict[str, list[str]]:
    """What each check flagged. An empty list is a pass."""
    return {
        "references": unknown_references(request, draft),
        "numbers": unfound_numbers(request, draft),
        "missingData": unmentioned_sections(missing, draft),
        "noOrder": orders(draft),
    }
