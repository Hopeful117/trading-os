# Story 0254: Order Readback Before Execution

**Status:** Approved by the human engineer on 2026-12-27
**Primary module:** `trading-os-web`
**Baseline:** `main` at `ef52ef7`

## Goal

The trader can re-read the complete order, with exact prices, on the screen that
sends it to the broker.

## Problem

Found by reading `plan-page.html`, not observed in a running product:

1. The `executionReady` screen, which carries **Execute Trade**, shows only the
   instrument, direction and risk decision. Quantity, stop loss, take profit, order
   type and account are absent.
2. The proposal and accepted screens round every price to two decimals. An EUR/USD
   stop at 1.17432 is displayed as 1.17, so an input error cannot be seen.
3. The average fill price after execution is rounded the same way.
4. The market context labels a CFD market "Spot".

## Scope

- Show order type, quantity, stop loss, take profits, account and expiry on the
  `executionReady` and `authorizedExecution` screens.
- Display plan prices and the average fill price without losing entered decimals.
- Say explicitly that a Market order has no entry price fixed in advance.
- Label CFD markets correctly.

## Out of Scope

- Any backend, contract, risk rule or execution behavior.
- Reference price prefill on the manual ticket.
- The Positions page.

## Acceptance Criteria

- [x] Before **Execute Trade**, the trader sees order type, quantity, stop loss,
      take profits, account and expiry on the same screen.
- [x] A price of 1.17432 is displayed as 1.17432 on every plan screen.
- [x] A Market plan displays no misleading or empty entry price.
- [x] Execution commands and their payloads are unchanged.

## Relevant ADRs

None changed. Human authority over execution is defined in `AGENTS.md`.

## Validation

Frontend tests, Prettier, production build and `git diff --check`.

## Analysis

All displayed values already exist in `TradePlanResponse`; no API change is needed.
The change is limited to the plan page and its tests. It needs a rebuild of the web
container only, which can share the rebuild required by Story 0253.
