# Story 0283: Follow the Open Positions in Claude

**Status:** Approved and merged on 2026-12-29 (PR 362), waiting for the installation and the real trial
**Primary modules:** `trading-core`, `market-intelligence`, `broker-service`, `mcp-adapter`
**Baseline:** `main` at `7d883b62`, the merge of PR 360 (Story 0282)

## Goal

The trader asks "where are my positions?", and Claude answers with facts: "Your buy on EUR/USD is 0.6 ATR from its stop and
1.4 ATR from its target. The high of yesterday is on the way. An American announcement is due in two hours."

## Context

Stories 0274 to 0282 help before a trade: find a market, read it, check the prices, avoid repeating a position. Nothing helps
once the position is open. These tools now belong to V1, because they serve the normal use of a trader.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **No tool compares an open position with the market.** `get_authorized_positions` gives its prices, `read_market` gives the
   levels, and Claude would have to put them together. `check_trade_idea` measures from a new entry, not from an open position.
2. **The target of a cTrader position is lost.** Broker Service reads the stop loss of the position, but not its take profit.
   The snapshot has no field for it, so the Positions page cannot show it either.
3. **The opening time of a cTrader position is lost** in the same way.

## Scope

- One read in Trading Core for agents, and one MCP tool, `follow_positions`: an account.
- For each open position:

| Fact | Detail |
|---|---|
| Price now | The one at which the position would close: bid for a buy, ask for a sell. With its time |
| Move since the entry | In price and in ATR |
| Stop loss | Its distance from the price now, and whether it is beyond the entry. A missing stop is said clearly |
| Target | Its distance from the price now. A missing target is said clearly |
| What remains | The ratio between the distance to the target and the distance to the stop |
| On the way | The levels, and the highs and lows of the previous day and week, before the stop and before the target |
| Trend | With the position, against it, or not clear, on each timeframe |

- The announcements of the next 24 hours for the currencies of these positions, with the state of each source (Story 0278).
- Broker Service reads the take profit and the opening time of a cTrader position, and the snapshot carries them. The Positions
  page then shows the target.

## Out of Scope

- An advice to close, to move the stop or to take a part of the gain.
- Closing or changing a position. Closing keeps its own path, with the decision of the trader.
- An alert while the trader is away. It can follow, as a second step.
- Pending orders, and positions of other accounts.
- Commissions, overnight fees and slippage. The answer says that they are not included.

## Decisions Included in This Story

- **Facts only.** No score and no verdict on the position.
- **No new permission.** The agent needs the existing `positions:read` permission on the account.
- **The risk rules do not change.** The take profit is shown, and no rule uses it.
- **Two optional fields in the snapshot.** Snapshots already stored stay readable, without a target.

## Acceptance Criteria

- [x] For a buy and for a sell, the distances to the stop and to the target are right, in price and in ATR.
- [x] A stop beyond the entry is named as such, and a position without a stop or without a target says so.
- [x] Only the levels between the price now and the stop, or the target, are on the way.
- [x] When the price has already passed the stop or the target of the snapshot, the answer says that the position may be closed.
- [x] When a market cannot be read, the position stays in the answer with the reason, and the others are complete.
- [x] Positions that cannot be read give an error, never an empty list.
- [x] When the calendar cannot be read, the positions are still returned, and the answer never says that no announcement is due.
- [x] The take profit and the opening time of a cTrader position reach the snapshot. A position without them, and an old
  snapshot, stay readable.
- [x] An agent without `positions:read` on this account is refused, and another owner's account is never read.
- [x] The operation creates, changes and closes nothing.
- [ ] With a real demo position, the stop, the target and the levels are the same as on the cTrader chart.

## Constraints

- The position is compared with the market in Trading Core, never in the MCP adapter (ADR-089).
- Market Intelligence receives market identifiers only, never the account or the positions.
- cTrader names stay inside its adapter in Broker Service.
- No migration, no setting, and no new request to cTrader: the two fields come with the answer that is already read.

## Relevant ADRs

`ADR-089`, `ADR-090`, `ADR-105`

## Repository Analysis

- **Positions.** The read shared by `/positions` and `/idea-overlap` since Story 0282 gives the positions and their time.
- **Market.** `MarketReadingService` gives all the levels of a market, and several markets are already read within 25 seconds.
- **Service call.** The internal read of Story 0282 is the pattern for this one.
- **Snapshot.** It is stored as JSON, so two optional fields need no migration.
- **Field names.** `takeProfit` and `openTimestamp` are the names in the message definitions that cTrader publishes with its
  Python library. The last criterion proves them with a real answer.

## Implementation Notes

- **Read:** `GET /api/v1/agent/broker-accounts/{id}/position-follow-up`, and the MCP tool `follow_positions`.
- **Internal reads:** `GET /internal/v1/market-readings` and `GET /internal/v1/economic-calendar`, for Trading Core only. They
  are separate, so a problem with one does not hide the other.
- **Missing or unknown.** A target is "missing" only when the broker data can tell. In a cTrader snapshot stored before this
  Story, and for a Kraken position, it is "unknown".
- **Without a live quote**, for example on a weekend, the last finished candle gives the price, and the answer says so.
- **Announcements.** Those of low importance are left out. Those without a known currency are kept, with no currency. When only
  the day is known, the announcement is kept from the current day.
- **Ten markets at most.** The positions on other markets stay in the answer, with the reason.
- **Positions page.** The target of a cTrader position appears in the list and in the detail page, whose scenarios then
  include it. The opening time is filled too.

## Validation

- Tests of the four modules, including the refusals, the missing values and an old snapshot.
- Result for Trading Core: 1,294 tests were run and 1,279 passed. 12 need Docker, so they are run by the CI, and 3 are
  skipped in this environment.
- Result for Market Intelligence: 1,291 tests were run and 1,289 passed. The two others need Docker.
- Result for Broker Service: 469 tests were run and 465 passed. The four others need Docker.
- The 119 tests of the MCP adapter passed. No real price and no real position was read.
- After installation: one real demo position with a stop and a target, compared with the cTrader chart.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 10 | Follow the open positions | This Story |
| 11 | Tell what changed on a position while the trader was away | After this Story |
| 7 | The intelligence tools on the site | To write |
| 5 | Plans on indices | After Part B of Story 0279 |
