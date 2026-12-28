# Story 0263: Calculate the Quantity From the Accepted Risk

**Status:** Completed on 2026-12-28 after the trial on "FTMO Free Trial 100K"
**Primary modules:** `trading-core`, `mcp-adapter`
**Baseline:** `main` at `5b803ee3`

## Goal

The trader says how much money they accept to lose if the stop loss is reached. Trading OS calculates the
quantity, and Claude records the plan with it.

## Context

Story 0262 lets Claude prepare a proposed plan, but the quantity must still be given. The trader then has
to convert an amount into units by hand, with the stop distance, the currency and the market increments.

## Problem

- A quantity calculated by hand, or by an AI, can be wrong without anyone noticing before the form.
- The account limits can make a requested risk impossible. The trader discovers it only after accepting.

### Limits of the account today

Since Story 0264, "FTMO Free Trial 100K" accepts a loss of 1% per position, about 1,000 USD, and a total
value of the positions of 200% of the equity, so about 187,000 units for EUR/USD near 1.0674. With a stop
30 pips away, the exposure limit comes first and the largest possible risk is about 561 USD. With a stop
of about 54 pips or more, the limit of 1% per position comes first.

## Decision Included in This Story

ADR-047 leaves any sizing algorithm to a separate decision, and ADR-105 says that the agent supplies the
quantity. Approving this Story also approves a new `ADR-106`, limited to this:

1. For a plan prepared by an agent, the request contains either a quantity or an amount to risk, never
   both.
2. With an amount, Trading Core alone calculates the quantity. It is rounded down to the market increment,
   so the planned risk never exceeds the amount.
3. The amount must come from the trader. Trading OS has no default amount, and the agent must not choose
   one.
4. The calculation never changes the stop loss and never reduces the amount silently. When the result is
   not possible, the request is refused with the reason.
5. The official risk evaluation remains the only authority. Passing the check of this Story approves
   nothing.

## Scope

- Add an optional amount to risk, in the account currency, to the existing tool and agent endpoint.
- Calculate the quantity with the price, the contract and the currency conversion already used for the
  planned risk.
- Refuse when the smallest quantity of the market already risks more than the amount, and give that
  smallest risk.
- Refuse when the new position alone would exceed the position-risk or exposure limit of the account.
  Name the limit, and give the largest quantity allowed and its risk.
- Return and store the requested amount next to the calculated quantity and the planned risk.
- Keep the replay rule of Story 0262: the same request returns the same plan and the same quantity, even
  when the price has moved.

## Out of Scope

- Changing `MAX_EXPOSURE`, any other risk limit, or the risk policy of an account.
- Counting the open positions in this early check. The official evaluation already does it.
- A percentage of the account instead of an amount, and a default amount.
- Calculating the stop loss, the take profit or the direction.
- The web form, markets other than CFDs, and any order.

## Acceptance Criteria

- [x] With an amount and no quantity, the plan contains the largest allowed quantity whose planned risk
      does not exceed the amount.
- [x] A request with both values, or with neither, is refused and creates nothing.
- [x] An amount too small for the market minimum is refused with the smallest possible risk.
- [x] An amount that breaks a position limit of the account is refused with the name of the limit and the
      largest quantity allowed.
- [x] Without reliable equity or without the account limits, the request is refused, not guessed.
- [x] The calculation is correct when the quote currency differs from the account currency.
- [x] A request with a quantity behaves as in Story 0262.
- [x] No decision, risk evaluation or order is started.

## Constraints

- The calculation is deterministic and stays in Trading Core. The adapter sends the amount only.
- The limits come from the effective rules of the account. They are never copied into the code.
- No new market-data request to cTrader.

## Relevant ADRs

`ADR-028`, `ADR-047`, `ADR-082`, `ADR-086`, `ADR-105`, `ADR-107`, and the new `ADR-106`

## Repository Analysis

- `AgentPlanPreparationService` already reads the price and the contract, and calculates the risk with
  `CfdRiskProjectionService`. The risk is proportional to the quantity, so the same service can size the
  position.
- `DefaultPlanningPolicies` in Market Intelligence sizes plans that come from an opportunity. It ignores
  the market increment and the currency conversion, so it is not reused.
- `TradingCalculatorServiceImpl.calculatePositionSize` rounds half up and ignores the conversion, so it is
  not reused either.
- `BrokerAccountService.compatibleRiskBudget` shows how to read the limits from the effective rules.
- Story 0083 is still a draft. It asks to refuse an impossible plan early and forbids reducing a quantity
  silently. This Story follows both rules.
- The record of a preparation needs the amount and the calculated quantity (migration `V77`). The quantity
  is stored too because a repeated request must not calculate it again from a new price. Market
  Intelligence and the Gateway do not change.

## Implementation Notes

- The check uses the last synchronized balance and equity, at most 35 minutes old: the automatic
  synchronization runs every 30 minutes. The five-minute rule of the official evaluation would refuse
  most requests, and an agent may not start a synchronization.
- As in the official evaluation, the loss is compared with the balance and the value with the equity.
- Refusals: `QUANTITY_OR_RISK_AMOUNT_REQUIRED`, `RISK_AMOUNT_TOO_SMALL`,
  `RISK_AMOUNT_ABOVE_MAX_POSITION_RISK`, `RISK_AMOUNT_ABOVE_MAX_EXPOSURE`, `ACCOUNT_FACTS_TOO_OLD` and
  `ACCOUNT_LIMITS_UNAVAILABLE`. The limit refusals also give the largest quantity and its risk.
- An account with a balance in several currencies is refused, not converted.

## Validation

- Trading Core and MCP Adapter tests, `git diff --check`.
- With execution disabled, on "FTMO Free Trial 100K": one plan created from an amount, one amount too
  small, and one amount above the exposure limit.

## Trial Results

Done on 2026-12-28 on "FTMO Free Trial 100K" with EUR/USD, LONG at market, price 1.06664, stop at 1.0637,
execution disabled.

| Amount | Result | Quantity | Risk at the stop |
|---|---|---|---|
| 200 USD | Plan `6f82ef40-932d-3874-a7de-21a8921ecf28`, accepted in the form | 68,000 | 199.92 USD |
| 1 USD | Refused with `RISK_AMOUNT_TOO_SMALL` | smallest: 1,000 | 2.94 USD |
| 800 USD | Refused with `RISK_AMOUNT_ABOVE_MAX_EXPOSURE` | largest: 187,000 | 549.78 USD |

- The official evaluation approved the plan: position risk 0.2%, value 72.5% of the equity, no warning.
- The two refused requests left no record. No execution intent or authorization was created.
- Covered by automated tests only: both values or neither, position-risk limit, currency conversion,
  unreliable or old account facts, and repeated request.
- A session opened before the installation keeps the old tool, without the amount. A new session is needed.
