# Story 0291: Forecast How Far the Price Can Move in the Next Four Hours

**Status:** Approved on 2026-12-30, developed, final check passed, waiting for the review and the real trial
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
- **720 candles.** This is the present limit of the cTrader reading, so the number does not change. In the study, 90 days did slightly
  better than 42, and more than 90 days added nothing clear.
- **One new read for agents,** under the same conditions as `compare_markets`: public market data only.

## Acceptance Criteria

- [x] The same candles always give the same forecast, and no candle after the start of the forecast is used.
- [x] **Final check, once, on prices never used in the study: October to December 2026, EUR/USD and GBP/USD.** With the code of
      this Story, the forecast beats the usual range of the hour on both markets, and the value given for 8 times out of 10 is
      respected between 75 % and 85 % of the time. If not, the tool is not delivered, and the result is written.
- [x] Each forecast is recorded before its result is known, and never changed. Only the real range is added.
- [x] A forecast whose four hours have a missing candle is marked "not verifiable", and is not counted.
- [x] Each refusal has a test. A forecast never covers a weekend.
- [x] The answer says that it gives no direction, and that announcements are not included.
- [x] No plan, order, risk rule or V1 tool changes.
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

## Implementation Notes

- **Read.** `GET /api/v1/intelligence/range-forecasts/{marketId}`, for the trader and for an authenticated agent.
- **Reading of the candles.** With the weekends, 720 hours of calendar gave about 500 candles. Market Data now looks up to twice as
  far when a request does not receive its number of candles. The most candles in one answer stays 720.
- **Closing time.** A forecast is refused from four hours before Friday 17:00 in New York, and when the market was closed at the same
  time in both previous weeks, for example during a daily pause. A holiday is not known in advance: the forecast is given, then marked
  "not verifiable".
- **Record.** Three minutes after each hour, for the markets of `MARKET_WATCH_MARKETS`. A missed hour is not made up for. A market that
  is not watched has a forecast without results.
- **Other markets.** The method was measured on EUR/USD and GBP/USD only. On the others, only the verified results can say if it works.
- **The code on the prices of the study.** January to July 2026, with 720 candles: gain of 10.7 % [5.0 ; 17.1] on EUR/USD and 7.6 %
  [3.6 ; 11.8] on GBP/USD, and "8 times out of 10" respected 79 % and 80 % of the time. These prices were already known, so this only
  shows that the code does what the study did.
- **Final check.** `RangeForecastFinalCheckTest` ran once, on 2026-12-30, on cTrader candles of one hour from 1 October to 29 December
  2026. July to September only feed the first forecasts, and no result is calculated on them.

  | | EUR/USD | GBP/USD | Needed |
  |---|---|---|---|
  | Gain over the usual range | 5.7 % [1.2 ; 11.1] | 2.0 % [-1.5 ; 5.1] | above 0 |
  | "8 times out of 10" respected | 78.6 % | 78.1 % | 75 to 85 % |
  | Forecasts | 1,456 | 1,456 | |

  Both markets pass. The gain is smaller than in the study, and on GBP/USD it can still be luck. The stated chances are the solid part.
- **Another source than planned.** The study used Dukascopy, and the check used cTrader, the source of the real tool. Before the check, the
  two were compared from 1 July to 6 August 2026, with limits written before: correlation of the hourly ranges of 0.974 on EUR/USD and
  0.978 on GBP/USD (0.95 needed), highest without any time shift, and average ranges of 99.4 % and 100.3 % (90 to 110 % needed).

## Next Increments

Each one gets its own Story and approval, and starts only if the previous one is verified.

| Order | Increment | Condition |
|---|---|---|
| 1 | Range of the next four hours (this Story) | |
| 2 | Chances of the target, the stop, or neither, in `check_trade_idea` | Must beat past frequencies on new prices |
| 3 | What followed each situation of `compare_markets` | Several years of prices, because each situation is rare |
| 4 | Effect of announcements on the range | A history of announcements |
