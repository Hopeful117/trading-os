# Story 0317: Measure What Surrounds Economic Announcements

**Status:** Developed and run once. Scope approved by the human engineer on 2026-12-31; the protocol was written before any result
was known. Results in [report.md](report.md)
**Modules:** `research/ml`, `market-intelligence` (test sources only)
**Relevant ADRs:** ADR-097, ADR-113. No new ADR. No change to the application

## Goal

Know what the time of an economic announcement tells about the market, and whether it improves the forecast of the next
four hours (Story 0291). "No" is a valid answer.

## Data

- EUR/USD and GBP/USD, cTrader candles of 15 minutes, April 2020 to June 2026. Hours are built from them.
- Nothing after June 2026 (ADR-097, and the final checks of Stories 0291 and 0293).
- The real time of each past release, from an official publisher, with the source of each line. No forecast or consensus.

| Category | Markets | Publisher |
|---|---|---|
| US inflation (CPI) | both | BLS, dates read from ALFRED (St. Louis Fed) |
| US employment situation | both | BLS, dates read from ALFRED |
| Federal Reserve decision | both | Federal Reserve |
| ECB decision | EUR/USD | ECB |
| Bank of England decision | GBP/USD | Bank of England |
| UK inflation (CPI) | GBP/USD | Office for National Statistics |

Unscheduled decisions are left out: nobody could know their time in advance.

## Questions 1 to 4: around a release

For a release at time T:

1. **Before:** the range from T-4h to T.
2. **After, 1 hour:** the range from T to T+1h.
3. **After, 4 hours:** the range from T to T+4h.
4. **Direction:** the change from T+15min to T+4h, in the sense of the first 15 minutes, in ATR of one hour.

Ranges are compared as in Story 0314 with ordinary times: same pair, year, time of day in New York and volatility class
(five classes, from the 24 hours ending 4 hours before, ranked among the 20 previous trading days). An ordinary time has
no listed release within 4 hours. A cell with fewer than 20 ordinary times is left out. The events of one week count
together.

4 questions for 6 categories: 24 questions, corrected with Holm.

- **Development, April 2020 to December 2024.** An effect is kept if the corrected chance is below 5 %, the sign is the same
  on each market of the category, the size is at least 10 % for a range or 0.10 ATR for the direction, and there are at
  least 30 events on 26 weeks (one release on one pair is one event).
- **Confirmation, January 2025 to June 2026, once.** A kept effect is confirmed if it has the same sign, at least the same
  minimum size and at least 15 events. These prices already served other questions, so this is weaker than new data.
- **Limit.** With about 55 events, a range effect under about 15 to 20 % will often not be seen.

- **Change made before any price was compared.** The first text asked for 40 events. Counting the release list showed that
  the ECB (38 releases) and the Bank of England (35) could then never be answered in development: the minimum is now 30.
- **Left out.** The Bank of England decisions of May, August and November 2020 were published at another hour than usual,
  which could not be confirmed from a page of the Bank.

## Question 5, the main one: does it improve the forecast?

The Java code of Story 0291 replays each past hour from the 720 candles before it. A forecast whose 4 hours contain a
release is then multiplied by a factor of its category: how much larger the real range was, against the middle forecast,
in the **earlier** windows of this category, divided by the same figure for the earlier windows without a release. With
fewer than 12 earlier releases, the factor is 1. With several categories, the largest factor applies.

The measure is the pinball loss of the four values (10, 50, 80, 90 %) on the windows with a release, both pairs together.
The information is **useful** only if, in development and again in confirmation:

- the loss falls by at least 5 %;
- the 95 % interval of the gain, one week counting as one, is above zero in development;
- the gain is positive on both pairs;
- the adjusted value for 8 times out of 10 is respected 75 % to 85 % of the time.

## Fixed in Advance

No question, category, threshold or period is added or moved after the run. Cuts by pair, the weekday of the ordinary
times and the decay hour by hour are descriptions only. The run is added to `research/ml/plans/journal.jsonl`.

## Out of Scope

Surprise against consensus, a trading rule, and any change to the forecast, the risk, the plans, the orders or the site.

## Acceptance Criteria

- [x] Each release time has its official source, and the counts per year are checked against the usual rhythm.
- [x] No forecast, factor or ordinary comparison of question 5 uses a price or release of the future.
- [x] Tests of the replay and of the calculations pass.
- [x] One run, and a report with every answer, also the negative ones.

## Validation

`research/ml` tests and the targeted replay test of `market-intelligence`.
