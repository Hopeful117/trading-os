import json
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

from app.message_format import expand
from app.application.service import InterpretationService, InvalidInterpretation
from app.config import Settings
from app.domain.models import Argument
from app.infrastructure.execution_store import ExecutionStore
from app.infrastructure.provider_registry import FallbackLLMProvider
from app.infrastructure.providers.chatgpt import ChatGptOAuthProvider, ChatGptProviderError
from app.infrastructure.providers.mock import MockLLMProvider
from app.infrastructure.providers.openai import OpenAILLMProvider
from app.main import create_app
from tests.test_service import evidence, request_with

RULES = ("For HYPOTHESIS_DISCOVERY return complete hypothesis_proposals items only when supported by "
         "authorized evidence; otherwise return an empty list. ")


def chatgpt(answer: str) -> tuple[ChatGptOAuthProvider, dict]:
    called: dict = {}
    provider = object.__new__(ChatGptOAuthProvider)
    provider.model = "model-under-test"
    provider._config = SimpleNamespace(max_output_tokens=900)
    provider._access_token = lambda: "token-never-recorded"
    provider._stream = lambda token, body: called.update(body) or answer
    return provider, called


def draft_json(request) -> str:
    return MockLLMProvider().interpret(request).model_dump_json()


def test_chatgpt_reports_exactly_what_it_sends():
    item = evidence()
    request = request_with([item])
    provider, called = chatgpt(draft_json(request))
    sent = provider.exchange(request)

    provider.interpret(request)

    assert [part["content"] for part in called["input"]] == [sent.instruction, sent.message]
    assert called["max_output_tokens"] == sent.max_output_tokens == 500
    assert called["text"]["format"]["name"] == sent.output_schema
    assert sent.instruction == (
        "Interpret the supplied deterministic Market Thesis. "
        "Return only JSON matching the requested schema. Never invent evidence or market facts. "
        + RULES + "Evidence references must be copied exactly from this authorized list: "
        + json.dumps([str(item.evidence_id)]))
    assert expand(json.loads(sent.message)) == request.model_dump(mode="json", exclude={"policy", "trace"})
    assert "token-never-recorded" not in sent.model_dump_json()


def test_openai_reports_exactly_what_it_sends():
    request = request_with([evidence()])
    called: dict = {}
    reply = SimpleNamespace(choices=[SimpleNamespace(message=SimpleNamespace(content=draft_json(request)))])
    provider = object.__new__(OpenAILLMProvider)
    provider.model = "model-under-test"
    provider._client = SimpleNamespace(chat=SimpleNamespace(completions=SimpleNamespace(
        create=lambda **body: called.update(body) or reply)))
    sent = provider.exchange(request)

    provider.interpret(request)

    assert [part["content"] for part in called["messages"]] == [sent.instruction, sent.message]
    assert called["max_tokens"] == sent.max_output_tokens
    assert "Never invent prices, orders, risk decisions or evidence references. " + RULES in sent.instruction


def test_an_answer_that_is_not_the_schema_is_kept():
    request = request_with([evidence()])
    provider, _ = chatgpt("not the schema")

    with pytest.raises(ChatGptProviderError) as raised:
        provider.interpret(request)

    assert raised.value.raw_output == "not the schema"


def test_an_answer_with_an_unknown_reference_is_kept():
    request = request_with([evidence()])

    class Invents(MockLLMProvider):
        def interpret(self, value):
            draft = super().interpret(value)
            unknown = Argument(text="invented", evidence_refs=[evidence().evidence_id])
            return draft.model_copy(update={"supporting_arguments": [unknown]})

    with pytest.raises(InvalidInterpretation) as raised:
        InterpretationService(Invents()).interpret(request)

    assert "invented" in raised.value.raw_output

    store = ExecutionStore(InterpretationService(Invents()))
    record = store.submit(request)
    record.future.result(timeout=5)
    assert "invented" in store.result(request.execution_id).raw_output
    assert record.sent.message == MockLLMProvider().exchange(request).message


def test_the_accepted_response_says_what_is_sent():
    client = TestClient(create_app(Settings(enabled=True, require_service_auth=False)))
    request = request_with([evidence()])

    response = client.post("/internal/v1/analyses", json=request.model_dump(mode="json"))

    sent = response.json()["sent"]
    assert sent["provider"] == "mock"
    assert json.loads(sent["message"])["execution_id"] == str(request.execution_id)
    assert set(sent) == {"provider", "model", "instruction", "message", "outputSchema", "maxOutputTokens"}


def test_a_provider_that_cannot_report_does_not_stop_the_analysis():
    class Silent(MockLLMProvider):
        def exchange(self, request):
            raise RuntimeError("cannot report")

    store = ExecutionStore(InterpretationService(Silent()))
    record = store.submit(request_with([evidence()]))
    record.future.result(timeout=5)

    assert record.sent is None
    assert record.status == "COMPLETED"


def test_the_fallback_reports_what_the_first_provider_received():
    request = request_with([evidence()])
    provider, _ = chatgpt("unused")

    assert FallbackLLMProvider(provider, MockLLMProvider()).exchange(request) == provider.exchange(request)
