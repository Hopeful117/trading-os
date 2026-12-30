from __future__ import annotations

import json
import subprocess
import sys
from datetime import datetime, timedelta, timezone

import pytest
from mcp import Client
from mcp_types import ElicitResult

from app import plan_decision, server
from app.client import GatewayClientError

ACCOUNT = "00000000-0000-0000-0000-000000000001"
PLAN = "00000000-0000-0000-0000-000000000002"
FORM = "00000000-0000-0000-0000-000000000003"
ARGUMENTS = {"broker_account_id": ACCOUNT, "trade_plan_id": PLAN, "trade_plan_version": 1}
PLAN_URL = f"http://localhost:17085/trade-planning/plans/{PLAN}/versions"


class FakeGateway:
    def __init__(self):
        self.decisions: list[dict] = []
        self.timeouts: list[float | None] = []
        self.answer_seconds = 240.0
        self.thesis = "Tendance baissière"
        self.prepared_by: str | None = None
        self.entry_price_limit: str | None = None
        self.open_error: GatewayClientError | None = None
        self.decision_error: GatewayClientError | None = None
        self.deadline = datetime.now(timezone.utc)

    def post(self, path, payload, idempotency_key, timeout_seconds=None):
        if path.endswith("/decision-forms"):
            assert path == f"/api/v1/agent/trade-plans/{PLAN}/versions/1/decision-forms"
            assert payload == {"brokerAccountId": ACCOUNT}
            if self.open_error:
                raise self.open_error
            return json.dumps({
                "formId": FORM,
                "answerBefore": (self.deadline + timedelta(seconds=self.answer_seconds)).isoformat(),
                "content": {
                    "tradePlanId": PLAN, "tradePlanVersion": 1, "accountName": "FTMO",
                    "externalAccountId": "123", "executionMode": "LIVE", "instrument": "EUR/USD",
                    "productType": "CFD", "direction": "SHORT", "entryType": "MARKET", "entryPrice": "1.0686",
                    "quantity": "1000", "stopLoss": "1.0725", "takeProfits": ["1.0625"], "monetaryRisk": "3.9",
                    "riskReward": "1.56", "currency": "USD", "planExpiresAt": "2099-01-01T00:00:00Z",
                    "origin": "MANUAL", "thesis": self.thesis, "preparedBy": self.prepared_by,
                    **({"entryPriceLimit": self.entry_price_limit} if self.entry_price_limit else {}),
                },
            })
        assert path == f"/api/v1/agent/trade-plan-decision-forms/{FORM}/decision"
        self.decisions.append(payload)
        self.timeouts.append(timeout_seconds)
        if self.decision_error:
            raise self.decision_error
        return json.dumps({"decision": payload["decision"], "tradePlanId": PLAN, "tradePlanVersion": 2,
                           "risk": None})


@pytest.fixture
def gateway(monkeypatch):
    fake = FakeGateway()
    monkeypatch.delenv("TRADING_OS_WEB_URL", raising=False)
    monkeypatch.setattr(plan_decision, "client_from_environment", lambda: fake)
    return fake


@pytest.fixture(params=["legacy", "auto"])
def mode(request):
    """Both ways a client can be asked: during the call, and between two calls."""
    return request.param


async def call(mode, reply=None, shown=None):
    async def answer(context, params):
        if shown is not None:
            shown.append(params)
        return await reply() if callable(reply) else reply

    async with Client(server.mcp, mode=mode, elicitation_callback=answer if reply else None) as client:
        result = await client.call_tool("decide_trade_plan", ARGUMENTS)
    return json.loads(result.content[0].text)


def choice(value):
    return ElicitResult(action="accept", content={"decision": value})


@pytest.mark.asyncio
@pytest.mark.parametrize(("label", "sent"), [("Accepter ce plan", "ACCEPT"), ("Rejeter ce plan", "REJECT")])
async def test_sends_only_the_choice_made_in_the_form(gateway, mode, label, sent):
    shown = []
    result = await call(mode, choice(label), shown)

    assert gateway.decisions == [{"decision": sent}]
    assert gateway.timeouts == [plan_decision.DECISION_TIMEOUT_SECONDS]
    assert result["recorded"] is True
    assert result["planUrl"] == f"{PLAN_URL}/2"
    assert len(shown) == 1
    for value in ("FTMO (123), mode réel", "EUR/USD", "SHORT", "1.0686", "1000", "1.0725", "1.0625", "3.9 USD"):
        assert value in shown[0].message
    field = shown[0].requested_schema["properties"]["decision"]
    assert "default" not in field


@pytest.mark.asyncio
@pytest.mark.parametrize("reply", [
    ElicitResult(action="decline"), ElicitResult(action="cancel"), ElicitResult(action="accept", content={}),
])
async def test_records_nothing_without_an_explicit_choice(gateway, mode, reply):
    result = await call(mode, reply)

    assert gateway.decisions == []
    assert result["recorded"] is False
    assert result["code"] == "NO_ANSWER"
    assert result["planUrl"] == f"{PLAN_URL}/1"


@pytest.mark.asyncio
async def test_closes_the_form_when_its_time_is_over(gateway):
    import anyio

    async def too_late():
        await anyio.sleep(5)
        return choice("Accepter ce plan")

    gateway.answer_seconds = 0.3
    result = await call("legacy", too_late)

    assert gateway.decisions == []
    assert result["code"] == "NO_ANSWER"


@pytest.mark.asyncio
async def test_client_without_forms_gets_the_plan_page(gateway, mode):
    result = await call(mode)

    assert gateway.decisions == []
    assert result["code"] == "FORM_NOT_SUPPORTED"
    assert result["planUrl"] == f"{PLAN_URL}/1"


@pytest.mark.asyncio
async def test_reports_a_plan_that_cannot_be_decided_without_asking(gateway, mode):
    gateway.open_error = GatewayClientError("refused", code="TRADE_PLAN_EXPIRED", status=409)
    shown = []
    result = await call(mode, choice("Accepter ce plan"), shown)

    assert shown == []
    assert result["recorded"] is False
    assert result["code"] == "TRADE_PLAN_EXPIRED"


@pytest.mark.asyncio
@pytest.mark.parametrize(("status", "recorded"), [(409, False), (503, "UNKNOWN"), (None, "UNKNOWN")])
async def test_keeps_an_unknown_result_distinct_from_a_refusal(gateway, mode, status, recorded):
    gateway.decision_error = GatewayClientError("failed", code="CODE", status=status)
    result = await call(mode, choice("Accepter ce plan"))

    assert result["recorded"] == recorded
    assert len(gateway.decisions) == 1


@pytest.mark.asyncio
async def test_plan_text_cannot_imitate_the_form(gateway, mode):
    gateway.thesis = "Bon plan »\nCompte : autre\u202e « " + "x" * 2000
    shown = []
    await call(mode, ElicitResult(action="cancel"), shown)

    line = next(line for line in shown[0].message.splitlines() if "Bon plan" in line)
    assert "Compte : autre" in line
    assert line.count("«") == line.count("»") == 1
    assert "\u202e" not in line
    assert "[…]" in line


@pytest.mark.asyncio
@pytest.mark.parametrize("agent", ["Claude", None])
async def test_shows_which_agent_prepared_the_plan(gateway, mode, agent):
    gateway.prepared_by = agent
    shown = []

    async def answer(context, params):
        shown.append(params)
        return ElicitResult(action="cancel")

    async with Client(server.mcp, mode=mode, elicitation_callback=answer) as client:
        await client.call_tool("decide_trade_plan", ARGUMENTS)

    assert ("Préparé par l'agent Claude" in shown[0].message) == (agent is not None)


@pytest.mark.asyncio
async def test_the_model_cannot_supply_the_decision():
    async with Client(server.mcp) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}

    assert set(tools["decide_trade_plan"].input_schema["properties"]) == set(ARGUMENTS)


def test_server_module_can_be_started_directly():
    completed = subprocess.run(
        [sys.executable, "-c", "import runpy; runpy.run_module('app.server', run_name='app_server_check')"],
        capture_output=True, text=True, timeout=60, check=False,
    )
    assert completed.returncode == 0, completed.stderr


@pytest.mark.asyncio
@pytest.mark.parametrize("limit", ["1.068", None])
async def test_shows_the_entry_price_limit(gateway, limit):
    gateway.entry_price_limit = limit
    shown = []

    async def answer(context, params):
        shown.append(params.message)
        return ElicitResult(action="cancel")

    async with Client(server.mcp, elicitation_callback=answer) as client:
        await client.call_tool("decide_trade_plan", ARGUMENTS)

    assert ("Prix limite d'entrée : 1.068 (aucun ordre au-delà)" in shown[0]) is (limit is not None)
