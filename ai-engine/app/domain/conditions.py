"""Contract of CONDITION_DISCOVERY (Story 0321): conditions where the four-hour forecast could be wrong."""
from __future__ import annotations

from datetime import datetime
from uuid import UUID

from pydantic import Field

from app.domain.models import StrictModel

CONTRACT_VERSION = "condition-discovery-v1"
CLAIMS = ("WIDER", "NARROWER")


class ConditionRequest(StrictModel):
    execution_id: UUID
    context: str = Field(min_length=1, max_length=32_000)
    facts: list[str] = Field(min_length=2, max_length=64)
    count: int = Field(ge=1, le=32)


class Condition(StrictModel):
    id: str = Field(min_length=1, max_length=32)
    facts: list[str]
    claim: str
    mechanism: str = Field(max_length=600)


class ConditionDraft(StrictModel):
    hypotheses: list[Condition] = Field(max_length=64)
    wishlist: list[str] = Field(max_length=32)


class ConditionResult(StrictModel):
    execution_id: UUID
    provider: str
    model: str
    classification: str
    contract_version: str
    instruction: str
    invocation_at: datetime
    completion_at: datetime
    draft: ConditionDraft
    refusal: str | None = None
