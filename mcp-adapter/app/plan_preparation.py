"""Prepare one proposed Trade Plan from a discussion with the trader (ADR-105, ADR-106).

The tool sends the intention only. Trading OS reads the price, calculates the planned risk and, from an
amount to risk, the quantity. The proposal has no effect until the trader decides on it.
"""

from __future__ import annotations

import json
from decimal import Decimal
from typing import Annotated, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field

from app.client import GatewayClientError, client_from_environment, web_url

# Trading OS can wait up to 18 seconds for a new price when it has no recent one.
PREPARATION_TIMEOUT_SECONDS = 45.0

Price = Annotated[Decimal, Field(gt=0, max_digits=24, decimal_places=12)]
RiskAmount = Annotated[Decimal, Field(gt=0, max_digits=14, decimal_places=2)]
Condition = Annotated[str, Field(min_length=1, max_length=300)]


class PlanTarget(BaseModel):
    model_config = ConfigDict(extra="forbid")

    price: Annotated[Price, Field(description="Take-profit price.")]
    allocation_percent: Annotated[Decimal, Field(gt=0, le=100, decimal_places=4,
                                                 description="Share of the quantity closed there, in percent.")]


def prepare_trade_plan(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    market_id: Annotated[UUID, Field(description="Canonical market UUID of a CFD, from list_markets.")],
    direction: Annotated[Literal["LONG", "SHORT"], Field(description="Direction agreed with the trader.")],
    entry_type: Annotated[Literal["MARKET", "LIMIT"], Field(description="Order type.")],
    stop_loss: Annotated[Price, Field(description="Stop-loss price. Trading OS calculates the planned risk from it.")],
    stop_rationale: Annotated[str, Field(min_length=1, max_length=500, description="Why the stop is there.")],
    take_profits: Annotated[list[PlanTarget], Field(min_length=1, max_length=5, description="Take-profit levels.")],
    thesis: Annotated[str, Field(min_length=1, max_length=2000, description="Reason of the trade.")],
    confirmation_conditions: Annotated[list[Condition], Field(min_length=1, max_length=10,
                                                              description="What would confirm the idea.")],
    invalidation_conditions: Annotated[list[Condition], Field(min_length=1, max_length=10,
                                                              description="What would invalidate the idea.")],
    idempotency_key: Annotated[str, Field(min_length=1, max_length=200,
                                          description="Stable key. Reuse it only to retry the same request.")],
    quantity: Annotated[Price | None, Field(description="Quantity in units of the base asset, not in lots. "
                                                        "Give either quantity or risk_amount, never both.")] = None,
    risk_amount: Annotated[RiskAmount | None, Field(
        description="Amount the trader accepts to lose at the stop loss, in the account currency. Trading OS "
                    "calculates the quantity. Only an amount the trader stated: never choose or suggest it.")] = None,
    entry_price: Annotated[Price | None, Field(description="Required for LIMIT, forbidden for MARKET.")] = None,
    entry_price_limit: Annotated[Price | None, Field(
        description="Last price the trader accepts for a MARKET entry: the lowest one for SHORT, the highest one "
                    "for LONG. Trading OS refuses to send the order beyond it, and this plan is then finished. "
                    "Only a price the trader stated: you may ask for it, never choose it.")] = None,
    idea_id: Annotated[UUID | None, Field(
        description="ideaId of the idea behind this plan, from check_trade_idea or get_trade_ideas. Without one, leave "
                    "it out.")] = None,
    management_rules: Annotated[list[Condition] | None, Field(max_length=10,
                                                              description="Optional management rules.")] = None,
) -> str:
    """Create one proposed Trade Plan with the values the trader agreed to in the conversation.

    Trading OS supplies the current price and the planned risk; there is no field for them. Give either the
    quantity or the amount the trader accepts to lose. Trading OS rounds the calculated quantity down and
    refuses an amount it cannot respect: tell the trader why and let them choose another one. The plan is
    marked as prepared by the agent, accepts nothing and places no order. Show the returned values to the
    trader before calling decide_trade_plan.

    When the plan comes from a checked idea, give its idea_id: the trader can later compare the idea with the real
    result. It must be the idea of this trade, with the same market and direction, and still open. After IDEA_ENDED, check
    the idea again if the trader still wants it. Never look for an idea only to fill this field. After a timeout, retry with the same idempotency_key.
    """
    payload = {
        "brokerAccountId": str(broker_account_id),
        "marketId": str(market_id),
        "direction": direction,
        "entryType": entry_type,
        "entryPrice": None if entry_price is None else plain_number(entry_price),
        "quantity": None if quantity is None else plain_number(quantity),
        "riskAmount": None if risk_amount is None else plain_number(risk_amount),
        "entryPriceLimit": None if entry_price_limit is None else plain_number(entry_price_limit),
        "stopLoss": plain_number(stop_loss),
        "stopRationale": stop_rationale,
        "takeProfits": [{"price": plain_number(target.price),
                         "allocationPercent": plain_number(target.allocation_percent)}
                        for target in take_profits],
        "thesis": thesis,
        "confirmationConditions": confirmation_conditions,
        "invalidationConditions": invalidation_conditions,
        "managementRules": management_rules or [],
        "ideaId": None if idea_id is None else str(idea_id),
    }
    try:
        plan = json.loads(client_from_environment().post(
            "/api/v1/agent/trade-plans/manual", payload, idempotency_key,
            timeout_seconds=PREPARATION_TIMEOUT_SECONDS))
    except GatewayClientError as error:
        return json.dumps(error.as_dict())
    return json.dumps({**plan, "planUrl": f"{web_url()}/trade-planning/plans/{plan['tradePlanId']}"
                                          f"/versions/{plan['tradePlanVersion']}"})


def plain_number(value: Decimal) -> str:
    return format(value, "f")
