# Story 0257: Synchronize an Account Holding a Position Without a Financial Contract

**Status:** Approved by the human engineer on 2026-12-28
**Primary modules:** `trading-core`, `trading-os-web`
**Baseline:** `main` at `efa85a9f`

## Goal

One position on a market Trading OS does not know no longer prevents the whole account
from being synchronized. The missing contract stays visible, and risk evaluation stays
blocked while it is missing.

## Problem

`BrokerSynchronizationServiceImpl.applyFinancialContractIfRequired` calls
`InstrumentFinancialContractResolver`, which throws when a CFD market is missing or
ambiguous. The exception cancels the whole synchronization: balances, other positions
and closed deals are lost too.

This happened on 2026-12-28 with an open EUR/USD position. PR 318 corrects the EUR/USD
name, but a position on a market absent from the catalogue would still block the account.

## Scope

- Save the balances and every position, including one without a resolved contract.
- Record explicitly that the contract of that position is unresolved, and why.
- Show the affected position and the reason to the user.
- Retry the resolution at the next synchronization.
- Refuse risk evaluation and execution revalidation for the account while an open
  position has no resolved contract.

## Out of Scope

- Any default contract, SPOT fallback or estimated multiplier.
- Changes to risk limits, or to the market catalogue.
- Automatic synchronization.

## Acceptance Criteria

- [x] With one known and one unknown position, balances and both positions are saved.
- [x] The unknown position is marked unresolved, and no contract value is invented.
- [x] Risk evaluation and execution revalidation are refused with an explicit reason.
- [x] A later synchronization that resolves the contract lifts the refusal.
- [x] A Market Data outage is distinguished from an unknown or ambiguous market.
- [x] Synchronization of known CFD, spot and perpetual positions is unchanged.

## Constraints

Story 0224 kept the current persistence policy, so this Story changes it deliberately.
Missing financial facts must fail closed, as ADR-082 requires.

## Relevant ADRs

`ADR-082`, `ADR-084`, `ADR-086`

## Validation

Trading Core and frontend tests, production build, `git diff --check`.

## Analysis

- The reason is stored on the position (`trades.contract_issue`, migration V70):
  `MARKET_UNKNOWN`, `MARKET_AMBIGUOUS`, `CONTRACT_INCOMPLETE` or
  `MARKET_DATA_UNAVAILABLE`.
- A contract stored earlier is kept when it cannot be confirmed again, but risk stays
  refused until a synchronization confirms it.
- cTrader trades CFDs only. A cTrader position whose symbol exists only as another
  product, such as Kraken spot, is reported as unknown instead of being valued as spot.
- Risk evaluation and execution revalidation check the open positions before any price
  is requested. PAPER accounts are not concerned.
