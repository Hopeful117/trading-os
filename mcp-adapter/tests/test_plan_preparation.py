from __future__ import annotations

import json

import pytest
from mcp import Client

from app import plan_preparation, server
from app.client import GatewayClientError, web_url

ACCOUNT = "00000000-0000-0000-0000-000000000001"
PLAN = "00000000-0000-0000-0000-000000000002"
MARKET = "00000000-0000-0000-0000-000000000003"
ARGUMENTS = {
    "broker_account_id": ACCOUNT, "market_id": MARKET, "direction": "SHORT", "entry_type": "MARKET",
    "quantity": 1000, "stop_loss": 1.0725, "stop_rationale": "Above the last high",
    "take_profits": [{"price": 1.0625, "allocation_percent": 100}], "thesis": "Trend",
    "confirmation_conditions": ["Close below 1.0680"], "invalidation_conditions": ["Close above 1.0725"],
    "idempotency_key": "plan-1",
}


class FakeGateway:
    def __init__(self):
        self.requests: list[tuple] = []
        self.error: GatewayClientError | None = None
        self.timeout_seconds = None

    def post(self, path, payload, idempotency_key, timeout_seconds=None):
        self.requests.append((path, payload, idempotency_key))
        self.timeout_seconds = timeout_seconds
        if self.error:
            raise self.error
        return json.dumps({"tradePlanId": PLAN, "tradePlanVersion": 1, "monetaryRisk": "3.9",
                           "referencePrice": "1.0686"})


@pytest.fixture
def gateway(monkeypatch):
    fake = FakeGateway()
    monkeypatch.delenv("TRADING_OS_WEB_URL", raising=False)
    monkeypatch.setattr(plan_preparation, "client_from_environment", lambda: fake)
    return fake


async def call(**changes):
    async with Client(server.mcp) as client:
        return await client.call_tool("prepare_trade_plan", {**ARGUMENTS, **changes})


@pytest.mark.asyncio
async def test_sends_the_intention_and_returns_the_stored_values(gateway):
    result = json.loads((await call()).content[0].text)

    path, payload, key = gateway.requests[0]
    assert (path, key) == ("/api/v1/agent/trade-plans/manual", "plan-1")
    # Trading OS can wait up to 18 seconds for a new price.
    assert gateway.timeout_seconds > 18
    assert payload["stopLoss"] == "1.0725"
    assert payload["quantity"] == "1000"
    assert payload["entryPrice"] is None
    assert payload["takeProfits"] == [{"price": "1.0625", "allocationPercent": "100"}]
    assert result["monetaryRisk"] == "3.9"
    assert result["planUrl"] == f"http://localhost:17085/trade-planning/plans/{PLAN}/versions/1"


@pytest.mark.asyncio
async def test_sends_the_entry_price_limit_only_when_the_trader_gave_one(gateway):
    await call(entry_price_limit=1.0680)
    await call(idempotency_key="plan-2")

    assert [request[1]["entryPriceLimit"] for request in gateway.requests] == ["1.068", None]


@pytest.mark.asyncio
async def test_gives_the_idea_behind_the_plan_only_when_there_is_one(gateway):
    await call(idea_id=MARKET)
    await call(idempotency_key="plan-2")

    assert [request[1]["ideaId"] for request in gateway.requests] == [MARKET, None]


@pytest.mark.asyncio
async def test_sends_the_amount_to_risk_and_lets_trading_os_calculate_the_quantity(gateway):
    await call(quantity=None, risk_amount=200)

    payload = gateway.requests[0][1]
    assert payload["riskAmount"] == "200"
    assert payload["quantity"] is None


@pytest.mark.asyncio
async def test_leaves_the_choice_between_quantity_and_amount_to_trading_os(gateway):
    await call(risk_amount=200)
    await call(quantity=None)

    assert [(payload["quantity"], payload["riskAmount"]) for _, payload, _ in gateway.requests] == [
        ("1000", "200"), (None, None)]


@pytest.mark.asyncio
async def test_has_no_field_for_the_price_or_the_calculated_risk():
    async with Client(server.mcp) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
    schema = tools["prepare_trade_plan"].input_schema

    assert set(schema["properties"]) == {*ARGUMENTS, "risk_amount", "entry_price",
                                         "entry_price_limit", "management_rules", "idea_id"}
    assert {"stop_loss", "stop_rationale"} <= set(schema["required"])


@pytest.mark.asyncio
@pytest.mark.parametrize("changes", [
    {"stop_loss": None}, {"stop_rationale": ""}, {"quantity": -1}, {"take_profits": []},
    {"risk_amount": 0}, {"risk_amount": 10.001}, {"direction": "UP"},
])
async def test_refuses_an_incomplete_request_without_calling_trading_os(gateway, changes):
    assert (await call(**changes)).is_error
    assert gateway.requests == []


@pytest.mark.asyncio
async def test_reports_why_trading_os_refused(gateway):
    gateway.error = GatewayClientError("STOP_LOSS_ON_WRONG_SIDE", code="STOP_LOSS_ON_WRONG_SIDE", status=422)

    error = json.loads((await call()).content[0].text)["error"]

    assert error["code"] == "STOP_LOSS_ON_WRONG_SIDE"
    assert error["status"] == 422


@pytest.mark.parametrize("address", [
    "http://localhost:17085", "http://100.64.0.10:17085", "http://192.168.1.20:17085", "https://trading.example"])
def test_links_can_use_a_private_network_address(monkeypatch, address):
    monkeypatch.setenv("TRADING_OS_WEB_URL", address)
    assert web_url() == address


@pytest.mark.parametrize("address", [
    "http://trading.example", "http://8.8.8.8:17085", "http://100.128.0.1:17085", "ftp://localhost", "localhost:17085"])
def test_links_refuse_a_public_address_without_https(monkeypatch, address):
    monkeypatch.setenv("TRADING_OS_WEB_URL", address)
    with pytest.raises(RuntimeError):
        web_url()
