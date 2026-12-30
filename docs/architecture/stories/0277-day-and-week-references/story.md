# Story 0277: Use the Day and the Week as References

**Status:** Approved and merged on 2026-12-29 (PR 355), waiting for the installation and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `c3530a7f`, the merge of PR 354 (Story 0276)

## Goal

The three tools for Claude also know the high and the low of the previous day and week, and how much the market has already
moved today compared with a usual day. The trader sees if a target asks for more than what the day usually gives.

## Context

This is increment 3 of the list in Story 0276. It comes before increment 2, more cTrader markets, because that one needs
the contracts of the real account. This Story does not.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The levels do not include the day and the week.** They come from the highs and lows confirmed on 60 candles of 4 hours,
   1 hour and 15 minutes. The high of yesterday is there only if one of these timeframes confirmed it.
2. **The ATR does not say what is left today.** It measures a usual candle, not a usual day. A target can look close in ATR
   when the market has already covered its usual daily range.

## Scope

- Read the daily candles of a market with one more request, and calculate:

| Fact | Rule |
|---|---|
| Previous day | High, low and close of the last finished daily candle |
| Current day | Open, high and low so far, including the current price |
| Previous week and current week | High and low of the daily candles of that week |
| Usual daily range | Average of high minus low, on the last 14 finished days |
| Range already used | Range of the current day, in percent of the usual daily range |

- **`read_market`:** return these facts, with the distance of each high and low from the price.
- **`check_trade_idea`:** add the highs and lows of the previous day and week to the levels before the stop and the targets.
  For each target, say what range the day would have if the price reached it, in percent of the usual range.
- **`compare_markets`:** add one situation, the price near a high or a low of the previous day or week, with the same
  distance of 0.5 ATR of 1 hour. Add one warning, usual daily range already used, from 100%.
- Return the start time of the day used, so that the trader can compare it with the chart.
- Without daily candles, the three tools still work as today, and say that the day and the week are missing.

## Out of Scope

- Predicting the range of the day, or the probability of reaching a level. This is quantitative research, planned for V2.
- Months, sessions (Asia, London, New York), pivots, volume and opening gaps.
- Changing the trend rules, the scan, the strategies or the risk day of an account.
- Any page of the site.

## Decision Included in This Story

- **The day is the one of the provider's daily candle.** It is the day that the trader sees on the cTrader chart. It is not
  the risk day of the account, which has its own reset time.
- **The two new rules** (0.5 ATR and 100%) sort what to look at. They are not measured on past results, and the answer
  says so.
- No new right for agents. The three existing reads return more public market data.

## Acceptance Criteria

- [ ] For EUR/USD CFD on cTrader, the previous day and week match the daily chart of cTrader.
- [x] On a Monday, the previous day is the last trading day, and the previous week is the week before.
- [x] A daily candle that starts on Sunday evening belongs to the week that begins.
- [x] The current day and week include the current price when it goes beyond the last candle.
- [x] With fewer than 14 finished days, the usual range is missing, and it is never estimated.
- [x] A high or a low of the day or the week is in the way of a target only when it is between the entry and the target.
- [x] Without daily candles, the rest of the three answers does not change, and the missing part is named.
- [x] The daily candles follow the same reuse as the others: no new request before the next 15-minute close.
- [x] The trend, the levels and the ATR of the existing answers do not change.

## Constraints

- One calculation in Market Intelligence, shared by the three tools (ADR-089).
- `compare_markets` keeps its limit of 25 seconds.
- No migration, configuration or Gateway route is expected.

## Relevant ADRs

`ADR-020`, `ADR-057`, `ADR-089`, `ADR-090`

## Repository Analysis

- **Daily candles.** Market Data already gives `ONE_DAY` for cTrader and Kraken, with the candle that is not finished yet.
  No change is expected in this service.
- **Weeks.** Market Data also has weekly candles for cTrader. The weeks are calculated from the daily candles instead, which
  avoids a second request.
- **Start of the day.** A cTrader answer on its forum gives 22:00 for the daily candles, without the time zone. The start can
  also move with daylight saving time. The code must therefore use the time of each candle, and never a fixed hour.
- **Cost.** A market needs four requests for candles instead of three. The daily request can take more time in
  `compare_markets`, so fewer markets may be read before the limit. The trial must measure it.
- **Engine.** The trend engine only knows its three timeframes. The daily facts are calculated beside it.

## Validation

- Tests of Market Intelligence and the MCP adapter: Monday, Friday evening, Sunday evening, daylight saving change, missing
  candles, and crypto, which trades on weekends.
- After installation: compare the values with the daily chart of cTrader for EUR/USD.

## Implementation Notes

- **Request.** Twenty daily candles for each market. They are kept with the other candles until the next 15-minute close.
- **Old data.** The daily part is old when the last day closed more than four days ago. A long weekend is not old.
- **Weeks.** A day belongs to the week of the middle of its candle. The previous week is returned only when an older day
  proves that it is whole.
- **Freshness.** The high and the low of the current day can be up to 15 minutes old. Only the current price is added.
- **Targets.** The share of a usual day is a fact about today. A target can also be reached on another day.
- **Comparison.** The new situation is `NEAR_DAY_OR_WEEK_LEVEL`, at 0.5 ATR of the 1-hour timeframe. The new warning is
  `USUAL_DAILY_RANGE_USED`, from 100% of a usual day.
- **Current day (corrected on 2026-12-30).** On the installation, cTrader returned only finished daily candles, so the
  current day was always missing. It is now calculated from the candles of 4 hours, 1 hour and 15 minutes that are already
  read. It stays missing when one of these timeframes failed or when the start of the day is not proved.
- **Not run yet.** No real cTrader price was read. The first acceptance criterion waits for the trial after installation.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 1 | Compare several markets | Story 0276 |
| 2 | Day and week references | This Story |
| 3 | More cTrader markets | The code can be prepared now. The names and contracts need the real account |
| 4 | Economic calendar in Claude | To write |
| 5 | Watch while the trader is away | To write |
| 6 | On the site | To write |
