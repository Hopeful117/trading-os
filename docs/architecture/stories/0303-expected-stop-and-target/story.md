# Story 0303: Show the Stop and the Target Expected at the Current Price

**Status:** Implemented, waiting for human review. Requested by the human engineer on 2026-12-30.
**Primary modules:** `trading-os-web`, `trading-core`, `market-intelligence`
**Depends on:** Story 0301

## Goal

Before sending an order at market, the trader sees where the stop and the target would really be.

## Problem

cTrader takes the stop and the target of an order at market as distances from the reference price of the plan. They follow the
execution price. On 2026-12-30 the plan said 1.0635 and 1.0596 for a sale at 1.06194. It was executed at 1.06181, and the
position got 1.06337 and 1.05947. The loss was the planned one, but the stop can leave the level that justifies it. The page
showed the levels of the plan only.

## Scope

- Near the live price, the page shows the expected stop and first target, next to those of the plan.
- Only for an order at market on a cTrader account connected to the broker. Other cases keep the levels of the plan.
- The plan returned to the page now has its reference price. It was already stored.

## Out of Scope

- The order itself, the rule that sends the stop as a distance (ADR-116), and the risk rules do not change.
- An alert when the expected stop passes a chart level: Trading OS does not store which level justifies the stop.

## Acceptance Criteria

- [x] For a sale and a purchase, each expected level is the level of the plan moved by the live price minus the reference price.
- [x] The price is the bid for a sale and the ask for a purchase.
- [x] Nothing is shown for a simulated account, another broker, a `LIMIT` entry, or a missing reference price.
- [x] The page stays usable when the account cannot be read.

## Known Limits

- The execution price can still differ from the price on the page.
- When the account cannot be read, the page shows only the levels of the plan, without saying why.
