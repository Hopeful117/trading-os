# Story 0291: Forecast How Far the Price Can Move in the Next Four Hours

**Status:** Proposed on 2026-12-30, waiting for the approval of the human engineer
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `a2008e3e`

## Goal

The trader asks: "How far can EUR/USD move in the next four hours?" Trading OS gives a range with its chances, for example
"8 times out of 10, the high and the low stay within 24 pips of each other". It then checks each forecast against what
happened, and shows how often it was right.

## Context

The tools of Stories 0274 to 0287 describe the present. This Story is the first forecast. It belongs to V2, in the boundary of
the V1 Definition of Done (section 15): it adds no line to the V1 closure and changes none of its tools.

## Why This Forecast First

A study was made on 2026-12-30, before writing this Story. Its method and results are in `forecastability-study.md`.

| Question | Answer on EUR/USD and GBP/USD |
|---|---|
| How far will the price move in 4 hours? | **Yes.** Better than the usual range of the hour, and the stated chances were right |
| How far in 24 hours? | Not proven. The gain over a simple rule is too uncertain |
| Up or down, from the trend? | **No.** A trade with the trend did not reach its target more often |
| Target before stop, in 24 hours? | The stated chances were close to reality, but hardly better than past frequencies |

The size of the move comes first because it is the only one with a measured result. It says nothing about the direction.

## Scope

- One read in Market Intelligence and one MCP tool, `forecast_range`: one market.
- **The forecast.** The distance between the high and the low of the next four hours, starting at the last finished 1-hour
  candle: the values not exceeded 1, 5, 8 and 9 times out of 10. In price, and as a multiple of the ATR of 1 hour.
- **The comparison.** The usual range for the same hour of the day, so that the trader sees if the next hours look calmer or
  more active than usual.
- **The method.** A linear regression on the logarithm of the range. Inputs: hour of the day, ATR of 14 hours, range of the
  last 24 hours, average range of the last 120 hours. Calculated again from the last 720 finished 1-hour candles of the market.
- **The record.** For the markets of the watch (Story 0280), one forecast each hour. After four hours, the real range is added.
- **The proof.** Each answer gives, for this market, the number of verified forecasts, how often the range stayed within each
  value, and whether the forecast beats the usual range of the hour. Under 100 verified forecasts, it says "not verified yet".
- **Refusals,** each with a sentence: not enough candles, old candles, or a market that closes within the four hours.

## Out of Scope

- The direction, a signal, a score, or an advice to buy, sell, or move a stop.
- The probability of reaching a target. It can be the next Story, if this one proves right in real use.
- Any effect on a plan, a quantity, a risk rule or an order.
- A trained neural network, a new service, or a new library.
- The site. A display on the market page can follow.
- The effect of announcements. The answer says that they are not included, and Claude can read the calendar beside it.

## Decisions Included in This Story

- **Trading OS now gives a forecast.** The accepted tools exclude probabilities. ADR-113, written with the code, will set the
  rule: a forecast is shown only with its verified results, and never enters a risk decision.
- **Java calculates, not Python.** The method is small and deterministic. The same candles give the same forecast.
- **720 candles.** This is the present limit of the cTrader reading, so nothing changes there. In the study, 90 days did slightly
  better than 42, and more than 90 days added nothing clear.
- **One new read for agents,** under the same conditions as `compare_markets`: public market data only.

## Acceptance Criteria

- [ ] The same candles always give the same forecast, and no candle after the start of the forecast is used.
- [ ] **Final check, once, on prices never used in the study: October to December 2026, EUR/USD and GBP/USD.** With the code of
      this Story, the forecast beats the usual range of the hour on both markets, and the value given for 8 times out of 10 is
      respected between 75 % and 85 % of the time. If not, the tool is not delivered, and the result is written.
- [ ] Each forecast is recorded before its result is known, and never changed. Only the real range is added.
- [ ] A forecast whose four hours have a missing candle is marked "not verifiable", and is not counted.
- [ ] Each refusal has a test. A forecast never covers a weekend.
- [ ] The answer says that it gives no direction, and that announcements are not included.
- [ ] No plan, order, risk rule or V1 tool changes.
- [ ] After two weeks on the real markets, the trader reads the verified results of each watched market.

## Constraints

- The calculations stay in Market Intelligence, and the MCP adapter only passes the result on (ADR-089).
- One migration in Market Intelligence. Ten markets add about 1,200 rows a week. They are kept for one year.
- The candles are asked for once per hour and per market, within the limits of cTrader.

## Relevant ADRs

`ADR-020`, `ADR-059`, `ADR-089`, `ADR-090`, `ADR-093`, `ADR-097`, `ADR-110`

## Repository Analysis

- **Candles.** `LiveOhlcEvidenceSource` already gives finished 1-hour candles. The limits are 720 in Market Data
  (`CTRADER_MARKET_DATA_MAX_TRENDBAR_ROWS`) and in Market Intelligence (`MAX_OHLC_LIMIT`). With weekends, a 720-hour window can
  return about 500 candles. The number really received must be measured first. If it is under 700, the code reads two windows.
- **Regular work.** `MarketWatchService` already reads the chosen markets at regular times. The hourly forecast can follow it.
- **Existing results.** `ObservedMarketOutcome` keeps the move after a date, not a forecast. The record of this Story is separate.
- **ML-01.** ADR-093 and ADR-097 cover another experiment, on market regimes, and keep its last period (after 2026-08-07) for its own
  final check. The study did not read August and September 2026, and the final check uses later prices.
- **Closing time.** The forecast must know that the market closes on Friday evening. The candles of the previous weeks show it,
  including after a change of hour.

## Validation

- Tests of Market Intelligence and of the MCP adapter, including the agent allow-list and the migration.
- The final check needs the 1-minute prices of October to December 2026, from the existing Dukascopy download tool.

## Next Increments

Each one gets its own Story and approval, and starts only if the previous one is verified.

| Order | Increment | Condition |
|---|---|---|
| 1 | Range of the next four hours (this Story) | |
| 2 | Chances of the target, the stop, or neither, in `check_trade_idea` | Must beat past frequencies on new prices |
| 3 | What followed each situation of `compare_markets` | Several years of prices, because each situation is rare |
| 4 | Effect of announcements on the range | A history of announcements |
