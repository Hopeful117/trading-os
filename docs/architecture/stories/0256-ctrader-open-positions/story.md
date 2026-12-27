# Story 0256: Show Open cTrader Positions

**Status:** Approved by the human engineer on 2026-12-27
**Primary modules:** `trading-core`, `trading-os-web`
**Baseline:** `main` at `b91a335`

## Goal

The Positions page shows the open positions of the selected cTrader account, and says
clearly when it cannot.

## Problem

Found by reading the code, not observed in a running product:

1. For every LIVE account, `PositionController` calls a legacy broker endpoint that
   receives no account identifier. It cannot return the positions of the selected
   cTrader account.
2. When that call fails, the API returns an empty list. The page then displays
   "Aucune position ouverte", which can hide a real exposure.
3. `PositionQueryService` finds the market by symbol only and gives up when several
   match. EUR/USD exists four times locally, so its price would stay unavailable.
4. The close confirmation describes Kraken's FIFO rule for every broker.

## Scope

- Read cTrader positions from the latest stored snapshot of the selected account.
  This does not call cTrader and does not use the synchronization slot.
- Show when the positions were observed, because the snapshot can be old.
- Resolve the price with the cTrader CFD market.
- Report unavailable data as an error, never as an empty list.
- Do not offer the close button for cTrader positions yet. Show that the position is
  to be closed in cTrader.

## Out of Scope

- Closing a cTrader position from Trading OS. The reconciliation can conclude too
  early that a close did not happen, and needs its own story first.
- Take profit, which the stored snapshot does not contain.
- Kraken position retrieval and automatic synchronization.

## Acceptance Criteria

- [x] An open cTrader position appears with side, quantity, entry price and stop loss.
- [x] The observation time is visible.
- [x] Opening the page makes no account request to cTrader. The price still comes from
      Market Data, which can subscribe to the ticker.
- [x] A missing or failed snapshot displays an error, not "Aucune position ouverte".
- [x] An empty snapshot older than five minutes is reported as too old, because it does
      not prove that no position is open.
- [x] An absent take profit is shown as unknown, not as absent.
- [x] Kraken wording appears only for Kraken accounts.
- [x] PAPER positions behave as before.

## Relevant ADRs

`ADR-081`, `ADR-082`

## Validation

Trading Core and frontend tests, Prettier, production build, `git diff --check`.

## Analysis

The snapshot already carries positions, net unrealized P&L and the observation time.
`getLatestAccountSnapshot` reads the stored snapshot, as `BrokerAccountReadOnlyStatusService`
already does. The API response needs two additional fields, for the provider and the observation time;
existing fields are unchanged.
