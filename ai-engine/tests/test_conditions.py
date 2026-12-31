import json
from uuid import uuid4

from fastapi.testclient import TestClient

from app.application.conditions import refusal
from app.config import Settings
from app.domain.conditions import Condition, ConditionDraft, ConditionRequest
from app.infrastructure.providers.chatgpt import ChatGptOAuthProvider
from app.main import create_app

FACTS = ["MONDAY", "FRIDAY", "ASIA"]


def body(count: int = 3) -> dict:
    return {"execution_id": str(uuid4()), "context": "What was learned.", "facts": FACTS, "count": count}


def draft(*items: tuple) -> ConditionDraft:
    return ConditionDraft(hypotheses=[Condition(id=name, facts=facts, claim=claim, mechanism="m")
                                      for name, facts, claim in items], wishlist=[])


def test_answer_carries_provenance_of_the_provider():
    client = TestClient(create_app(Settings(enabled=True, provider="mock", require_service_auth=False)))

    answer = client.post("/internal/v1/condition-discovery", json=body()).json()

    assert (answer["provider"], answer["model"], answer["refusal"]) == ("mock", "deterministic-fixture", None)
    assert [item["facts"] for item in answer["draft"]["hypotheses"]] == [[name] for name in FACTS]


def test_needs_service_authorization_and_an_enabled_engine():
    authorized = TestClient(create_app(Settings(enabled=True, provider="mock")))
    disabled = TestClient(create_app(Settings(enabled=False, require_service_auth=False)))

    assert authorized.post("/internal/v1/condition-discovery", json=body()).status_code == 401
    assert disabled.post("/internal/v1/condition-discovery", json=body()).status_code == 503


def test_a_wrong_answer_is_refused_whole():
    request = ConditionRequest(**body(2))

    assert refusal(draft(("a", ["MONDAY"], "WIDER"), ("b", ["MONDAY"], "NARROWER")), request) is None
    for wrong in (
        draft(("a", ["MONDAY"], "WIDER")),
        draft(("a", ["MONDAY"], "WIDER"), ("b", ["SUNDAY"], "WIDER")),
        draft(("a", ["MONDAY"], "WIDER"), ("b", ["MONDAY"], "WIDER")),
        draft(("a", ["MONDAY", "MONDAY"], "WIDER"), ("b", ["ASIA"], "WIDER")),
        draft(("a", ["MONDAY"], "UP"), ("b", ["ASIA"], "WIDER")),
    ):
        assert refusal(wrong, request) is not None


def test_chatgpt_receives_only_the_context_and_a_closed_list_of_facts():
    provider = object.__new__(ChatGptOAuthProvider)
    provider.model = "gpt-test"
    provider._config = Settings(max_output_tokens=4000)
    provider._access_token = lambda: "token"
    sent = {}

    def stream(token, payload):
        sent.update(payload)
        return json.dumps({"hypotheses": [], "wishlist": []})

    provider._stream = stream

    provider.propose_conditions("Instruction.", ConditionRequest(**body()))

    assert [message["content"] for message in sent["input"]] == ["Instruction.", "What was learned."]
    properties = sent["text"]["format"]["schema"]["$defs"]["Condition"]["properties"]
    assert properties["facts"]["items"]["enum"] == FACTS
    assert sent["max_output_tokens"] == 4000 and "tools" not in sent
