# Story 0258: Record the Fills of a LIVE Order

**Status:** Approved by the human engineer on 2026-12-28
**Primary modules:** `broker-service`, `trading-core`, `trading-os-web`
**Baseline:** `main` at `efa85a9f`

## Goal

After a LIVE order is executed, Trading OS shows the quantity, price, time and fees that
the broker reported.

## Problem

The first real cTrader order (2026-12-28) was filled, but Trading OS still stores it as
`ACKNOWLEDGED` with no fill:

1. The Broker Service acknowledgement carries only the order and correlation ids.
2. The reconciliation result carries only a status, without quantity or price.
3. The execution intent becomes `COMPLETED` once the order is acknowledged, and recovery
   ignores completed intents. The order is never read again.

## Scope

- Carry normalized fills through the broker-neutral contract: fill id, order id,
  quantity, price, fee and execution time.
- Obtain them from the deals the broker reports for the order.
- Add them to the stored order, which becomes partially filled or filled.
- Update an acknowledged order after its intent is completed.
- Show the fills on the execution page.

## Out of Scope

- Sending an order again, for any reason.
- Closing or modifying a position.
- Reconstructing the price from the plan or from market data.

## Acceptance Criteria

- [ ] A filled cTrader market order shows its real price, quantity, time and fees.
- [x] Several deals for one order are all recorded, and a partial fill remains partial.
- [x] Reading the same deal twice creates one fill only.
- [x] Without evidence of a fill, the order stays acknowledged and the price is unknown.
- [x] No order is submitted, changed or cancelled while fills are being collected.
- [x] cTrader field names and units stay inside the cTrader adapter.
- [x] PAPER orders behave as before.

The first criterion stays open until a real order confirms it.

## Decisions

- Fills are read during account synchronization, from the deals the snapshot already
  contains. This adds no call to cTrader.
- The broker-neutral deal gains one optional field, `filledOrderReference`. No
  responsibility moves between services, so no ADR is amended.

## Relevant ADRs

`ADR-078`, `ADR-098`

## Validation

Broker Service, Trading Core and frontend tests, production build, `git diff --check`,
then one small order executed by the human trader.

## Analysis

- A deal proves a fill only when cTrader reports it as filled or partially filled, with a
  volume, a price and its own execution time.
- The stored snapshot of the first real order showed a fee of `-0.03`: cTrader reports a
  commission as a negative amount. The cTrader adapter now converts it to a positive cost,
  as the broker-neutral fee requires. Risk calculations reject a negative fee, so a closed
  cTrader deal could not be evaluated before.
- A deal without a commission is not recorded, because the fee would be invented. The
  order then stays acknowledged and a warning is logged.
- The snapshot covers seven days. An order synchronized later than that keeps no fill.
