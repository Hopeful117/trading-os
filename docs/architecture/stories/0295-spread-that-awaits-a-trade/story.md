# Story 0295: The Spread That Awaits a Trade

**Status:** Approved on 2026-12-30, developed, waiting for the review and for the installation
**Modules:** `market-data`, `market-intelligence`, `mcp-adapter`, and `research/ml` offline
**Relevant ADRs:** ADR-038 and ADR-101 (the human decides). No new ADR is expected

## Goal

Before a trade, know the usual spread of each hour that the trade can cross, and not only the spread of the moment.

## Problem

On 2026-12-30, the prices received from cTrader showed this average spread, in pips:

| Paris time | EUR/USD | GBP/USD |
|---|---|---|
| 8:00 to 12:50 | 0.1 | 0.4 |
| 22:00 | 0.32 | 0.87 |
| 23:00 | 3.0 (max 4.3) | 16.6 (max 21.4) |
| 0:00 | 0.36 (max 3.8) | 1.3 (max 14.9) |

This is one night, during the holidays. A stop can be reached by the spread alone. `check_trade_idea` compares the stop
with the spread of the moment only, and the test bench uses one fixed cost for every hour.

## Scope

1. **Usual spread by hour.** From the cTrader prices already stored, for each market and each hour of the day in New York: the typical
   spread, the usual maximum of a day, the largest one seen, and the number of days measured.
2. **Trade check.** `check_trade_idea` shows the widest hour of the next 24 hours, its time, and its usual maximum in percent of the stop
   distance. It warns when this is 50 % or more. Claude tells Ludo in simple words.
3. **Test bench.** An export of the spread by hour, which replaces the fixed spread in the simulation. The commission stays separate.

## Out of Scope

- Blocking a trade, moving a stop or closing a position.
- The dashboard page, news events, and a forecast of the spread.
- Old spreads: the candles do not contain them. The bench applies the measured spread to older years, and says so.

## Data Available on 2026-12-30

Prices are recorded only while Trading OS follows a market. EUR/USD has about 5 or 6 useful days (11 to 13 November, 28 to 30 December), and
GBP/USD 2 days and one night. About 150,000 prices arrive on a full day for one market. The first numbers will therefore be marked "few days
measured". They improve for each night when Trading OS keeps running.

## Rules Fixed in Advance

- New York time is used, so that the daily pause stays at the same hour in summer and in winter.
- Weekends are left out. A price counts for the time it stayed valid, so a busy minute does not weigh more than a calm one.
- A price counts for one minute at most, so a period without recording is not counted as a stable spread. An hour of a day counts only if
  at least 30 of its minutes have a price.
- With fewer than 5 days for an hour, the numbers are shown with "few days measured". Without any day, the check says that it is unknown.
- The warning never changes the risk result or the approval of a trade.

## Acceptance Criteria

- [x] The same stored prices always give the same table.
- [x] A trade with a 15 pip stop on GBP/USD gets the warning if the usual maximum at the pause is 16 pips. With a 40 pip stop, it does not.
- [x] A missing or broken spread measure never prevents the rest of the check.
- [ ] Reading the spreads does not slow down the check: under one second on the real quantity of stored prices.
- [ ] The 42 rules are run again with the spread by hour, and the result is written, also when it is bad.

## Validation

Tests of the three services concerned and of `research/ml`, then a comparison of the table with the measurement above on the real
installation. Deployment waits for Ludo's agreement.

## Implementation Notes

- **Market Data.** Every 5 minutes, a job reads the finished hours that are not measured yet, 50 at most, and stores one row for each hour in
  `hourly_spreads` (migration V28). `GET /api/v1/markets/{marketId}/usual-spreads` reads these rows only, over the last 60 days.
- **Usual.** The middle value of the measured days, so that one bad night does not decide alone. The largest spread seen is given beside it.
- **Weekend.** From Friday 17:00 to the end of Sunday in New York is not measured. In the 24 hours ahead, Sunday from 17:00 is open.
- **Hours without a measure.** The check gives the number of open hours and of measured hours, because an unknown hour could be wider.
- **Test bench.** `--spreads <folder>` reads one saved answer for each market. The spread is paid when a purchase opens and when a sale
  closes. The stop of a sale is reached when the highest BID plus the usual maximum of the hour reaches it, which is the careful choice.
  `otherCostPips`, 0.9 pip, covers the commission and bad fills. An hour without a measure stops the run.
- **Branches.** Stories 0291 and 0293 change the same check. They will be merged with this one when their final check is done.
- **Speed.** On PostgreSQL 16 with 2 million invented prices, the check reads 60 days of hours in about 1 ms, and the job reads the prices of
  one hour in about 5 ms. The real installation is still to be measured.
