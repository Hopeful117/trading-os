# Story 0310: Add a cTrader Market on the Site

**Status:** Approved on 2026-12-30, developed, waits for the review and the installation
**Primary modules:** `market-data`, `gateway`, `trading-os-web`
**Baseline:** after Story 0309

## Goal

The trader finds any market of their cTrader account on the site, for example USD/JPY, and follows it without a restart.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **A new market is a setting too.** Its name, its Trading OS name and its product type are in `CTRADER_MARKET_DATA_MARKET_...`,
   read when Market Data starts.
2. **Only ten markets have a variable.** Another one needs a change of the code.
3. **The trader must guess the exact name.** A wrong name is only written in the log.

## Scope

- **On the page "Marchés suivis",** the search also shows the other markets of the cTrader account, with their exact names.
- **The trader confirms the product type** before adding. Trading OS never fills it in (ADR-081).
- **Then the market is added and followed in one step,** and can be opened and compared like the others.
- The added markets are kept in the database, for this account and environment. The markets of the settings work as today.

## Out of Scope

- **Plans and orders on the new market.** They need an accepted contract, whose multiplier drives the risk. It stays in the
  settings, with a restart, and the page says "lecture seule". A later Story can move it to the site with its own checks.
- Removing a market from Trading OS: plans and history can refer to it. The trader stops following it instead.
- Kraken markets, and any change of the risk rules.

## Acceptance Criteria

- [x] The markets of the settings and their contracts work exactly as before.
- [ ] A market of the account is added without a restart, then has a price, candles and a first reading of the watch.
- [x] Nothing is added without a product type chosen by the trader.
- [x] Two names of the account can never become the same Trading OS market.
- [x] A plan on a market without a contract is still refused, with a clear reason.
- [x] When cTrader does not answer, the page says so and adds nothing.
- [x] An agent or a request without a sign-in cannot list or add these markets.

Checked with automated tests and, for the page, in a browser with test data. The open criterion needs the real account.
The refusal without a contract is the existing one: Trading Core fails closed (`InstrumentFinancialContractResolverTest`).

## Repository Analysis

- `CTraderMarketData` finds the markets with `symbolMappings` and `symbolProductTypes`. It will also use the stored markets.
- The catalogue is read every hour. Adding a market has to start this read at once.
- The list of the account has every name. Market Data does not read the two currencies of each market today, but Broker Service
  does. The Trading OS name must come from them, not from the text of the name.
- Market Data accepts writes from services only. The Gateway already signs some requests of a signed-in trader, and will do the
  same for the two new ones.
- One new migration in Market Data.

## Implementation Notes

- `GET` and `POST /api/v1/ctrader/markets` in Market Data. The Gateway signs them for a signed-in trader and refuses an agent.
- The Trading OS name comes from the two assets of the account. The part after a dot is left out: `US100.cash` gives `US100`.
- A market named in the settings without a product type is off, so the trader can add it on the site.
- When the catalogue cannot be read after the addition, or leaves the market out, the addition is cancelled.
- The product type is `CFD` or `SPOT`. The page proposes no default answer.
- Migration `V29` of Market Data.

## Validation

- Tests of Market Data, of the Gateway and of the site, and production build.
- After the installation, on the real account: add one market, compare its price with cTrader, and see its first reading.

## Relevant ADRs

`ADR-077`, `ADR-081`, `ADR-082`, `ADR-090`, `ADR-118`
