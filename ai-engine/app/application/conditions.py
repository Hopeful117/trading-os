from __future__ import annotations

from datetime import datetime, timezone

from app.application.ports import LLMProvider
from app.domain.conditions import (
    CLAIMS,
    CONTRACT_VERSION,
    ConditionDraft,
    ConditionRequest,
    ConditionResult,
)


def instruction(count: int) -> str:
    return (
        "You propose hypotheses. Quantitative research judges them, and you judge nothing. "
        f"Return only JSON matching the schema, with exactly {count} different hypotheses. Each one uses one or two "
        "different facts of the authorized list, a claim WIDER or NARROWER, and a short mechanism. "
        "Never invent a fact, a price or a result. Put ideas that need other facts in wishlist."
    )


def refusal(draft: ConditionDraft, request: ConditionRequest) -> str | None:
    """Why the whole answer is refused, or None. It is never repaired."""
    if len(draft.hypotheses) != request.count:
        return f"{len(draft.hypotheses)} hypotheses instead of {request.count}"
    seen, names = set(), set()
    for item in draft.hypotheses:
        facts = frozenset(item.facts)
        if not 1 <= len(item.facts) <= 2 or len(facts) != len(item.facts):
            return f"{item.id}: one or two different facts are needed"
        if facts - set(request.facts):
            return f"{item.id}: unknown fact"
        if item.claim not in CLAIMS or not item.mechanism.strip():
            return f"{item.id}: a claim and a mechanism are needed"
        if (facts, item.claim) in seen or item.id in names:
            return f"{item.id}: the same hypothesis or identifier twice"
        seen.add((facts, item.claim))
        names.add(item.id)
    return None


def discover(provider: LLMProvider, request: ConditionRequest) -> ConditionResult:
    started = datetime.now(timezone.utc)
    text = instruction(request.count)
    draft = provider.propose_conditions(text, request)
    return ConditionResult(
        execution_id=request.execution_id,
        provider=provider.name,
        model=provider.model,
        classification=provider.provenance_classification,
        contract_version=CONTRACT_VERSION,
        instruction=text,
        invocation_at=started,
        completion_at=datetime.now(timezone.utc),
        draft=draft,
        refusal=refusal(draft, request),
    )
