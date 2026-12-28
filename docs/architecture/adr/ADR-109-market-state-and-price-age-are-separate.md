# ADR-109 - Market State and Price Age Are Separate Facts

## Status

Accepted - approved by the human engineer on 2026-12-28 with Story 0268

## Date

2026-12-28

## Related ADRs

- ADR-006 - Market Data Service
- ADR-011 - market subscriptions
- ADR-077 - cTrader Market Data transport boundary
- ADR-094 - continuity and verified closure evidence

## Context

Story 0167 requires that provider silence never leaves old facts looking current. It was applied to the state of the
market: after 30 seconds without a cTrader price, an open market became `UNKNOWN`. A quiet market was then shown as
unknown, and changed state every minute.

## Decision

For cTrader markets:

1. The market state and the age of the price are two separate facts.
2. The state comes from the cTrader schedule, holidays and trading mode. It is `OPEN` only while the connection is
   proven alive.
3. The connection is alive when any message, including a cTrader heartbeat, was received recently. A lost or silent
   connection gives `UNKNOWN`.
4. The absence of a new price makes the price old. It does not change the state.
5. `OPEN` never proves that a price is recent. Whatever needs a current price checks its age.

## Consequences

- An entry order still needs a price of at most 30 seconds, checked by the execution-time risk evaluation. Without
  one, the order is refused before the broker is called.
- Closing a position needs an open market, not a recent price. On a quiet open market it is now possible. It was
  refused before, because the state was `UNKNOWN`.
- A new use of the market state must not treat `OPEN` as proof of a recent price.
