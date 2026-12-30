# Story 0292: Read the cTrader History Between Two Dates

**Status:** Source chosen by the human engineer on 2026-12-30, developed, waiting for the review and the real trial
**Primary modules:** `market-data`, `scripts`
**Baseline:** `main` at `a2008e3e`

## Goal

Get the past prices of the connected cTrader account for a chosen period, without a manual download from a website. The
forecasts are then checked on the prices of the broker that the trader uses.

## Problem

- The current price history always ends now, and gives about one month of 1-hour candles.
- The stored candles start in mid-October 2026, with a hole from 25 November to 14 December. They do not cover the final
  check of Story 0291.
- Dukascopy now asks for an anti-robot check, so its prices need a manual export.

## Scope

- `GET /api/v1/markets/{marketId}/ohlc/range` with `interval`, `fromInclusive` and `toExclusive`. It gives the closed candles
  that open in the period. One request covers at most 720 candle durations, which is 30 days of 1-hour candles.
- `scripts/export-price-history.py` reads a longer period in several requests, with a pause between them, and writes one new
  CSV file. It lists the holes of more than three hours.

## Out of Scope

- Storing this history in Trading OS, or filling the holes of the stored candles.
- A tool for the agent, a screen, and other providers. A provider that cannot read a period answers 501, as before.

## Acceptance Criteria

- [x] A period that is reversed, longer than 720 candles, or not finished is refused before cTrader is asked.
- [x] A candle that is still open at the end of the period is not given.
- [x] The script never replaces an existing file, and writes no file after an error.
- [ ] Real trial: the 1-hour candles of EUR/USD and GBP/USD from 1 July to 29 December 2026 are exported from the connected
      account, with no hole other than weekends and holidays. The depth of the history at the broker is not known yet.

## Constraints

- Read-only. No order, no write, and no change to the credentials or to the cTrader connection.
- The endpoint has the access rules of the existing `/ohlc` endpoint: public market data, reached through the Gateway or from
  the local machine. The agent has no access to it.

## Use for the Final Check of Story 0291

The success criterion of Story 0291 does not change. Only the source of its prices changes. Before the check, the cTrader
prices are compared with the Dukascopy prices of the study, from 1 July to 6 August 2026, a period that the study already used.
These limits are written before seeing the cTrader prices. For each market:

- the logarithms of the hourly ranges have a correlation of at least 0.95, and it is highest with no time shift;
- the average hourly range of cTrader is between 90 % and 110 % of the one of Dukascopy.

If a limit is not met, the check is not run on these prices, and the human engineer decides.

## Relevant ADRs

ADR-057 (historical evidence): these candles are read when asked and are not recorded as evidence known at the time.

## Validation

`MarketControllerTest`, and a run of the script against a local test server. The real trial needs the installed service.
