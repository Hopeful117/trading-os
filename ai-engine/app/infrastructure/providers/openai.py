from __future__ import annotations

import json

from openai import OpenAI

from app.config import Settings
from app.domain.models import InterpretationDraft, InterpretationRequest, SentExchange
from app.message_format import render


class OpenAILLMProvider:
    name = "openai"
    provenance_classification = "EXTERNAL_MODEL"

    def __init__(self, settings: Settings) -> None:
        if not settings.api_key:
            raise ValueError("AI_ENGINE_API_KEY is required when the OpenAI provider is enabled")
        self.model = settings.model
        self._client = OpenAI(
            api_key=settings.api_key,
            timeout=settings.timeout_seconds,
            max_retries=settings.max_retries,
        )

    def exchange(self, request: InterpretationRequest) -> SentExchange:
        message, notes = render(request.model_dump(mode="json", exclude={"policy", "trace"}))
        evidence_ids = ({str(item.evidence_id) for item in request.thesis.evidence}
                        if request.thesis is not None else set())
        if request.synthesis_context is not None:
            for finding in request.synthesis_context.initial_findings:
                evidence_ids.update(str(value) for value in finding.evidence_references)
            for finding in request.synthesis_context.follow_up_evidence.findings:
                evidence_ids.update(str(value) for value in finding.evidence_references)
        instruction = (
            ("Interpret the supplied deterministic Market Thesis. "
             if request.thesis is not None
             else "Discover a falsifiable relationship from the supplied bounded research context. ")
            + "Return only JSON matching the requested schema. "
            "Never invent prices, orders, risk decisions or evidence references. "
            "For HYPOTHESIS_DISCOVERY return complete hypothesis_proposals items only when supported by authorized evidence; otherwise return an empty list. "
            f"Use only these authorized evidence references: {sorted(evidence_ids)}"
            + "".join(" " + note for note in notes)
        )
        return SentExchange(
            provider=self.name, model=self.model, instruction=instruction, message=message,
            output_schema="json_object", max_output_tokens=request.policy.max_output_tokens,
        )

    def interpret(self, request: InterpretationRequest) -> InterpretationDraft:
        sent = self.exchange(request)
        response = self._client.chat.completions.create(
            model=self.model,
            messages=[
                {"role": "system", "content": sent.instruction},
                {"role": "user", "content": sent.message},
            ],
            response_format={"type": "json_object"},
            max_tokens=sent.max_output_tokens,
        )
        content = response.choices[0].message.content
        if not content:
            raise ValueError("OpenAI returned an empty response")
        try:
            return InterpretationDraft.model_validate_json(content)
        except ValueError as error:
            error.raw_output = content
            raise
