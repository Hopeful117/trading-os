# Story 0282: Warn When an Idea Repeats an Open Position

**Status:** Approved and merged on 2026-12-29 (PR 360), waiting for the installation and the real trial
**Primary modules:** `trading-core`, `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `89dabf88`, the merge of PR 359 (Story 0281)

## Goal

Before preparing a plan, Claude can say: "You already have a buy on EUR/USD. This buy on GBP/USD moves almost the same way."
The trader then decides with this fact in view.

## Context

Story 0281 says which markets move together, but it does not know the positions of the trader. This Story puts both together.
It is the next step announced in Story 0281, after the trader asked to continue building tools.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The link is left to Claude.** Claude would have to read the positions, find their markets, ask for the links and reason on
   the directions. A mistake on one direction reverses the conclusion.
2. **The risk rules do not see it.** They add up the risks of the positions, but nothing says that two of them depend on the same
   move. No code in the risk rules or in Trading Core uses such a link.
3. **The market of a cTrader position can be missing for Claude.** The Positions page looks only among the cTrader markets
   since Story 0256. The read given to agents still looks by symbol among all providers, and gives up when several match.

## Scope

- One read in Trading Core for agents, and one MCP tool, `check_idea_overlap`: an account, a market and a direction.
- For each open position of the account, the answer gives:

| Result | Rule |
|---|---|
| Same market, same direction | The position is on the same market |
| Same market, opposite direction | The idea would reduce or offset the position |
| Same way | The markets are linked, and both ideas gain on the same move |
| Opposite way | The markets are linked, and one gains when the other loses |
| No strong link | The link is weaker than 0.7. Its value is given |
| Unknown | The market or the link could not be read, with the reason |

- For each currency, what the idea and the positions buy and sell: "the dollar is sold by 2 positions and by this idea".
- The time of the positions, because they can come from an old snapshot.
- Correct point 3 of the Problem, so that a cTrader position keeps its market in the agent read.

## Out of Scope

- A refusal, a limit or a reduction of the quantity. That would change the risk rules and needs its own Story and ADR.
- An amount of risk shared between positions, and the plans that are not open yet.
- Positions of other accounts of the trader.
- A warning on the site or in the form that decides a plan. It can follow if the tool proves useful.

## Decisions Included in This Story

- **It informs and never blocks.** The risk evaluation stays the only authority.
- **The limit of 0.7** is the one of Story 0281.
- **No new permission.** The agent needs the existing `positions:read` permission on the account.
- **One internal read** from Trading Core to Market Intelligence, with the service identity that already exists.

## Acceptance Criteria

- [x] A buy on GBP/USD with an open buy on EUR/USD and a link of 0.8 gives "same way".
- [x] With two opposite markets, a buy and a sell give "same way", and two buys give "opposite way".
- [x] A position on the same market is recognised in both directions, without using the link.
- [x] The currencies are right when the dollar is first or second in the pair, and gold and indices are named as such.
- [x] An account without a position gives an empty list, and positions that cannot be read give an error, never an empty list.
- [x] When the links cannot be read, the positions and the currencies are still returned, with the reason.
- [x] An agent without `positions:read` on this account is refused, and another owner's account is never read.
- [x] A cTrader position gives its market even when another provider has the same symbol.
- [x] The operation creates, changes and refuses nothing.
- [ ] With a real demo position, the trader finds the answer consistent with the cTrader charts.

## Constraints

- The directions are combined in Trading Core, never in the MCP adapter (ADR-089).
- Market Intelligence receives market identifiers only, never the account or the positions.
- No migration, no setting, and no new broker request beyond the read of positions that exists.

## Relevant ADRs

`ADR-089`, `ADR-090`, `ADR-105`, `ADR-110`

## Repository Analysis

- **Positions.** `AgentBusinessController` already reads the positions of an account with its grant, for PAPER and LIVE.
- **Links.** `MarketLinksService` accepts ten markets at most. An account with more than nine other markets gets the links of
  the nine most recent positions, and the others are named as unknown.
- **Service call.** Trading Core already calls internal reads of Market Intelligence with its service identity.
- **Duration.** The links wait 25 seconds at most. The MCP tool needs a longer limit than its usual one.

## Implementation Notes

- **Read:** `GET /api/v1/agent/broker-accounts/{id}/idea-overlap?marketId=...&direction=LONG|SHORT`, and the MCP tool
  `check_idea_overlap`.
- **Internal read:** `GET /internal/v1/market-links/{marketId}?otherMarketIds=...`, for Trading Core only. It names the markets
  by identifier, because two markets can have the same name.
- **The positions read of the agents changes too.** For a cTrader account it now uses the same rules as the Positions page: only
  the cTrader markets, and an error when the snapshot is incomplete, or empty and more than 5 minutes old. Before, the
  agent received a shorter or empty list. The opening time of a cTrader position is now absent, because the snapshot does not
  give it: the time of the snapshot was shown instead.
- **Nine markets at most.** cTrader does not give the opening time, so these positions keep the order of the account.
- **Indices.** An index position counts for the index only. Its quote currency is the one of its gains: it is not sold.
- **PAPER accounts.** The market is still found by symbol among all providers. When several match, the result is unknown,
  with the reason.

## Validation

- Tests of Trading Core, Market Intelligence and the MCP adapter, including the refusals.
- Result for Trading Core: 1,280 tests were run and 1,265 passed. 12 need Docker, so they are run by the CI, and 3 are
  skipped in this environment.
- Result for Market Intelligence: 1,289 tests were run and 1,287 passed. The two others need Docker.
- The 118 tests of the MCP adapter passed. No real price and no real position was read.
- After installation: one idea against a real demo position, in both directions.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 9 | Warn when an idea repeats an open position | This Story |
| 5 | Plans on indices | After Part B of Story 0279 |
| 7 | On the site | After the real trial |
