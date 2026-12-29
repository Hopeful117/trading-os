# Story 0275: Check a Stop Loss and Targets in Claude Before Creating the Plan

**Status:** Approved and merged on 2026-12-29 (PR 353), waiting for the installation and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `a6e8745b`

## Goal

The trader and Claude have an idea: a direction, an entry, a stop loss and one or more targets. Before the plan is
created, Trading OS compares these prices with the market: the size of a normal move, the price levels in the way and the
gain against the risk. The trader can then move the stop or a target while nothing exists yet.

## Context

This is the second increment of the list in Story 0274. `read_market` describes the market. This tool puts one trade idea
on that reading.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **Claude would do the calculation itself.** With `read_market` alone, Claude must subtract prices, divide by the ATR and
   compare levels in the conversation. ADR-089 asks for these calculations to be made in Trading OS.
2. **Some levels are not visible.** `read_market` shows the five nearest levels on each side. A level between the entry and
   a distant target can be missing from the answer.
3. **The gain against the risk comes too late.** It is calculated when the plan is created. To try another stop, a second
   plan is needed.
4. **The plan shows one target only.** Its gain/risk ratio uses the first target, even when there are several.

## Scope

- Add one read-only operation in Market Intelligence, and one MCP tool, `check_trade_idea`.
- It takes the market, the direction, the order type, the entry price for a limit order, the stop loss and one to five
  target prices.
- **Entry used.** For a limit order, its own price. For a market order, the current price: the ask to buy, the bid to
  sell, as the plan does. Return its source and its age. Without a current price, use the close of the last finished
  candle and say so.
- **Limit order.** Return its distance from the current price, and say if the price has already passed it.
- **Stop loss.** Return its distance from the entry in price, in percent, and in ATR for each timeframe. Return the levels
  between the entry and the stop, and the nearest level just beyond the stop.
- **Targets.** For each one, return its distance in price and in ATR for each timeframe, its gain/risk ratio, and the levels
  between the entry and this target.
- **Spread.** When the bid and the ask are known, return the spread and its share of the stop distance.
- **Trend.** Return the trend of each timeframe, and say if the direction of the idea goes with it or against it.
- Say what is old or missing, for each timeframe, as `read_market` does.
- Refuse a stop or a target on the wrong side of the entry, with a sentence the trader can act on.

## Out of Scope

- A verdict, a score, a color, or a minimum such as "a ratio of 2 is required".
- Proposing another stop or target. Trading OS returns facts, and the trader discusses them with Claude.
- The probability of reaching the stop or a target. This is quantitative research, which the V1 definition places in V2.
- The quantity, the money at risk and the limits of the account. The creation of the plan already calculates them.
- Commissions and overnight fees. The answer says that the ratio does not include them.
- Storing the check in the plan, blocking the creation of a plan, and any page of the site.

## Decision Included in This Story

Approving this Story also approves one new read for agents, under the same conditions as `read_market`: public market data
only, an authenticated agent, one exact entry in the allow-list, no new grant and no account data.

## Acceptance Criteria

- [ ] For EUR/USD CFD on cTrader, Claude checks an idea with one call, and nothing is created or stored.
- [x] The levels and the ATR are the same as those of `read_market` for the same candles.
- [x] Every level between the entry and a target is returned, also when `read_market` does not show it.
- [x] For the same entry price, the ratio of the first target is the one that the plan shows.
- [x] Buying and selling are both covered by tests, for a market order and for a limit order.
- [x] A stop or a target on the wrong side is refused with a clear sentence in French.
- [x] Without a current price, the answer says which price replaces it. It never presents it as current.
- [x] A timeframe without ATR gives no distance in ATR, and the rest of the answer is still returned.
- [x] Checking several ideas within the same 15-minute candle does not ask cTrader for the candles again.
- [x] An agent still cannot call the other analysis endpoints.

## Constraints

- One calculation of the levels and the ATR, shared with `read_market`. The MCP adapter only passes the result on (ADR-089).
- The tool tells Claude to present facts, and never to say that a trade is good because of them.
- No migration, configuration or Gateway route is expected.

## Relevant ADRs

`ADR-020`, `ADR-089`, `ADR-090`, `ADR-105`, `ADR-108`

## Repository Analysis

- **Reading.** `MarketReadingService` already gets the candles, the levels, the ATR and the price. It cuts the levels to five
  per side at the end. The full list must be shared inside the service, and the answer of `read_market` must not change.
- **Candles.** `MarketReadingCandles` keeps them until the next 15-minute close, so several checks cost no new request for
  candles. The current price can still be asked for at each check.
- **Entry price.** `AgentPlanPreparationService` uses the ask to buy and the bid to sell. `read_market` uses the middle of
  the two. The check must follow the plan, otherwise the two ratios would differ.
- **Ratio.** `TradePlanBuilder.buildManual` divides the distance of the first target by the distance of the stop, rounded to
  two decimals. The check uses the same rule for each target.
- **Price between the check and the plan.** For a market order, the price can move between the two calls. The ratio of the
  plan can then be slightly different. The plan remains the reference.
- **Refusals.** `STOP_LOSS_ON_WRONG_SIDE` and `TAKE_PROFIT_ON_WRONG_SIDE` have a French sentence in Trading Core. They need
  one in Market Intelligence too.
- **History covered.** The levels come from 60 candles per timeframe, about ten trading days for 4 hours. "No level in the
  way" means none in this period, and the answer must say so.

## Validation

- Tests of Market Intelligence and the MCP adapter, including the agent allow-list.
- After installation: check one EUR/USD idea with the market open, compare the levels with the cTrader chart, and compare the
  ratio with the one of the plan created from the same prices.

## Implementation Notes

- **Operation.** `GET /api/v1/intelligence/market-readings/{marketId}/trade-idea`, for the trader and for an authenticated
  agent.
- **Levels.** They are returned once per timeframe, with the numbers of the targets they are on the way to. A level exactly
  on the stop or on a target counts as before it.
- **Costs.** The answer lists the costs that are not included: commission and overnight fees.
- **Number of decimals.** The check does not verify the number of decimals of the prices. The creation of the plan does.
- **Not run yet.** No real cTrader price was read. The first acceptance criterion waits for the trial after installation.
