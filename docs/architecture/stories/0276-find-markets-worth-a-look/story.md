# Story 0276: Find the Markets Worth a Look in Claude

**Status:** Approved and merged on 2026-12-29 (PR 354), waiting for the installation and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `9b11c85e`

## Goal

The trader asks Claude: "What is worth a look now?" In one call, Trading OS reads several markets and says which ones are in
a known situation, and why. The trader picks one, reads it with `read_market`, then checks an idea with `check_trade_idea`.

## Context

The trader wants tools that help to find ideas. The first two tools work on one market that is already chosen. This Story
adds the step before, and starts the new list of increments at the end of this document.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The scan does not select.** The only strategy that runs, `LEGACY_OHLC_TREND`, accepts any price change that is not
   zero. Almost every market gives an opportunity, so an opportunity does not mean that the market is interesting. Its code
   says that it is not validated.
2. **The two other strategies do not help.** `OHLC Range Expansion` and `Conservative Trend Following` are disabled, not
   validated, and written for crypto on Kraken only.
3. **A scan is heavy for a simple look.** It needs an account and an objective, and it stores analyses and opportunities.
4. **Reading markets one by one is slow.** With `read_market`, Claude must call each market and compare the answers itself.

## Scope

- Add one read-only operation in Market Intelligence, and one MCP tool, `compare_markets`. It takes one to ten markets.
- For each market, use the reading of `read_market` and return the situations found, each with the facts behind it:

| Situation | Rule |
|---|---|
| Pullback in a trend | The 4-hour trend is up or down, and the 1-hour phase is a pullback in the same direction |
| Aligned trend | The 4-hour and 1-hour trends have the same direction, without a pullback |
| Near a level | The price is at 0.5 ATR of 1 hour or less from a 4-hour or 1-hour level |
| Break of structure | A break confirmed on 4 hours or 1 hour, not taken back since |

- Return the warnings of each market too: a move already extended, an abnormal ATR, timeframes that contradict each other,
  and old or missing data.
- Group the markets: with a situation, without a situation, not read. The order inside a group is the order of the request.
- Return the trend of each timeframe and the reference price with its age, so that the trader sees the state at a glance.
- If the reading takes too long, return the markets already read and list the others as not read. The next call continues
  with the candles already kept.

## Out of Scope

- A score, a ranking, a probability, or a word such as "good" or "attractive". No proof exists that these situations gain.
- An entry, a stop loss or a target.
- Creating a scan, an observation, an opportunity or a plan.
- Changing, enabling or validating a strategy, and changing the existing scan.
- Adding markets, watching them in the background, alerts, and any page of the site. They are later increments.

## Decision Included in This Story

- **One new read for agents,** under the same conditions as `read_market`: public market data only, an authenticated agent,
  one exact entry in the allow-list, no new grant and no account data.
- **The rules of the table,** including the distance of 0.5 ATR. They are a way to sort what to look at. They are not
  measured, and the answer says so.

## Acceptance Criteria

- [ ] For the cTrader markets available, Claude gets the comparison with one call, without a previous scan.
- [x] Each situation has a test where it is present and a test where it is absent, in both directions.
- [x] Each situation comes with its timeframe and the values that explain it.
- [x] A market without a situation is listed as such. The answer can say that nothing stands out.
- [x] The facts are those of `read_market` for the same candles.
- [x] One market that cannot be read does not prevent the others from being returned.
- [x] After the time limit, the unread markets are listed, and a second call reads them without asking again for the first.
- [x] The operation writes nothing: no analysis, observation, opportunity or plan.
- [x] An agent still cannot call the other analysis endpoints.
- [x] The answer for ten markets is short enough for a discussion.

## Constraints

- One calculation of the facts, shared with `read_market`. The rules stay in Market Intelligence, and the MCP adapter only
  passes the result on (ADR-089).
- Respect the limit of cTrader: 5 requests for past prices per second and per connection, as its documentation says.
- No migration, configuration or Gateway route is expected.

## Relevant ADRs

`ADR-020`, `ADR-034`, `ADR-036`, `ADR-089`, `ADR-090`, `ADR-102`

## Repository Analysis

- **Facts.** `MarketReadingService` already gives the direction, the phase, the breaks, the levels and the ATR. The engine
  also calculates an attention value, with names such as `CONTEXTUALLY_ATTRACTIVE`. It is not used here, because the name
  reads as a verdict.
- **Number of markets.** The configuration of cTrader has four instruments: EUR/USD, GBP/USD, XAU/USD and US30. In
  `docker-compose.yml`, GBP/USD and XAU/USD have no product type by default, so they can be missing unless the local
  settings add it. Only EUR/USD has the accepted contract that a plan needs. The tool is useful from the start, but its
  value grows with increment 2.
- **Duration.** Each request for candles opens and authenticates its own cTrader connection, and a market needs at least
  three. The real duration for four markets must be measured after installation. This is why the time limit is in the scope.
- **Passive monitoring.** `PassiveScanRun` can already read markets in the background. It is disabled by default and gives
  its candidates from the strategy described in the Problem. It is a base for increment 5, not for this Story.

## Validation

- Tests of Market Intelligence and the MCP adapter, including the agent allow-list.
- After installation: compare the available markets, check the situations on the cTrader charts, and note the duration.

## Implementation Notes

- **Operation.** `GET /api/v1/intelligence/market-comparison?marketIds=...`, for the trader and for an authenticated agent.
- **Time limit.** The answer comes after 25 seconds at most. The market being read at that moment is finished in the
  background, and its candles are kept for the next call.
- **Prices.** They are asked for once for all the markets, and waited for 6 seconds at most. Without them, the last finished
  candle gives the price, and the answer says so.
- **Not read.** A market is also listed as not read when both the 4-hour and the 1-hour candles are missing.
- **Old data.** On a closed market, the situations are still returned, with a warning on each old timeframe.
- **To check in the trial.** The rule of 0.5 ATR may find a near level on many markets. If so, the distance must be reduced.
- **Not run yet.** No real cTrader price was read. The first acceptance criterion waits for the trial after installation.

- **Correction after the first real trial (2026-12-29).** The engine looks for a return in the two candles after a break
  only, so a break taken back later was still shown. The reading now looks at every later finished candle, as the rule
  of the table says. The engine and the trend do not change.

## Next Increments

This list replaces the one of Story 0274. Each increment gets its own Story and approval.

| Order | Increment | What it gives to find ideas |
|---|---|---|
| 1 | Compare several markets (this Story) | The markets worth a look, and why |
| 2 | More cTrader markets | A wider choice. Each market needs its contract, checked on the real account |
| 3 | Day and week references (former point 3) | New situations: near the high of the previous day, or usual daily range already used |
| 4 | Economic calendar in Claude (former point 4) | A warning before an announcement. News Service refuses agents today, and covers American announcements only |
| 5 | Watch while the trader is away | The same comparison at regular times, and a message when a new situation appears |
| 6 | On the site (former point 5) | The comparison and the reading, next to the markets and the plan |

**V2, not in this list:** measuring if these situations come before a gain, a score or a ranking based on past results, new
validated strategies, and backtests. They are quantitative research.

None of these increments is needed to close V1.
