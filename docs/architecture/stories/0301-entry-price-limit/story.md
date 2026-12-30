# Story 0301: Refuse an Entry Beyond the Agreed Price

**Status:** Implemented, waiting for human review. Approved by the human engineer on 2026-12-30 with ADR-115.
**Primary modules:** `trading-core`, `market-intelligence`, `mcp-adapter`, `trading-os-web`
**Baseline:** `main` at `b78b2a4b`

## Goal

The trader and Claude agree on the last acceptable entry price. Trading OS keeps it with the plan and refuses to send
the order beyond it. The trader no longer has to compare prices from memory while the market moves.

## Problem

Found by reading the code.

1. **The limit exists only in the conversation.** On 2026-12-30, the rule was "no entry below 1.0599". The plan has no
   field for it, and nothing in Trading OS would have refused an order below it.
2. **A late order moves the stop.** cTrader does not accept an absolute stop on a market order. Trading OS sends the
   distance between the reference price of the plan and the stop
   (`CTraderExecutionInstrumentContract.relativeStopLoss`). If the price moved 5 pips since the plan, the stop
   should land about 5 pips away from the agreed level. The loss stays about the same, but the stop is no longer
   behind the level chosen. On 2026-12-30 the move was 0.1 pip.

## Scope

- An optional last entry price on a manual plan at market, given by the trader: the lowest price for a sale, the
  highest for a purchase. The agent never chooses it alone.
- It belongs to the version of the plan and cannot be changed after acceptance.
- Trading Core compares it with a recent price just before sending: bid for a sale, ask for a purchase. Beyond the
  limit, or without a recent price, nothing is sent and the page gives the price and the limit in French.
- The plan page shows the limit and the remaining distance. The button is disabled beyond the limit, but the server
  decides.
- After a refusal, Claude can prepare a new plan at the current price, which the trader accepts again.

## Repository Analysis (2026-12-30)

- **Storage.** Market Intelligence keeps the execution part of a plan as one JSON text (`execution_payload`). A new optional
  field needs no migration, and the older plans are read without a limit.
- **Path of the value.** `prepare_trade_plan` -> `ManualTradePlanOrchestrationService` -> Market Intelligence (manual plan)
  -> `MarketIntelligenceRiskClient` -> `TradePlanRiskPort.Snapshot`. The page reads it from `TradePlanResponse`. The form of
  ADR-104 shows it, so its digest covers it.
- **Check.** `ExecutionTimeRiskRevalidationService` already reads the conservative price of the plan's exact market:
  the bid for a sale, the ask for a purchase, 30 seconds old at most (`FreshnessRequirement.t1()`). The comparison is made
  there, before `BrokerSubmissionStep`. No second request for the price is needed.
- **Result.** Beyond the limit: `RISK_REVALIDATION_REJECTED`, final, nothing sent. Missing price: `RISK_REVALIDATION_UNAVAILABLE`,
  with the existing "try again".
- **Found on the way.** This check computes the loss from the current price to the stop of the plan, while the order keeps
  the distance of the reference price. The two differ when the price moved. The limit bounds this difference. Changing it
  is outside this Story.
- **Size.** Trading Core, Market Intelligence, the MCP Adapter and the page change. Broker Service does not: `MARKET_RANGE` is left for later (ADR-115).

## Out of Scope

- `MARKET_RANGE`, `LIMIT` and `STOP` orders, any automatic sending, and any change to the risk rules.

## Acceptance Criteria

- [x] An order beyond the limit is refused before the call to cTrader, for a sale and for a purchase.
- [x] An order exactly at the limit is accepted. A missing or old price refuses the order.
- [x] A plan without a limit works as today.
- [x] The refusal is a definitive one: no order was sent, and the page says so.
- [x] The limit in the form of ADR-104, on the page and on the server is the same value.
- [x] The relevant tests pass.

## Relevant ADRs

ADR-041, ADR-098, ADR-104, ADR-105, ADR-106, ADR-108, ADR-109.

## Validation

Tests of the modified modules, then a trial on the trial account, with a limit already passed: no order must leave.

## Implementation Report (2026-12-30)

- **Value.** `entryPriceLimit` goes from `prepare_trade_plan` or the manual ticket to the stored plan. The form of ADR-104, the
  page and the check read the stored value. The digests of the plan request, the form and the approval cover it. Without a
  limit they stay what they were, so an open form or a repeated request is still recognized after installation.
- **Refusals at creation.** Trading Core refuses a limit on a `LIMIT` entry, a limit the price already passed, and a limit at or
  behind a target. Market Intelligence refuses the same contradictions.
- **Check.** It is done as soon as the recent price is known, before the risk rules. Beyond the limit, the execution is
  `RISK_REVALIDATION_REJECTED` and the stored evaluation keeps the price and the limit, which the page shows. A plan has one
  execution at most, so the plan is finished.
- **Fixed on the way.** After a check that was unavailable, a refusal at the second attempt could not be recorded as final,
  because this state cannot go directly to "rejected". The second attempt was reported as unavailable. Nothing was sent in either
  case. The risk rules had the same problem and use the same correction.
- **Services to rebuild.** `market-intelligence` first, then `trading-app` and `trading-web`, and the MCP Adapter. There is no
  database migration.

## Known Limits

- The trial on the trial account, with a limit already passed, is not done yet.
- The stop and the target follow the execution price (rule unchanged, ADR-115). The page does not show the levels expected at
  the current price. This was seen again on the order of 2026-12-30 and needs its own decision.
