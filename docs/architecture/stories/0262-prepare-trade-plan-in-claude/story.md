# Story 0262: Prepare a Trade Plan in Claude

**Status:** Completed on 2026-12-28 (approved by the human engineer the same day)
**Primary modules:** `mcp-adapter`, `trading-core`, `trading-os-web`
**Baseline:** `main` at `7a4c2b73`

## Goal

The trader and Claude discuss a trade, and Claude records it in Trading OS as a proposed plan. The
trader then accepts or rejects it in the existing form (Story 0261) or on the plan page. Nobody has to
fill in the manual form in the browser. Sending the order stays in the web interface.

## Context

This is the second step toward validating most of the workflow in Claude. Story 0261 lets the trader
decide on a plan in Claude, but the plan must still be typed into the web form first.

## Problem

- An agent can create a plan only from an existing opportunity. A trade that comes from a discussion
  has no opportunity, and ADR-047 forbids inventing one.
- The web form sends the planned risk as a number typed by the user, and Trading OS stores it without
  checking it. This is acceptable for the trader's own entry, but not for a number written by an AI:
  the decision form would show it as a fact.
- The reference price is also typed. For a market order, it sets the risk/reward shown to the trader.
- The creation does not check that the stop loss and the take profit are on the correct side of the
  price.

## Decision Included in This Story

ADR-047 says that a `MANUAL` plan is authored from an explicit human proposal. Approving this Story
also approves a new `ADR-105`, limited to this:

1. An agent may prepare a `MANUAL` plan for the trader. It is a proposal and has no effect until the
   trader decides.
2. The plan keeps the origin `MANUAL` and the trader as its owner. Trading OS also records which agent
   prepared it, and shows it in the form and on the plan page. It is never presented as typed by the
   trader.
3. The agent supplies the intention: market, direction, order type, quantity, stop loss, take profits
   and texts. Trading Core reads the price and calculates the planned risk. The agent cannot supply
   either of them.
4. The existing permission `plans:create` covers this action, as ADR-090 defines it. It never allows
   accepting a plan or sending an order.

**Effect on an existing right.** The agent already has `plans:create` on "FTMO Free cTrader", so it
could prepare plans there as soon as this Story is installed. On "FTMO Free Trial 100K", the trader
must add it in the Agents page.

## Scope

- Add one MCP tool that creates one proposed plan for one authorized broker account.
- Add one agent endpoint in Trading Core. It reuses the existing manual creation and its rules: open
  market, recent market state, account owner, supported order types and plan validity.
- Require a stop loss and its reason, because the planned risk is calculated from it.
- Read the current price in Trading OS, and calculate the planned risk with the calculation already used
  by the risk evaluation. Without a recent price or the contract data, refuse and create nothing.
- Refuse a stop loss or a take profit on the wrong side of the entry price, and a quantity that the
  market does not allow.
- Return the values stored by Trading OS and the link to the plan page, so that Claude can show them
  before opening the decision form.
- Record the agent, its permission, the plan and the time. Repeating the same request returns the same
  plan and never creates a second one.
- Show "prepared by agent X" in the decision form and on the plan page.

## Out of Scope

- Sending, changing or cancelling an order, and closing a position from Claude.
- Accepting or rejecting a plan without the form or the web interface.
- Changing a plan after its creation. The trader rejects it and asks for a new one.
- Choosing the quantity from a risk amount. This can be a later Story.
- Changing the web form, the risk rules or the one-hour validity.
- Opening the form inside a project thread, which the Claude application does not support today.

## Acceptance Criteria

- [x] From a discussion, Claude creates one proposed plan on the authorized account, and the trader can
      decide on it with the form of Story 0261.
- [x] The planned risk and the reference price come from Trading OS. The tool has no field for them.
- [x] A missing stop loss, a price level on the wrong side, a quantity that is not allowed, a closed
      market or an old price is refused with a clear reason, and nothing is created.
- [x] Repeating the same request returns the same plan. The same key with other values is refused.
- [x] Without `plans:create` on that exact broker account, the action is refused and creates nothing.
- [x] The form and the plan page show which agent prepared the plan. Plans typed in the web form are
      unchanged.
- [x] Creating a plan accepts nothing, starts no risk evaluation, creates no execution and calls no
      order endpoint.

## Constraints

- Trading Core resolves the owner and the trading account from the agent identity and the broker
  account, never from the request.
- Texts written by the agent stay marked as unverified and cannot change the layout of the form.
- The adapter calls only the public Gateway.
- If the preparation record cannot be saved, the plan is not offered for a decision without its label.
- No new market-data request to cTrader: the price comes from data that Trading OS already receives.

## Relevant ADRs

`ADR-028`, `ADR-047`, `ADR-055`, `ADR-082`, `ADR-090`, `ADR-098`, `ADR-104`, and the new `ADR-105`

## Repository Analysis

- **Creation.** `ManualTradePlanOrchestrationService.create` already takes the owner as a parameter and
  can be reused. The existing creation from an opportunity shows how an agent request is authorized.
- **Risk.** `CfdRiskProjectionService.projectProposed` calculates the loss at the stop, including the
  currency conversion. The official risk evaluation already uses it. It covers CFDs such as EUR/USD, so
  the first version is limited to CFD markets.
- **Record.** Market Intelligence has no field for the agent, so Trading Core needs its own record and
  one migration (`V74`). Market Intelligence should not need a change.
- **Gateway.** The existing agent route should already cover the new path. A test must confirm it.
- **Project threads.** Creating a plan needs no form, so it also works from a project thread. Only the
  decision then moves to the plan page or to an ordinary session.

## Validation

- MCP Adapter, Trading Core, Gateway and frontend tests, production build, `git diff --check`.
- With execution disabled, on "FTMO Free Trial 100K": one plan prepared and accepted in the form, one
  prepared and rejected, one refused because its stop loss is on the wrong side.
- Compare the planned risk with the one of the official evaluation. A small gap caused by a price move
  is expected.

## Implementation Notes

- `POST /api/v1/agent/trade-plans/manual` creates the plan, and
  `GET /api/v1/trade-plans/{planId}/agent-preparation` tells the trader's web interface who prepared it.
- The price is the latest one that Trading OS already has, at most five minutes old, which is the limit of
  the official risk evaluation. The planned risk is rounded up to the cent.
- Changed on 2026-12-28 with the agreement of the human engineer: when no recent price is known, for example
  after a restart, Trading Core asks the provider once for a new one, as the official evaluation does. This
  replaces the constraint "No new market-data request to cTrader". Without an answer, the plan is refused.
- The preparation record is saved before the plan is created, with the identifier of the future plan. A
  creation whose result is unknown can be repeated with the same key, price and risk.

## Trial Results

Done on 2026-12-28 on "FTMO Free Trial 100K" with EUR/USD, 1,000 units, execution disabled.

| Request | Result | Planned risk | Official evaluation |
|---|---|---|---|
| SHORT, stop on the wrong side | Refused with `STOP_LOSS_ON_WRONG_SIDE`, nothing created | - | - |
| LONG `341d89be-b0ed-3af5-bfd3-6a0dee646108` | Accepted in the form | 2.78 USD | Approved, 2.25 USD |
| SHORT `eb109501-07d3-3fdf-baaf-47b5291aa8ba` | Rejected in the form | 3.23 USD | Not evaluated |

- The gap on the LONG plan comes from the price, which moved from 1.06778 to 1.06725 in the 18 minutes
  between the creation and the decision.
- Both plan pages show that the agent prepared the plan. No execution intent or authorization was created.
- Covered by automated tests only: closed market, old price, quantity not allowed, missing permission and
  repeated request.
