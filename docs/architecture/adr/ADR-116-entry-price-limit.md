# ADR-116 - Entry Price Limit of a Market Plan

## Status

Accepted - approved by the human engineer on 2026-12-30, with Story 0301

## Date

2026-12-30

## Related ADRs

- ADR-041 and ADR-098 - the trader sends each order, and the risk is checked again just before
- ADR-104, ADR-105, ADR-106 - decision form, plan prepared by an agent, accepted risk
- ADR-108 and ADR-109 - refusals the trader can act on, price age

## Context

A plan at market has a stop, a target and a quantity, but no last acceptable entry price. The trader and Claude agree on it
in words, and nothing in Trading OS applies it. The stop is sent to cTrader as a distance from the reference price of the
plan, so a late order also moves the stop by the same distance.

## Decision

1. A plan at market can hold an **entry price limit**: the lowest price for a sale, the highest for a purchase. It is
   optional. It comes from the trader, and an agent must not choose it alone.
2. The limit belongs to the version of the plan. It must be on the unfavorable side of the reference price, or equal to
   it, and before the target.
3. The execution-time check of Trading Core compares it with the same price as the last risk check: the bid for a sale,
   the ask for a purchase, 30 seconds old at most. Equal to the limit is accepted.
4. Beyond the limit, or without this price, no order is sent. A price beyond the limit ends this plan: a new entry needs
   a new plan and a new decision. A missing price can be tried again.
5. The limit is an additional condition. It never replaces or relaxes a risk rule, and it never sends an order.
6. The rule that sends the stop as a distance does not change. The loss stays the planned one, and the limit bounds how
   far the stop can move.

## Accepted Limit

The price can still move between the check and the execution, and it can be up to 30 seconds old. The limit prevents a
late order. It does not guarantee the execution price.

## Alternatives

- **`MARKET_RANGE` order of cTrader** (base price and maximum slippage). It would cover the last seconds at the broker.
  Kept for a later story, after a proof on the trial account of its behavior with a relative stop and a refused order.
- **`LIMIT` order.** It waits at the broker and can execute without the trader. It is a different decision.
- **Check on the page only.** Rejected: the page can be old, and the service decides.
- **Stop sent to stay at its exact level.** The loss would then grow with a worse entry. It would change the accepted risk.
- **A limit required for every plan.** Rejected for now: the trader decides after some use.
