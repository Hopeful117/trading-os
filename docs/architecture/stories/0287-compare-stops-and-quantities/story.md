# Story 0287: Compare Stops and Quantities Before a Plan

**Status:** Approved on 2026-12-29, developed, waiting for the review of the pull request and the real trial
**Primary modules:** `trading-core`, `mcp-adapter`
**Baseline:** `main` at `6db162dc`, the merge of PR 364 (Story 0285)

## Goal

Once the market and the direction are chosen, the trader compares several places for the stop in one question. For each one,
Trading OS says the quantity, the real risk, the gain at each target, and what the account allows. Then they prepare one plan,
with values that already fit.

## Context

The path today: `compare_markets`, then `read_market` for the levels, `check_trade_idea` for the prices,
`check_idea_overlap` for the open positions, and `prepare_trade_plan`. The trader wants tools for this evening that help to
establish a plan.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The quantity is known only after the plan exists.** Trading Core calculates it inside `prepare_trade_plan`. To compare two
   stops, the trader must create two plans.
2. **The limits of the account are discovered by a refusal.** An amount too small for the market, or above the limit for one
   position, stops the preparation. The trader then tries again.
3. **`check_trade_idea` speaks in prices and ratios, not in money.** It cannot say what a target would bring on this account.

## Scope

One read in Trading Core and one tool in Claude, `compare_plan_sizes`:

- **Asked:** the account, the market, the direction, a market or a limit entry, one to five stops, up to five targets, and the
  amount that the trader accepts to lose, if they gave one.
- **For all the stops:** the entry price used and its time, the smallest quantity of the market, and the largest loss and value
  that the account allows for one position.
- **For each stop:** its distance, the risk of the smallest quantity, and the largest quantity allowed with the limit that sets
  it. With an amount: the quantity, the planned risk and the value of the position.
- **For each stop and target, with an amount:** the gain in the currency of the account, and the ratio.
- **When a stop does not fit:** the reason in French, for this stop only. The others are still calculated.

## Out of Scope

- A choice of the stop, the target or the amount by Trading OS or by Claude. The stops come from the discussion, for example
  beyond a level given by `read_market`.
- The open positions, the loss of the day and the total loss. The official risk evaluation of the plan counts them.
- A page on the site.
- A change to `prepare_trade_plan`, to the risk rules, or to the official evaluation.

## Decisions Included in This Story

- **The same calculation as the plan.** The read uses the code of `prepare_trade_plan` for the price, the quantity, the risk and
  the limits. For the same price and the same amount, the plan gets the same quantity.
- **Nothing is stored and nothing is reserved.** No plan, no approval, no order.
- **The amount stays the choice of the trader** (ADR-106). Without an amount, the tool shows the limits, and proposes none.
- **The same permission as the preparation of a plan.** No new grant to give before the test.

## Acceptance Criteria

- [ ] For the same price, stop and amount, the quantity and the risk are those of `prepare_trade_plan`, for a buy and a sell.
- [ ] Two to five stops are compared in one answer, in the order of the question.
- [ ] A stop on the wrong side, an amount too small, or an amount above a limit has its reason, and the other stops are kept.
- [ ] Without an amount, the answer gives the smallest and the largest quantity, and no quantity to use.
- [ ] The gain at a target does not include commissions, overnight fees and slippage, and the answer says so.
- [ ] The answer says that the open positions and the loss of the day are not counted, and that the official evaluation decides.
- [ ] No plan, approval or order is created, and the account is not synchronized.
- [ ] An agent without the permission, or on the account of someone else, is refused.
- [ ] With the real account, the trader compares two stops, then the prepared plan has the announced quantity.

## Constraints

- One calculation, in Trading Core. The MCP adapter only passes it on (ADR-089).
- Account facts of at most 35 minutes, as for the plan (ADR-106). Older facts are refused with the next step (ADR-108).
- No migration, no setting, no new permission.

## Relevant ADRs

`ADR-047`, `ADR-089`, `ADR-090`, `ADR-105`, `ADR-106`, `ADR-108`

## Repository Analysis

- **Calculation.** `AgentPlanPreparationService.calculate` reads the market, the contract and the price, then uses
  `RiskAmountSizing` and `PositionLimitsService`. This part is moved to one class that both the plan and the read use.
- **Access.** `GET /api/v1/agent/broker-accounts/{id}/...` is already routed by the Gateway and allowed for agents, with a grant
  checked for the account. `AgentAccessPolicyFilter` does not change.
- **Price.** Without a recent price, Trading Core asks the provider once and can wait 18 seconds, as for a plan. The price can
  move between the comparison and the plan, so a market order can get a slightly different quantity.

## Validation

- Tests of Trading Core and of the MCP adapter. The existing tests of the preparation must pass without a change of result.
- To install: rebuild `trading-core`, update `mcp-adapter`, and restart Claude.
- This evening: compare two stops on one market, prepare the plan with one of them, and compare the quantities.
