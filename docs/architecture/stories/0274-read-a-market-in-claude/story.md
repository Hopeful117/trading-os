# Story 0274: Read a Market in Claude Before Preparing a Plan

**Status:** Approved and merged on 2026-12-29 (PR 352), waiting for the installation and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `f0db7d50`

## Goal

When the trader and Claude discuss a trade, Claude asks Trading OS for one reading of the market: the trend on three
timeframes, the price levels that matter and the normal size of a move. The stop loss and the targets are then chosen
from these facts, not from the last price and web searches.

## Context

This is the first of several small increments. Market Intelligence already calculates most of these facts for its scans.
They are not usable in a discussion today.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **Claude cannot read the trend analysis.** `GET /api/v1/intelligence/trend-context/{marketId}` exists, but
   `MiAgentAccessPolicyFilter` does not allow it for agents, the controller accepts only a user, and the MCP adapter has
   no tool for it.
2. **The analysis exists only after a scan.** The endpoint returns what the last analysis stored. A scan needs an
   account and an objective, and it can create opportunities from a strategy that is not validated.
3. **The available tools give a conclusion, not a reading.** `get_market_thesis` needs a direction chosen in advance and
   returns the last stored thesis.

## Scope

- Add one read-only operation in Market Intelligence that calculates the reading of one market when it is asked.
- Add one MCP tool, `read_market`, that returns it. Its only argument is the market.
- For each timeframe already configured (4 hours, 1 hour and 15 minutes by default), return:
  - the direction, the regime and the phase;
  - the confirmed highs and lows, with their price and time, the protected level, and any break of structure;
  - the position of the price against the 50-period average, and the slope of this average;
  - the ATR, and whether it is abnormal.
- For the whole market, return the alignment of the timeframes, and their contradictions.
- For each level, return its distance from the reference price, in price and in ATR of the same timeframe.
- Say which reference price is used and how old it is. Without a known current price, use the close of the last finished
  15-minute candle and say so.
- Say what is missing or old, for each timeframe. A missing fact is never replaced by an estimate.

## Out of Scope

- A buy or sell suggestion, a score, a probability, or a proposed stop loss or target.
- Creating a scan, an observation, an opportunity or a plan.
- The high and low of the day and the week, the calendar, the check of a planned stop loss, and any page of the site.
  They are the next increments.
- New indicators, and any change to the rules or settings of the existing analysis.
- Measuring whether these facts predict the market. This is quantitative research, which the V1 definition places in V2.

## Decision Included in This Story

Approving this Story also approves one new read for agents. The operation reads public market data only. It follows the
rule of `get_market_thesis`: an authenticated agent, an explicit entry in the allow-list, no new grant and no account
data. Every other agent restriction stays unchanged.

## Acceptance Criteria

- [ ] For EUR/USD CFD on cTrader, Claude gets the reading with one call, without a previous scan.
- [x] For the same candles, the reading gives the same trend, levels and ATR as a scan does.
- [x] Each level has its distance from the reference price, checked by tests in both directions.
- [x] With missing or old candles, the timeframe is marked as such and the other timeframes are still returned.
- [x] A weekend between two candles does not make the reading unavailable.
- [x] If the candles cannot be read, the tool gives a clear error and no partial value that looks valid.
- [x] The operation writes nothing: no analysis, observation, opportunity or plan.
- [x] A repeated call within the same 15-minute candle does not ask cTrader for the candles again.
- [x] An agent still cannot call the other analysis endpoints.
- [x] The answer is short enough for a discussion: no fingerprints or internal references.

## Constraints

- The calculation stays in Market Intelligence. The MCP adapter only passes the result on (ADR-089).
- Reuse the existing engines. Do not write a second calculation of the trend, the levels or the ATR.
- The tool describes what it returns as facts calculated from past prices, not as evidence that a trade is good.
- Do not merge or install before the V1 closing walkthrough, unless the trader decides otherwise.

## Relevant ADRs

`ADR-020`, `ADR-056`, `ADR-076`, `ADR-088`, `ADR-089`, `ADR-090`

## Repository Analysis

- **Candles.** `TrendContextRoleHistoryContextContributor` already reads the three timeframes from Market Data, 60 candles
  each, and asks for more when some are missing. One reading normally needs three requests for candles.
- **Levels.** `MarketStructureEngine` finds the confirmed highs and lows. The code that prepares its input is private in
  `MarketStructureAnalysisCapability` and must be moved to a shared class, without changing its behavior.
- **Trend, average and ATR.** `TrendContextEngine` is a pure calculation and can be called without a scan. It
  does not treat the weekend as a gap.
- **Volatility.** `VolatilityCalculator` refuses any gap between candles by default, so it would often be unavailable on
  forex after a weekend. This Story uses the ATR of `TrendContextEngine` instead.
- **History covered.** 60 candles of 4 hours are about ten trading days. Older levels are not seen.
- **Current price.** Market Data already gives a price snapshot to Market Intelligence. It can be empty after a restart,
  which is why the close of the last finished candle is the fallback.
- **Routes.** The Gateway already sends `/api/v1/intelligence/**` to Market Intelligence. No route, migration or
  configuration change is expected.

## Validation

- Tests of Market Intelligence and the MCP adapter, including the agent allow-list.
- After installation: read EUR/USD with the market open, and compare the levels and the ATR with the cTrader chart.

## Implementation Notes

- **Operation.** `GET /api/v1/intelligence/market-readings/{marketId}`, for the trader and for an authenticated agent.
- **Levels.** Each timeframe shows the five nearest levels above and below the price, and the protected level. The number
  of farther levels is returned, so that nothing is hidden silently.
- **Reference price.** The most recent of the price received by Market Data and the last finished candle. cTrader gives no
  last trade, so the price is the middle of the bid and the ask, and both are returned.
- **Requests to cTrader.** The candles are kept until the next 15-minute close. If this candle is not published yet, they
  are asked for again after one minute. A failed read is not kept. The current price is asked for at each call when Market
  Data has no recent one.
- **Number of requests for candles.** Three when 60 finished candles come back at once. A timeframe with fewer asks for more
  history, by the same rule as a scan.
- **Not run yet.** No real cTrader price was read. The first acceptance criterion waits for the trial after installation.

## Next Increments

Each one gets its own Story and approval. The order can change after the first trial.

| Order | Increment | What it gives for a plan |
|---|---|---|
| 1 | Read a market (this Story) | Trend, levels and size of a normal move |
| 2 | Check a planned stop loss and targets | Distance in ATR, levels in the way, reward against risk, before the plan is created |
| 3 | Day and week references | High and low of the previous day and week, and the part of the usual daily range already used |
| 4 | Economic calendar in Claude | Announcements before and during the trade. News Service refuses agents today, and covers American announcements only |
| 5 | Reading on the site | The same facts next to the plan, when the trader decides |
