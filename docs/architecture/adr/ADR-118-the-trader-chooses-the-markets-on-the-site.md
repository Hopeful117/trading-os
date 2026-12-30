# ADR-118 - The Trader Chooses the Followed Markets on the Site

## Status

Accepted - approved by the human engineer on 2026-12-30, with Stories 0309 and 0310. Changes point 5 of ADR-110.

## Related ADRs

- ADR-081 - cTrader instrument product classification
- ADR-090 - agent identity and permissions
- ADR-110 - the market watch keeps facts only

## Context

The watched markets and the cTrader markets known by Trading OS are settings, read at the start of two services. Each change
needs a file and a restart, which the trader avoids while a position is open.

## Decision

1. The list of the watched markets belongs to Market Intelligence, in its database. The setting only fills it the first time.
2. The cTrader markets added by the trader belong to Market Data, in its database, beside those of the settings. When both
   describe the same market, the setting wins, unless it leaves the market off without a product type.
3. Only a signed-in trader changes them, on the site. An agent can read the watch but cannot change anything.
4. The trader confirms the product type of each added market. Nothing is deduced from its name or its provider.
5. The contracts that allow a plan stay in the settings. Following a market never gives the right to trade it.

## Consequences

- A change needs no restart, and the watch has no hole.
- After the first start, a change of `MARKET_WATCH_MARKETS` has no effect. The documentation says so.
- The list is common to all users of the installation.
