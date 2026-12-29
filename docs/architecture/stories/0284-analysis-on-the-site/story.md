# Story 0284: Show the Analysis Tools on the Site

**Status:** Approved on 2026-12-29, developed, waiting for the review of the pull request and the real trial
**Primary modules:** `trading-os-web`, `trading-core`
**Baseline:** `main` at `98cae3f6`, the merge of PR 362 (Story 0283)

## Goal

The trader opens a market or a position in Trading OS and sees the same facts as Claude: the trend, the nearest levels, the
usual range of the day, and the coming announcements. No question to ask, and no other window.

## Context

Stories 0274 to 0283 can only be used in Claude. The trader chose to show them on the site next. The site is the screen that
stays open during a trade.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The page of a market shows prices only.** It has the ticker, the chart, the order book and the constraints, but no trend
   and no level. For a cTrader market, the order book and the recent trades are always empty.
2. **The page of a position gives raw distances.** The distances to the stop and to the target are in price only. Nothing tells
   whether they are small or large for this market, or which levels are on the way.
3. **The data already exists for a market.** The trader is allowed to read `market-readings` and `economic-calendar` through the
   Gateway, but no page of the site does.
4. **The follow-up of a position is only open to agents.** The trader has no read for it.

## Scope

**Page of a market**, a new section "Lecture du marché" under the chart:

- for each timeframe: the trend, its phase, the ATR, and the age of the data when they are old;
- the nearest levels above and below the price, with their distance in price and in ATR;
- the high and the low of the previous day and week, and how much of a usual daily range is already used;
- the announcements of the next 24 hours for the currencies of this market, and the currencies that no source covers.

**Page of a position**, a new section "Suivi de la position":

- the distance to the stop and to the target in ATR, and the ratio of what remains;
- the levels, and the highs and lows of the previous day and week, before the stop and before the target;
- the trend, with or against the position, and the coming announcements;
- a clear message for a missing stop, and for a stop or a target that the price has passed.

**Both pages:** a button to read again, the time of the reading, and one read in Trading Core that gives the follow-up of one
position to its owner.

## Out of Scope

- The comparison of several markets, the links between markets, the watch and the check of an idea. Each needs its own place
  on the site and can follow.
- Lines on the chart for the levels.
- A score, an advice, an alert, or a button that starts from these facts to prepare an order.
- A redesign or a translation of the existing sections.

## Decisions Included in This Story

- **Same facts, same calculation.** The site uses the reads that Claude uses. It calculates nothing itself.
- **The section loads apart.** A slow or failed reading never blocks the price, the chart or the closing of a position.
- **No automatic refresh.** One reading when the page opens, then with the button, to respect the request limit of cTrader.
- **French text** in the new sections, with short words and without internal codes.

## Acceptance Criteria

- [ ] The page of a market shows the trend, the levels and the day and week for each timeframe, as given by the read.
- [ ] Old, missing or unreadable data is named in French, and never shown as a value.
- [ ] The page of a position shows the distances in ATR, the ratio and the levels on the way, for a buy and for a sell.
- [ ] A missing stop, an unknown stop and a passed stop have three different messages.
- [ ] Without a complete calendar, the page never says that no announcement is due.
- [ ] A failed reading shows its reason and the button, and the rest of the page keeps working.
- [ ] The button reads again, and a second click during a reading starts nothing.
- [ ] The owner reads the follow-up of their position. Another user, and an unknown position, get a refusal.
- [ ] The sections are readable on a phone and on a computer, in the current style of the site.
- [ ] With a real price, the two sections give the same facts as Claude, and the levels are those of the cTrader chart.

## Constraints

- Observables and the async pipe, with explicit loading and error states.
- Nothing is calculated in the browser apart from the display of numbers and dates.
- No change to the reads used by Claude, to the risk rules, or to the closing of a position.
- No migration and no setting.

## Relevant ADRs

`ADR-089`, `ADR-105`, `ADR-108`

## Repository Analysis

- **Market.** `GET /api/v1/intelligence/market-readings/{marketId}` and `/economic-calendar` already accept the trader, and the
  Gateway already routes them.
- **Position.** `PositionFollowUpService` of Story 0283 compares positions with their markets. `PositionController` already
  finds a position with the check of its owner. A read `/api/v1/accounts/{id}/positions/{positionId}/follow-up` joins both,
  and the Gateway already routes this path.
- **Site.** `market-details` and `position-intelligence` receive the new sections. The messages of refusal already exist.

## Validation

- Tests of the site and of Trading Core, and the production build of the site.
- Screenshots of the two sections, on a computer and on a phone, with test data.
- After installation: one market and one demo position, compared with Claude and with the cTrader chart.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 7 | The reading of a market and the follow-up of a position on the site | This Story |
| 12 | Compare the markets and see their links on the site | After this Story |
| 11 | Tell what changed on a position while the trader was away | To write |
| 5 | Plans on indices | After Part B of Story 0279 |
