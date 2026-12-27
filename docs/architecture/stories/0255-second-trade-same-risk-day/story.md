# Story 0255: Allow a Second Trade in the Same Risk Day

**Status:** Approved by the human engineer on 2026-12-27
**Primary module:** `trading-core`
**Baseline:** `main` at `b91a335`

## Goal

Once a cTrader position is closed, the trader can execute another plan the same day,
under the same risk limits.

## Problem

Reproduced by a test on the baseline: execution-time risk revalidation (T1) fails with
`CLOSED_TRADE_FACT_INCOMPLETE` when the account has one opening deal in the risk day.

T1 always computes a daily closed P&L and requires a realized P&L and a non-negative
fee on every deal. A cTrader opening deal has no realized P&L, and `closePositionDetail`
is absent by design. The first order of the day therefore blocks the next one, even
after the position is closed.

The pre-trade evaluation (T0) computes this value only when a policy asks for closed
deals. No current policy does, so the trader sees an approved plan refused at execution.

## Scope

- T1 requires and computes closed-deal facts under the same condition as T0.
- When a policy does require them, incomplete facts still refuse the execution.

## Out of Scope

- Any limit, threshold or risk rule.
- A second trade while another cTrader position is open. The account equity is then
  unavailable and the risk evaluation refuses the plan. Accepting an equity derived
  from open P&L needs a separate decision under `ADR-085`.
- cTrader fee and realized P&L interpretation.

## Acceptance Criteria

- [x] An opening deal in the risk day no longer blocks T1 when no rule needs it.
- [x] A negative provider fee no longer blocks T1 when no rule needs it.
- [x] Daily drawdown still uses the stored start-of-day balance and current equity,
      so a loss earlier in the day still counts.
- [x] T0 and T1 treat closed deals identically.

## Relevant ADRs

`ADR-085`, `ADR-086`

## Validation

Trading Core tests and `git diff --check`, then a second plan on the FTMO Free Trial
with the human engineer.

## Analysis

The computed value reaches the risk engine as `dailyClosedPnl`, which no risk rule
reads. `DailyDrawdownRule` uses the daily drawdown ratio. Not computing the value when
it is not required therefore changes no risk decision. The change is limited to
`ExecutionTimeRiskRevalidationService` and its tests.
