# Story 0320: Widen the Forecast When an Economic Announcement Falls in Its Four Hours

**Status:** Scope, protocol and thresholds approved by the human engineer on 2026-12-31, before any result was known
**Modules:** `research/ml`, `market-intelligence`; the display (`mcp-adapter`, `trading-os-web`) only if the check passes
**Relevant ADRs:** ADR-113 (amended by this Story), ADR-097 (unchanged)
**Depends on:** Story 0319

## Goal

With an announcement inside the four hours, the value "8 times out of 10" of `RANGE_4H_V1` is respected only 26 % to 32 %
of the time (Story 0317). `RANGE_4H_V2` gives wider values for these windows, and is shown only if it passes on new prices.

## Method, Fixed in Advance

- Markets: EUR/USD and GBP/USD. The six categories of Story 0319.
- Without an announcement, on another market or with an unreadable calendar: V1, unchanged.
- For a category c and a level n (10, 50, 80, 90): q(c,n) = the quantile n of "real range / V1 median" over the windows of
  April 2020 to June 2026 that contain a release of c, both pairs together. The quantile is interpolated as in
  `RangeForecastCalculator`.
- V2(n) = the larger of V1(n) and V1 median x q(c,n). With several categories, the largest value at each level.
- The table q is calculated once, versioned with the fingerprint of its prices, and never calculated again.

## Steps

1. **Table.** A script in `research/ml`, from the V1 replay of Story 0317.
2. **Quick filter, January 2016 to March 2020, once.** Official release times of this period and 15-minute candles (cTrader,
   else Dukascopy). Thresholds 1, 3 and 4 below. A failure stops the Story. A success proves nothing.
3. **Calculation not shown:** V2 is calculated and recorded beside V1, before the result is known.
4. **Check, once.**
5. **Display,** only if the check passes, in the same Story.

**Change of source, approved by the human engineer on 2026-12-31, before any price of 2016 to 2020 was read.** cTrader has
no candle of one hour or 15 minutes before April 2020, and Dukascopy refused the download (HTTP 403). Step 2 uses the
public candles of one hour of FXCM (bid, UTC, `github.com/fxcm/MarketData`, for personal use). The V1 replay only needs
hours. Before the filter, FXCM is compared once with cTrader on the year 2021, with the limits of Story 0291, on each pair:

- correlation of the hourly ranges of at least 0.95;
- the highest correlation without any time shift;
- average range between 90 % and 110 % of the cTrader one.

If a pair fails, the filter is not run.

## Result of the Quick Filter

Run once on 2026-12-31. **Passed**, which proves nothing: it only says that the Story continues.

The comparison of FXCM with cTrader on 2021 passed first: correlation of 0.997 (EUR/USD) and 0.991 (GBP/USD), highest without
any shift, average range 102 % on both.

Windows with a release, January 2016 to March 2020 (1,533):

| | Result | Needed |
|---|---|---|
| Lower pinball loss than V1 | 30 % | at least 5 % |
| EUR/USD and GBP/USD | 42 % and 19 % | positive |
| "8 times out of 10" with V2 | 81 % (V1: 40 %) | 72 % to 88 % |

The values for 10 and 50 were respected 17 % and 59 % of the time: V2 is a little low in the middle of these years
(description only). The weeks of 1 January 2019 and 2020 have no file at FXCM.

## New Prices

- Start: the later of 1 January 2027 and the day the table is merged.
- End: the day 60 distinct announcement dates are reached (a date counts once for both pairs).
- Official calculation: a replay of the Java code on the cTrader candles of the whole period, with the frozen table and the
  official release times. A machine that was off loses no window.
- No intermediate score is calculated or read.

## Thresholds (all needed, on the windows with a release)

1. Pinball loss of the four values, both pairs, at least 5 % lower than V1.
2. 95 % interval of the gain above zero, one week counting as one.
3. Gain positive on EUR/USD and on GBP/USD.
4. "8 times out of 10" respected 72 % to 88 % of the time, both pairs together.
5. The live calendar recognised at least 95 % of the official releases, measured with the records that are not shown.

The values for 10, 50 and 90 and the figures by category are descriptions. On a failure, nothing is delivered, the result is
written, the warning of Story 0319 stays, and these prices are no longer proof for a variant.

## Hidden Calculation

For each forecast that the recorder keeps with a release on EUR/USD or GBP/USD, Java also writes the four V2 values
(`widened_10` to `widened_90`, migration V43). No answer and no page reads them, and no score is calculated. The records are
kept for two years instead of one, so that the check still has its first month.

## Out of Scope

The chances of `check_trade_idea` (they still ignore announcements), the direction, other markets, risk, plans, orders.

## Acceptance Criteria

- [x] The table is calculated once, committed with the fingerprint of its prices, and uses no price after June 2026.
- [x] The quick filter is run once and its result is written, also if negative.
- [x] Java gives V2 only for a window with a release of EUR/USD or GBP/USD, and records it before the result is known.
- [x] No answer and no page shows a V2 value before the check passes. No V1 value changes.
- [ ] The check is run once, at 60 announcement dates.

## Validation

Tests of `research/ml` and of Market Intelligence (including the migration).
