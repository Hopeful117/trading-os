# Story 0314: Measure What Price Does After Each Situation

**Status:** Developed and run once. Approved by the human engineer on 2026-12-30, with this protocol, before any result was known
**Module:** `market-intelligence` (test sources only), `research/ml`
**Relevant ADRs:** ADR-113. No new ADR. No change to the application

## Goal

For each of the five situations of the comparison of markets, know what follows it, or say that no effect is seen.

## Data

- EUR/USD and GBP/USD, cTrader candles from April 2020 to June 2026: one hour, four hours and one day.
- Nothing after June 2026: ADR-097 keeps the end of the year for ML-01. Other pairs stay unopened.

## Method, Fixed in Advance

- **Same code.** `SituationReplayTest` reads each past hour with the services of the live comparison, with only the candles
  finished at that time. The price is the close of the last hour. The 15-minute candles are not replayed: a test verifies that
  the situations do not depend on them.
- **An event** is the first hour with a situation after an hour without it.
- **Three measures, after 4 and 24 candles of one hour:**
  1. Amplitude: the range from the highest to the lowest price, in ATR of one hour, against the usual one.
  2. Direction: the change of the close, in ATR, in the sense of the situation. For a level, towards it is positive.
  3. First side touched at 1 ATR: 1 for the sense of the situation, 0 for the other side or both in one candle, 0.5 for neither.
- **Compared** with hours without the situation: same pair, year, hour in New York and volatility class (five, from the 480 hours
  before). A cell with fewer than 20 such hours is left out.
- The events of one week count together.

## Questions and Threshold

30 questions (5 situations, 2 horizons, 3 measures), both pairs together, corrected with Holm for 30 attempts. An effect is kept
only if all hold: corrected chance below 5 %; same sign on both pairs; at least 10 % for amplitude, 0.1 ATR for direction or
5 points for the first side; at least 100 events on 26 weeks. Cuts by pair are descriptive. No question is added afterwards.

## What Each Result Starts

An effect on amplitude is a candidate for the forecast, an effect on direction is a candidate rule for the test bench. Both must
be confirmed once on new pairs. Without an effect, the situation stays a description.

## Also in This Story

Add to `research/ml/plans/journal.jsonl` the check of 2020 and the measure of the former opportunities.

## Validation

Tests of the replay and of the calculations, then one run. The report gives the 30 answers.
