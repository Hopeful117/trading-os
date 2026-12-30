# Story 0293: The Chance That the Stop or the Target Is Touched in Four Hours

**Status:** Approved on 2026-12-30, developed, final check passed, waiting for the review and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Depends on:** Story 0291 (range of the next four hours)

## Goal

When the trader checks an idea, Trading OS adds the chance that each price is touched in the next four hours. For example: "your
stop at 10 pips is touched 46 times out of 100 in four hours, even when the idea is good". The trader sees if the stop is inside the
normal moves of the market, and if a target is too far.

## Study

Dukascopy BID prices from January to July 2026, one forecast per hour, with 42 days of history. Distances of 5, 10, 15, 20, 30 and
40 pips, up and down, about 3,450 hours for each market.

| Stated chance | Seen on EUR/USD | Seen on GBP/USD |
|---|---|---|
| 15 % | 15 % | 15 % |
| 35 % | 35 % | 35 % |
| 55 % | 55 % | 54 % |
| 75 % | 75 % | 75 % |
| 84 % | 81 % | 84 % |

The gain (Brier score) over the past frequency of the same distance at the same hour is real but small: 4.0 % [2.4 ; 6.2] on EUR/USD
and 2.7 % [1.7 ; 3.9] on GBP/USD. The main value is a right number for any price. It is not an advantage to win.

## Scope

- `check_trade_idea` gives the chance of the stop and of each target. For a limit order it gives the chance of the entry only, because
  the time of the entry is not known.
- Each hourly forecast of Story 0291 also keeps the chances of 0.5, 1 and 1.5 ATR, up and down. They are compared with what happened.
- Without a forecast, the idea is checked as before, and the answer gives the reason.

## Out of Scope

- The direction. The chance is the same up and down. Story 0291 found no advantage in the trend.
- Which of the stop or the target is touched first.
- Announcements and commissions. No order, plan, position size or risk rule changes.

## Acceptance Criteria

- [x] **Final check, once, on October to December 2026, EUR/USD and GBP/USD.** Written before these prices were opened. With the code of
      this Story, on each market: the gain over the usual frequency of the same distance and hour is positive, and for stated chances
      from 20 to 80 %, in groups of 10, the difference with what happened is at most 5 points. If not, the tool is not delivered.
- [x] A farther price never has a greater chance than a nearer one.
- [x] The same candles always give the same chances, and no later candle is used.
- [x] A missing forecast never stops the check of an idea.
- [x] The recorded chances never change. Only the result is added.
- [ ] After two weeks, the trader reads the verified results of the watched markets.

## Implementation Notes

- **Method.** The past four-hour moves, up and down together, are divided by the range that the model of Story 0291 gives for their
  time. The chance is the share of these moves that go at least as far as the asked distance, for the range expected now.
- **Spread.** A purchase is closed at the bid and a sale at the ask, so the distances start from that price. The past candles are BID.
- **Time.** The forecast starts at the last full hour, and the distance starts at the current price. Late in the hour, a little more
  than three hours remain in the stated period. The answer gives its start and its end.
- **Limits of the numbers.** A chance is between 1 and 99: a few hundred past moves cannot prove that something never happens.
- **The code on the prices of the study.** Gain of 3.8 % on EUR/USD and 2.3 % on GBP/USD, and at most 2.3 points between the stated and
  the seen chances from 20 to 80 %. These prices were already known, so this only shows that the code does what the study did.
- **Final check.** It ran once, on 2026-12-30, with the one of Story 0291 and the same cTrader prices, from October to December 2026.
  Gain of 1.8 % on EUR/USD and 1.3 % on GBP/USD. From 20 to 80 %, the largest difference between the stated and the seen chance is
  1.9 points on EUR/USD and 1.4 points on GBP/USD, for 5 points allowed. Both markets pass. The gain is small: the value of the tool is a
  right number for any price, not an advantage to win.
- **ADR-113.** Its first version said that no V1 tool shows a forecast. This Story adds one to `check_trade_idea`, so the first point
  of the decision changes with it, and is accepted with the merge.
- **Migration.** `V37__touch_forecasts.sql`.

## Limits

Ten months and two linked markets. Gold, indices and the other pairs were not measured: only their verified results can say if it works.

## Relevant ADRs

`ADR-089`, `ADR-097`, `ADR-113`
