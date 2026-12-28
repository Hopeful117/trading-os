# Story 0259: Record Positions Opened and Closed Between Two Synchronizations

**Status:** Approved by the human engineer on 2026-12-28
**Primary modules:** `trading-core`, `trading-os-web`
**Baseline:** `main` at `8e229cb7`

## Goal

A broker position that was opened and closed before Trading OS could see it open is still
recorded as a closed trade, counted in the account results and visible to the user.

## Problem

`BrokerSynchronizationServiceImpl.replaceOpenPositions` creates a trade only from a position
that is open at the time of the synchronization. Closing deals are applied only to trades
that already exist.

On 2026-12-28, a real EUR/USD position (cTrader position 17787677) was sold at 1.06971 and
closed at 1.06991. No synchronization succeeded while it was open. The snapshot of 02:12 UTC
contains both deals and a gross result of -0.20 USD, but the account has no trade. Its results
therefore ignore this loss. Any short trade can be lost the same way.

No page lists closed trades today, so a user cannot notice that one is missing.

## Scope

- During synchronization, group the authoritative deals by broker position.
- Create one closed trade when the deals prove the whole life of a position that is neither
  open nor already known: opening deals, closing deals and equal opened and closed quantities.
- Take the side, the average entry and exit prices, the quantity, the opening and closing
  times and the realized result from the deals only.
- Count this trade in the existing account results, on its real closing date.
- List the closed trades of the account on the positions page, most recent first, with a
  result labelled as excluding fees.

## Out of Scope

- Positions whose opening is older than the seven-day deal window. Nothing is estimated.
- Fees and swap in the trade result. The stored result stays gross, as it is for other trades.
- Linking the trade to the plan that produced it.
- Automatic synchronization, and any additional request to cTrader.
- Kraken deals, which carry no position reference.

## Acceptance Criteria

- [x] A position opened and closed between two synchronizations creates one closed trade with
      the prices, quantity, times and result of its deals.
- [x] Synchronizing again creates no duplicate and changes no value.
- [x] Several opening or closing deals give quantity-weighted average prices.
- [x] Missing opening deals, unequal quantities or a missing result create no trade, and the
      reason is logged.
- [x] A truncated or unavailable deal history creates no trade.
- [x] A position that is still open, or a trade already recorded, behaves as before.
- [x] A closed trade never appears as an open position and never affects open risk.
- [x] The positions page lists closed trades, with explicit loading, empty and error states,
      and only for accounts owned by the user.
- [ ] After a synchronization within seven days, position 17787677 appears with a gross
      result of -0.20 USD.

## Constraints

- Deal history must be authoritative, as Story 0173 requires. Missing facts are never invented.
- An unresolved financial contract must not block the synchronization (Story 0257).
- No order is sent, changed or cancelled.
- PAPER accounts are unchanged.

## Relevant ADRs

`ADR-074`, `ADR-078`, `ADR-082`

## Validation

Trading Core and frontend tests, production build, `git diff --check`, then one
synchronization of the FTMO account by the user.

## Analysis

- The snapshot already contains every deal of the last seven days with its position
  reference, side, price, quantity and execution time. No contract or migration is needed.
- `trades` already has a unique constraint on the account and the broker position reference,
  which protects against duplicates.
- The trade is refused, with a logged reason, when a deal fact or the opening is missing, the
  quantities differ, the sides contradict each other, or the result is not in the account
  currency.
- The new read endpoint is `GET /api/v1/accounts/{accountId}/closed-trades`. It returns at
  most the last 100 closed trades of an account owned by the user.
- The financial contract of the closed trade is not resolved: it is needed only to value an
  open position.
- The last criterion stays open until a real synchronization confirms it.
