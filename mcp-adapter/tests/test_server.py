from __future__ import annotations

import json
import sys

import httpx
import pytest
from mcp import Client, StdioServerParameters

from app import server
from app.client import GatewayClientError


class FakeClient:
    def __init__(self):
        self.calls: list[tuple[str, dict | None]] = []
        self.post_calls: list[tuple[str, dict, str]] = []
        self.response = '{"source":"gateway"}'
        self.error: GatewayClientError | None = None

    def get(self, path: str, params: dict | None = None, timeout_seconds: float | None = None) -> str:
        self.calls.append((path, params))
        if self.error is not None:
            raise self.error
        if path.endswith("/trading-account"):
            return '{"accountId":"00000000-0000-0000-0000-000000000005"}'
        return self.response

    def post(self, path: str, payload: dict, idempotency_key: str) -> str:
        self.post_calls.append((path, payload, idempotency_key))
        if self.error is not None:
            raise self.error
        return self.response


@pytest.fixture
def fake_client(monkeypatch):
    client = FakeClient()
    monkeypatch.setattr(server, "client_from_environment", lambda: client)
    return client


@pytest.mark.asyncio
async def test_server_exposes_bounded_tools(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = await client.list_tools()

    assert {tool.name for tool in tools.tools} == {
        "list_markets",
        "prepare_trade_plan",
        "get_active_scan",
        "start_market_scan",
        "compare_markets",
        "read_market_watch",
        "read_market_links",
        "forecast_range",
        "read_market",
        "check_trade_idea",
        "read_checked_ideas",
        "get_trade_ideas",
        "read_economic_calendar",
        "get_market_thesis",
        "get_opportunities",
        "get_opportunity",
        "create_trade_plan_from_opportunity",
        "list_authorized_accounts",
        "get_authorized_account",
        "get_authorized_account_status",
        "get_authorized_account_reconciliation",
        "get_authorized_positions",
        "check_idea_overlap",
        "compare_plan_sizes",
        "follow_positions",
        "get_authorized_trade_plan",
        "evaluate_authorized_trade_plan_risk",
        "request_trade_plan_approval",
        "get_trade_plan_approval_status",
        "request_trade_execution_authorization",
        "get_trade_execution_authorization_status",
        "execute_human_authorized_trade",
        "get_trade_execution_status",
        "start_market_research",
        "get_research_status",
        "get_research_report",
        "inspect_historical_research_readiness",
        "request_historical_dataset_export",
        "get_historical_dataset_export_status",
        "request_account_synchronization",
        "get_agent_operation_status",
        "execute_approved_agent_operation",
        "decide_trade_plan",
    }


@pytest.mark.asyncio
async def test_tools_call_only_approved_gateway_reads(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        await client.call_tool("list_markets", {})
        await client.call_tool(
            "get_active_scan",
            {"scan_id": "00000000-0000-0000-0000-000000000002"},
        )
        await client.call_tool(
            "start_market_scan",
            {
                "broker_account_id": "00000000-0000-0000-0000-000000000004",
                "objective": "Scan BTC",
                "market_ids": ["00000000-0000-0000-0000-000000000001"],
                "idempotency_key": "scan-btc-1",
                "tradeability_evidence_profile": "FOREX_QUOTE_BASIC",
            },
        )
        await client.call_tool(
            "get_market_thesis",
            {
                "market_id": "00000000-0000-0000-0000-000000000001",
                "instrument": "BTC/USD",
                "direction": "LONG",
            },
        )
        await client.call_tool(
            "get_opportunities",
            {"instrument": "BTC/USD", "active_only": True, "limit": 10},
        )
        await client.call_tool(
            "get_opportunity",
            {"opportunity_id": "00000000-0000-0000-0000-000000000010"},
        )
        await client.call_tool(
            "create_trade_plan_from_opportunity",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004",
             "opportunity_id": "00000000-0000-0000-0000-000000000010",
             "opportunity_version": 1, "idempotency_key": "plan-opportunity-1"},
        )
        await client.call_tool("list_authorized_accounts", {})
        await client.call_tool(
            "get_authorized_account",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004"},
        )
        await client.call_tool(
            "get_authorized_account_status",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004"},
        )
        await client.call_tool(
            "get_authorized_account_reconciliation",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004"},
        )
        await client.call_tool(
            "get_authorized_positions",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004"},
        )
        await client.call_tool(
            "get_authorized_trade_plan",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004",
             "trade_plan_id": "00000000-0000-0000-0000-000000000007", "trade_plan_version": 1},
        )
        await client.call_tool(
            "evaluate_authorized_trade_plan_risk",
            {"trade_plan_id": "00000000-0000-0000-0000-000000000007", "trade_plan_version": 1,
             "idempotency_key": "evaluation-key-1"},
        )
        fake_client.response = '{"challengeId":"00000000-0000-0000-0000-000000000009"}'
        await client.call_tool(
            "request_trade_plan_approval",
            {"trade_plan_id": "00000000-0000-0000-0000-000000000007", "trade_plan_version": 1,
             "risk_evaluation_id": "00000000-0000-0000-0000-000000000008"},
        )
        await client.call_tool(
            "get_trade_plan_approval_status",
            {"challenge_id": "00000000-0000-0000-0000-000000000009"},
        )
        await client.call_tool(
            "request_trade_execution_authorization",
            {"trade_plan_id": "00000000-0000-0000-0000-000000000007", "trade_plan_version": 1,
             "broker_account_id": "00000000-0000-0000-0000-000000000004",
             "risk_evaluation_id": "00000000-0000-0000-0000-000000000008",
             "execution_idempotency_key": "execution-key-1"},
        )
        await client.call_tool(
            "get_trade_execution_authorization_status",
            {"authorization_id": "00000000-0000-0000-0000-000000000010"},
        )
        await client.call_tool(
            "execute_human_authorized_trade",
            {"authorization_id": "00000000-0000-0000-0000-000000000010",
             "execution_idempotency_key": "execution-key-1"},
        )
        await client.call_tool(
            "get_trade_execution_status",
            {"execution_id": "00000000-0000-0000-0000-000000000011",
             "broker_account_id": "00000000-0000-0000-0000-000000000004"},
        )
        await client.call_tool(
            "request_account_synchronization",
            {"broker_account_id": "00000000-0000-0000-0000-000000000004"},
        )
        await client.call_tool(
            "get_agent_operation_status",
            {"request_id": "00000000-0000-0000-0000-000000000005"},
        )
        await client.call_tool(
            "execute_approved_agent_operation",
            {"request_id": "00000000-0000-0000-0000-000000000005"},
        )
        await client.call_tool(
            "start_market_research",
            {
                "scope_id": "00000000-0000-0000-0000-000000000006",
                "market_ids": [
                    "00000000-0000-0000-0000-000000000001",
                    "00000000-0000-0000-0000-000000000002",
                ],
                "objective": "Compare BTC and ETH",
                "depth": "STANDARD",
                "idempotency_key": "research-btc-eth-1",
            },
        )
        await client.call_tool(
            "get_research_status",
            {"research_id": "00000000-0000-0000-0000-000000000003"},
        )
        await client.call_tool(
            "get_research_report",
            {"research_id": "00000000-0000-0000-0000-000000000003"},
        )
        await client.call_tool(
            "inspect_historical_research_readiness",
            {
                "broker_account_id": "00000000-0000-0000-0000-000000000004",
                "market_ids": ["00000000-0000-0000-0000-000000000001"],
                "cutoff_start": "2026-01-01T00:00:00Z",
                "cutoff_end": "2026-01-02T00:00:00Z",
                "dataset_profile": "feature-projection-v1",
            },
        )
        await client.call_tool(
            "request_historical_dataset_export",
            {
                "scope_id": "00000000-0000-0000-0000-000000000006",
                "population": {"marketIds": ["00000000-0000-0000-0000-000000000001"]},
                "idempotency_key": "export-1",
            },
        )
        await client.call_tool(
            "get_historical_dataset_export_status",
            {"export_id": "00000000-0000-0000-0000-000000000007"},
        )

    assert [path for path, _ in fake_client.calls] == [
        "/api/v1/markets",
            "/api/v1/intelligence/scans/00000000-0000-0000-0000-000000000002",
            "/api/v1/agent/broker-accounts/00000000-0000-0000-0000-000000000004/trading-account",
            "/api/v1/intelligence/market-theses/latest",
            "/api/v1/opportunities",
            "/api/v1/opportunities/00000000-0000-0000-0000-000000000010",
            "/api/v1/agent/broker-accounts",
        "/api/v1/agent/broker-accounts/00000000-0000-0000-0000-000000000004",
            "/api/v1/agent/broker-accounts/00000000-0000-0000-0000-000000000004/read-only-status",
            "/api/v1/agent/broker-accounts/00000000-0000-0000-0000-000000000004/reconciliation",
            "/api/v1/agent/broker-accounts/00000000-0000-0000-0000-000000000004/positions",
        "/api/v1/agent/trade-plans/00000000-0000-0000-0000-000000000007/versions/1",
        "/api/v1/agent/trade-plan-approvals/00000000-0000-0000-0000-000000000009",
        "/api/v1/agent/execution-authorizations/00000000-0000-0000-0000-000000000010",
        "/api/v1/agent/executions/00000000-0000-0000-0000-000000000011",
        "/api/v1/agent/operation-requests/00000000-0000-0000-0000-000000000005",
        "/api/v1/intelligence/research/00000000-0000-0000-0000-000000000003",
        "/api/v1/intelligence/research/00000000-0000-0000-0000-000000000003/report",
        "/api/v1/intelligence/research/exports/00000000-0000-0000-0000-000000000007",
    ]
    assert fake_client.post_calls[1] == (
        "/api/v1/agent/trade-plans/opportunities/00000000-0000-0000-0000-000000000010",
        {"brokerAccountId": "00000000-0000-0000-0000-000000000004", "opportunityVersion": 1},
        "plan-opportunity-1",
    )
    assert fake_client.calls[4][1]["size"] == 10
    assert fake_client.post_calls[0][0] == "/api/v1/intelligence/scans"
    assert fake_client.post_calls[0][1]["accountId"] == "00000000-0000-0000-0000-000000000005"
    assert fake_client.post_calls[0][1]["brokerAccountId"] == "00000000-0000-0000-0000-000000000004"
    assert fake_client.post_calls[0][1]["tradeabilityEvidenceProfile"] == "FOREX_QUOTE_BASIC"
    assert fake_client.post_calls[0][2] == "scan-btc-1"
    assert fake_client.post_calls[2][0].endswith("/versions/1")
    assert fake_client.post_calls[3][0] == "/api/v1/agent/trade-plan-approvals"
    assert fake_client.post_calls[4][0] == "/api/v1/agent/execution-authorizations"
    assert fake_client.post_calls[5][0].endswith("/continue")
    assert fake_client.post_calls[6][0] == "/api/v1/agent/operation-requests"
    assert fake_client.post_calls[7][0].endswith("/execute")
    assert fake_client.post_calls[8][0] == "/api/v1/intelligence/research"
    assert fake_client.post_calls[8][1]["scopeId"] == "00000000-0000-0000-0000-000000000006"
    assert fake_client.post_calls[8][2] == "research-btc-eth-1"
    assert fake_client.post_calls[9][0] == "/api/v1/intelligence/research/readiness"
    assert fake_client.post_calls[9][1]["brokerAccountId"] == "00000000-0000-0000-0000-000000000004"
    assert fake_client.post_calls[10][0].endswith("/exports")
    assert fake_client.post_calls[10][2] == "export-1"


@pytest.mark.asyncio
async def test_tool_schema_rejects_out_of_range_opportunity_limit(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool("get_opportunities", {"limit": 51})

    assert result.is_error is True
    assert fake_client.calls == []


@pytest.mark.asyncio
async def test_market_scan_requires_selected_markets(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool(
            "start_market_scan",
            {
                "broker_account_id": "00000000-0000-0000-0000-000000000004",
                "objective": "Scan",
                "market_ids": [],
                "idempotency_key": "scan-1",
            },
        )

    assert result.is_error is True
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_read_market_only_reads_the_reading_of_that_market(fake_client):
    fake_client.response = '{"symbol":"EUR/USD","timeframes":[]}'
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("read_market", {"market_id": "00000000-0000-0000-0000-000000000001"})

    assert set(tools["read_market"].input_schema["properties"]) == {"market_id"}
    assert "not a signal" in " ".join(tools["read_market"].description.split())
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [
        ("/api/v1/intelligence/market-readings/00000000-0000-0000-0000-000000000001", None)]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_read_market_gives_the_reason_when_the_candles_cannot_be_read(fake_client):
    fake_client.error = GatewayClientError("Les prix passés ne peuvent pas être lus.",
                                           code="MARKET_READING_UNAVAILABLE", status=503, retryable=True)
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool("read_market", {"market_id": "00000000-0000-0000-0000-000000000001"})

    answer = json.loads(result.content[0].text)
    assert "MARKET_READING_UNAVAILABLE" in json.dumps(answer)
    assert "timeframes" not in answer


@pytest.mark.asyncio
async def test_compare_markets_only_reads_the_requested_markets(fake_client):
    markets = [f"00000000-0000-0000-0000-00000000000{index}" for index in range(1, 4)]
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("compare_markets", {"market_ids": markets})
        for refused in ([], markets * 4):
            assert (await client.call_tool("compare_markets", {"market_ids": refused})).is_error is True

    assert "never present them as a signal" in " ".join(tools["compare_markets"].description.split())
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [("/api/v1/intelligence/market-comparison", {"marketIds": markets})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_read_market_links_only_reads_the_requested_markets(fake_client):
    markets = [f"00000000-0000-0000-0000-00000000000{index}" for index in range(1, 4)]
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("read_market_links", {"market_ids": markets})
        for refused in (markets[:1], markets * 4):
            assert (await client.call_tool("read_market_links", {"market_ids": refused})).is_error is True

    description = " ".join(tools["read_market_links"].description.split())
    assert "never present them as a signal" in description
    assert "does not read the positions" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [("/api/v1/intelligence/market-links", {"marketIds": markets})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_forecast_range_names_its_limits(fake_client):
    market = "00000000-0000-0000-0000-000000000001"
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("forecast_range", {"market_id": market})
        assert (await client.call_tool("forecast_range", {"market_id": "EUR/USD"})).is_error is True

    description = " ".join(tools["forecast_range"].description.split())
    assert "never says if the price will rise or fall" in description
    assert "never present it as a signal" in description
    assert "nothing is proven on this market yet" in description
    assert "never that there is no announcement" in description
    assert "very likely too narrow" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [(f"/api/v1/intelligence/range-forecasts/{market}", None)]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_read_market_watch_only_reads_the_requested_period(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("read_market_watch", {})
        await client.call_tool("read_market_watch", {"since": "2027-01-11T09:00:00.250+01:00"})
        # Without a time zone, the period would be a guess.
        assert (await client.call_tool("read_market_watch", {"since": "2027-01-11T09:00:00"})).is_error is True

    description = " ".join(tools["read_market_watch"].description.split())
    assert "never say that nothing happened" in description
    assert "never present them as a signal" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [("/api/v1/intelligence/market-watch", None),
                                 ("/api/v1/intelligence/market-watch", {"since": "2027-01-11T08:00:00.250000Z"})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_read_economic_calendar_names_its_limits(fake_client):
    market = "00000000-0000-0000-0000-000000000001"
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("read_economic_calendar", {"market_ids": [market]})
        await client.call_tool("read_economic_calendar", {"market_ids": [market], "days": 7, "include_low": True})
        for refused in ({"market_ids": []}, {"market_ids": [market], "days": 8}, {"market_ids": [market], "days": 0}):
            assert (await client.call_tool("read_economic_calendar", refused)).is_error is True

    description = " ".join(tools["read_economic_calendar"].description.split())
    assert "always tell the trader which currencies are not covered" in description
    assert "never that there is no risk" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [
        ("/api/v1/intelligence/economic-calendar", {"marketIds": [market], "days": 2, "includeLow": "false"}),
        ("/api/v1/intelligence/economic-calendar", {"marketIds": [market], "days": 7, "includeLow": "true"})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_read_checked_ideas_changes_nothing_and_names_its_limits(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("read_checked_ideas", {})
        await client.call_tool("read_checked_ideas", {"since": "2026-12-30T09:00:00+01:00"})
        assert (await client.call_tool("read_checked_ideas", {"since": "2026-12-30T09:00:00"})).is_error is True

    description = " ".join(tools["read_checked_ideas"].description.split())
    assert "These are not executed trades and not money" in description
    assert "calculate no average or success rate yourself" in description
    assert result.content[0].text == fake_client.response
    path = "/api/v1/intelligence/checked-ideas"
    assert fake_client.calls == [(path, None), (path, {"since": "2026-12-30T08:00:00Z"})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_get_trade_ideas_never_replaces_the_service(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("get_trade_ideas", {})

        await client.call_tool("check_trade_idea", {**IDEA, "idea_from": "MARKET_INTELLIGENCE"})

    description = " ".join(tools["get_trade_ideas"].description.split())
    assert "do not replace it with an idea of your own" in description
    assert "always say that the rule is not proven" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls[0] == ("/api/v1/intelligence/trade-ideas", None)
    assert "origin" not in fake_client.calls[1][1], "already kept by the service"
    assert fake_client.post_calls == []


IDEA = {"market_id": "00000000-0000-0000-0000-000000000001", "direction": "LONG", "entry_type": "MARKET",
        "stop_loss": "1.0960", "targets": ["1.1060", "1.1120"]}


@pytest.mark.asyncio
async def test_check_trade_idea_sends_the_prices_and_creates_nothing(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("check_trade_idea", IDEA)
        await client.call_tool("check_trade_idea", {**IDEA, "entry_type": "LIMIT", "entry_price": "1.0990",
                                                    "idea_from": "CLAUDE"})

    path = "/api/v1/intelligence/market-readings/00000000-0000-0000-0000-000000000001/trade-idea"
    market = {"direction": "LONG", "entryType": "MARKET", "stopLoss": "1.0960", "targets": ["1.1060", "1.1120"],
              "origin": "TRADER"}
    description = " ".join(tools["check_trade_idea"].description.split())
    assert "no verdict" in description
    assert "Never say which price is touched first" in description
    assert "give none of your own" in description
    assert "When its warning is true, always tell the trader" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [(path, market), (path, {**market, "entryType": "LIMIT", "entryPrice": "1.0990",
                                                         "origin": "CLAUDE"})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
@pytest.mark.parametrize("change", [{"targets": []}, {"stop_loss": "-1"}, {"direction": "BUY"},
                                    {"idea_from": "SOMEONE"},
                                    {"targets": ["1.2"] * 6}])
async def test_check_trade_idea_rejects_invalid_values(fake_client, change):
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool("check_trade_idea", {**IDEA, **change})

    assert result.is_error is True
    assert fake_client.calls == []


@pytest.mark.asyncio
async def test_tool_schema_rejects_invalid_direction(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool(
            "get_market_thesis",
            {
                "market_id": "00000000-0000-0000-0000-000000000001",
                "instrument": "BTC/USD",
                "direction": "BUY",
            },
        )

    assert result.is_error is True
    assert fake_client.calls == []


@pytest.mark.asyncio
async def test_tool_schema_rejects_invalid_scan_id(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool("get_active_scan", {"scan_id": "BTC/USD"})

    assert result.is_error is True
    assert fake_client.calls == []


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "status",
    ["RUNNING", "COMPLETED", "FAILED", "CANCELLED", "PARTIALLY_COMPLETED"],
)
async def test_active_scan_preserves_status_and_response_payload(fake_client, status):
    payload = {
        "scanId": "00000000-0000-0000-0000-000000000002",
        "status": status,
        "progress": {"completed": 1, "failed": 0},
        "markets": [
            {
                "marketId": "00000000-0000-0000-0000-000000000003",
                "provider": "KRAKEN",
                "productType": "SPOT",
                "analysisStatus": "COMPLETED",
                "resultQuality": "PARTIAL",
                "diagnostic": {"code": "MISSING_VOLUME", "message": "not available"},
                "freshness": "STALE",
                "provenance": {"source": "market-intelligence", "ruleVersion": "v1"},
                "contradictions": [{"code": "TIMEFRAME_DISAGREEMENT"}],
                "missingEvidence": [{"code": "VOLUME", "status": "NOT_IMPLEMENTED"}],
                "opportunities": [],
            }
        ],
    }
    fake_client.response = json.dumps(payload, separators=(",", ":"))

    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool(
            "get_active_scan",
            {"scan_id": "00000000-0000-0000-0000-000000000002"},
        )

    assert result.is_error is False
    assert result.content[0].text == fake_client.response


@pytest.mark.asyncio
async def test_active_scan_preserves_empty_and_incomplete_projection(fake_client):
    fake_client.response = json.dumps(
        {
            "scanId": "00000000-0000-0000-0000-000000000002",
            "status": "COMPLETED",
            "resultQuality": "PARTIAL",
            "progress": {"totalCandidates": 2, "completed": 1, "failed": 1},
            "markets": [],
            "missingEvidence": [{"marketId": "unknown", "status": "UNAVAILABLE"}],
        },
        separators=(",", ":"),
    )

    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool(
            "get_active_scan",
            {"scan_id": "00000000-0000-0000-0000-000000000002"},
        )

    assert result.is_error is False
    assert result.content[0].text == fake_client.response


@pytest.mark.asyncio
@pytest.mark.parametrize("status_code", [403, 404])
async def test_active_scan_ownership_denial_does_not_expose_payload(fake_client, status_code):
    fake_client.error = GatewayClientError(
        f"Gateway request failed with HTTP {status_code}"
    )

    async with Client(server.mcp, raise_exceptions=False) as client:
        result = await client.call_tool(
            "get_active_scan",
            {"scan_id": "00000000-0000-0000-0000-000000000002"},
        )

    assert result.is_error is False
    diagnostics = json.loads(result.content[0].text)
    assert diagnostics["error"]["status"] is None
    assert diagnostics["error"]["code"] == "INTERNAL_ERROR"
    assert "accountId" not in result.content[0].text
    assert "secret" not in result.content[0].text


def test_authorized_position_read_returns_structured_sanitized_error(fake_client):
    fake_client.error = GatewayClientError(
        "Authorized broker data is temporarily unavailable",
        code="UPSTREAM_UNAVAILABLE",
        status=503,
        correlation_id="corr-123",
        retryable=True,
        next_action="Retry after the broker service is reachable.",
    )

    result = json.loads(server.get_authorized_positions(
        "00000000-0000-0000-0000-000000000004"
    ))

    assert result == {
        "error": {
            "code": "UPSTREAM_UNAVAILABLE",
            "message": "Authorized broker data is temporarily unavailable",
            "status": 503,
            "correlationId": "corr-123",
            "retryable": True,
            "nextStep": None,
            "nextAction": "Retry after the broker service is reachable.",
        }
    }


@pytest.mark.asyncio
@pytest.mark.parametrize("status_code", [403, 404])
async def test_active_scan_http_ownership_denial_is_sanitized(monkeypatch, status_code):
    class Stream:
        def __enter__(self):
            return httpx.Response(
                status_code,
                content=b'{"accountId":"private","secret":"must not escape"}',
                request=httpx.Request(
                    "GET", "http://127.0.0.1/api/v1/intelligence/scans/scan"
                ),
            )

        def __exit__(self, *args):
            return False

    monkeypatch.setenv("TRADING_OS_AGENT_CREDENTIAL", "test-credential")
    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    async with Client(server.mcp, raise_exceptions=False) as client:
        result = await client.call_tool(
            "get_active_scan",
            {"scan_id": "00000000-0000-0000-0000-000000000002"},
        )

    assert result.is_error is False
    diagnostics = json.loads(result.content[0].text)
    assert diagnostics["error"]["status"] == status_code
    assert diagnostics["error"]["code"] in {"PERMISSION_DENIED", "UPSTREAM_UNAVAILABLE"}
    assert "private" not in result.content[0].text
    assert "must not escape" not in result.content[0].text


@pytest.mark.asyncio
async def test_server_starts_over_stdio():
    parameters = StdioServerParameters(
        command=sys.executable,
        args=["-m", "app.server"],
    )

    async with Client(parameters) as client:
        tools = await client.list_tools()

    assert {tool.name for tool in tools.tools} == {
        "list_markets",
        "prepare_trade_plan",
        "get_active_scan",
        "start_market_scan",
            "compare_markets",
            "read_market_watch",
        "read_market_links",
        "forecast_range",
            "read_market",
            "check_trade_idea",
            "read_checked_ideas",
            "get_trade_ideas",
        "read_economic_calendar",
            "get_market_thesis",
            "get_opportunities",
            "get_opportunity",
            "create_trade_plan_from_opportunity",
        "list_authorized_accounts",
        "get_authorized_account",
        "get_authorized_account_status",
        "get_authorized_account_reconciliation",
            "get_authorized_positions",
        "check_idea_overlap",
        "compare_plan_sizes",
        "follow_positions",
        "get_authorized_trade_plan",
        "evaluate_authorized_trade_plan_risk",
            "request_trade_plan_approval",
            "get_trade_plan_approval_status",
        "request_trade_execution_authorization",
        "get_trade_execution_authorization_status",
        "execute_human_authorized_trade",
        "get_trade_execution_status",
        "start_market_research",
        "get_research_status",
        "get_research_report",
        "inspect_historical_research_readiness",
        "request_historical_dataset_export",
        "get_historical_dataset_export_status",
        "request_account_synchronization",
        "get_agent_operation_status",
        "execute_approved_agent_operation",
            "decide_trade_plan",
    }


@pytest.mark.parametrize("status, next_step", [
    (None, "RETRY_LATER"), (200, None), (408, None), (409, None), (500, None), (503, "RETRY_LATER"),
])
def test_a_lost_order_answer_is_never_offered_again_before_a_check(fake_client, status, next_step):
    fake_client.error = GatewayClientError("lost", code="X", status=status, retryable=True, next_step=next_step)

    error = json.loads(server.execute_human_authorized_trade(
        "00000000-0000-0000-0000-000000000005", "key"))["error"]

    assert error["nextStep"] == "CHECK_OUTCOME"
    assert error["retryable"] is False
    assert "inconnu" in error["message"]


def test_a_clear_order_refusal_keeps_its_reason(fake_client):
    fake_client.error = GatewayClientError("Le marché est fermé.", code="MARKET_CLOSED", status=409,
                                           retryable=True, next_step="RETRY_LATER")

    error = json.loads(server.execute_human_authorized_trade(
        "00000000-0000-0000-0000-000000000005", "key"))["error"]

    assert error["message"] == "Le marché est fermé."
    assert error["nextStep"] == "RETRY_LATER"


@pytest.mark.asyncio
async def test_check_idea_overlap_only_reads_one_account_and_never_decides(fake_client):
    account = "00000000-0000-0000-0000-000000000001"
    market = "00000000-0000-0000-0000-000000000002"
    idea = {"broker_account_id": account, "market_id": market}
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("check_idea_overlap", {**idea, "direction": "SHORT"})
        assert (await client.call_tool("check_idea_overlap", {**idea, "direction": "BUY"})).is_error is True

    description = " ".join(tools["check_idea_overlap"].description.split())
    assert "never present it as a refusal, a risk evaluation, or an advice" in description
    assert "UNKNOWN is not an absence of link" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [(f"/api/v1/agent/broker-accounts/{account}/idea-overlap",
                                  {"marketId": market, "direction": "SHORT"})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
async def test_follow_positions_only_reads_one_account_and_gives_no_advice(fake_client):
    account = "00000000-0000-0000-0000-000000000001"
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("follow_positions", {"broker_account_id": account})

    description = " ".join(tools["follow_positions"].description.split())
    assert "never turn them into an advice to close, to hold or to move a stop loss" in description
    assert "never say that nothing is due" in description
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [(f"/api/v1/agent/broker-accounts/{account}/position-follow-up", None)]
    assert fake_client.post_calls == []


SIZES = {"broker_account_id": "00000000-0000-0000-0000-000000000001",
         "market_id": "00000000-0000-0000-0000-000000000002", "direction": "SHORT", "entry_type": "MARKET",
         "stop_losses": ["1.0725", "1.0755"]}


@pytest.mark.asyncio
async def test_compare_plan_sizes_sends_the_prices_and_creates_nothing(fake_client):
    async with Client(server.mcp, raise_exceptions=True) as client:
        tools = {tool.name: tool for tool in (await client.list_tools()).tools}
        result = await client.call_tool("compare_plan_sizes", SIZES)
        await client.call_tool("compare_plan_sizes", {**SIZES, "entry_type": "LIMIT", "entry_price": "1.0700",
                                                      "targets": ["1.0625"], "risk_amount": "200"})

    path = "/api/v1/agent/broker-accounts/00000000-0000-0000-0000-000000000001/plan-sizes"
    asked = {"marketId": SIZES["market_id"], "direction": "SHORT", "entryType": "MARKET",
             "stopLosses": ["1.0725", "1.0755"]}
    tool = tools["compare_plan_sizes"]
    description = " ".join(tool.description.split())
    assert "largestQuantity is a limit, never a suggestion" in description
    assert "the official risk evaluation can still reject the plan" in description
    assert "never choose or suggest it" in str(tool.input_schema["properties"]["risk_amount"])
    assert result.content[0].text == fake_client.response
    assert fake_client.calls == [(path, asked), (path, {**asked, "entryType": "LIMIT", "entryPrice": "1.0700",
                                                        "targets": ["1.0625"], "riskAmount": "200"})]
    assert fake_client.post_calls == []


@pytest.mark.asyncio
@pytest.mark.parametrize("change", [{"stop_losses": []}, {"stop_losses": ["1.2"] * 6}, {"stop_losses": ["-1"]},
                                    {"risk_amount": "0"}, {"direction": "SELL"}])
async def test_compare_plan_sizes_rejects_invalid_values(fake_client, change):
    async with Client(server.mcp, raise_exceptions=True) as client:
        result = await client.call_tool("compare_plan_sizes", {**SIZES, **change})

    assert result.is_error is True
    assert fake_client.calls == []
