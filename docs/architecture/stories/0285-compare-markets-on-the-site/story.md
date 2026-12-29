# Story 0285: Compare the Markets on the Site

**Status:** Approved on 2026-12-29, developed, waiting for the review of the pull request and the real trial
**Primary module:** `trading-os-web`
**Baseline:** `main` at `e35ef5af`, the merge of PR 363 (Story 0284)

## Goal

The trader opens one page and sees which markets deserve a look, why, and which ones move together. From there, one click
opens the reading of a market.

## Context

Stories 0276 and 0281 compare up to ten markets, but only in Claude. Story 0284 shows one market or one position on the site,
when the trader already knows which one to open. This page comes just before: it helps to choose.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The page of the markets is a catalogue.** It shows names, providers and states. Nothing tells what happens on a market.
2. **The trader opens the markets one by one** to find a situation, or asks Claude.
3. **Linked markets are not visible.** Two ideas on markets that move together can be the same bet, and no page says it.

## Scope

A new page "Comparer les marchés", in the menu and with a link from the page of the markets:

- **Choice of the markets.** Two to ten markets. The first time, the cTrader markets are chosen. The browser keeps the choice.
- **À regarder.** The markets with a situation: pullback in a trend, trends in the same direction, price near a level or near
  the high or low of the previous day or week, break of structure. Each has its timeframes, its level and its distance in ATR.
- **Rien de particulier.** The other markets, with their trends.
- **Warnings of each market:** move already extended, unusual ATR, usual day already covered, timeframes that disagree, old or
  missing data.
- **Marchés non lus**, with the reason.
- **Devises.** The strongest and the weakest currencies for each period, and why the ranking is absent when it is.
- **Marchés liés.** The pairs that move together or in opposite directions, and the pairs that could not be calculated.
- A click on a market opens its page, with the reading of Story 0284.

## Out of Scope

- What happened while the trader was away (`market-watch`). It needs its own place, and can follow.
- A score, a ranking of the markets, an advice, an alert, or a button that prepares an order.
- A choice of markets kept in Trading OS and shared between several devices.
- The check of an idea, and the overlap with the open positions.

## Decisions Included in This Story

- **Same facts, same calculation.** The page uses the two reads that Claude uses, `market-comparison` and `market-links`.
- **No ranking.** Inside each group, the markets keep the order of the choice, as in Claude. The page says that nobody
  measured whether these situations come before a gain.
- **The trader starts the reading with a button.** Ten markets can take up to 25 seconds and use the request limit of cTrader.
  Opening the page or changing the choice starts nothing.
- **One reading after the other.** The links are read after the comparison, to respect the same limit. A failure of one keeps
  the other.

## Acceptance Criteria

- [ ] The trader chooses two to ten markets. Outside these limits, the button is off and the page says why.
- [ ] The choice is still there after a reload. A market that no longer exists is removed from it.
- [ ] The page starts no reading alone, and a second click during a reading starts nothing.
- [ ] Each situation and each warning has a French sentence, with its timeframes, and its level when there is one.
- [ ] A market that was not read is named with its reason, and never appears as a market without a situation.
- [ ] The currencies show each period, and a missing ranking gives its reason.
- [ ] The links say "ensemble" or "en sens opposé", and a pair that was not calculated is never shown as not linked.
- [ ] A failed reading shows its reason, and the other part of the page keeps working.
- [ ] The page is readable on a phone and on a computer, in the current style of the site.
- [ ] With real prices, the page gives the same facts as Claude for the same markets.
- [ ] The duration with ten markets is measured and written in this Story.

## Constraints

- Observables and the async pipe, with explicit loading and error states.
- Nothing is calculated in the browser apart from the display of numbers and dates.
- No change to a service, to the reads used by Claude, or to the risk rules. No migration and no setting.

## Relevant ADRs

`ADR-089`, `ADR-105`, `ADR-108`

## Repository Analysis

- **Reads.** `GET /api/v1/intelligence/market-comparison` and `/market-links` accept the trader, and the Gateway routes them.
  Both take the identifiers of the markets and accept ten at most.
- **Time.** Both stop after 25 seconds and list the markets left out, so the page always gets an answer to show.
- **Markets.** `MarketService.findAll` gives the catalogue. Only the markets with a resolved identity can be read.
- **Site.** The words, the numbers and the "read again" mechanism of Story 0284 are reused. The page
  has its own address, `/market-comparison`, so that the menu marks only one entry.

## Validation

- Tests of the site and production build.
- Screenshots on a computer and on a phone, with test data.
- After installation: the ten markets, compared with Claude, and the duration.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 12 | Compare the markets and see their links on the site | This Story |
| 13 | See on the site what the watch noticed while the trader was away | After this Story |
| 11 | Tell what changed on a position while the trader was away | To write |
| 5 | Plans on indices | After Part B of Story 0279 |
