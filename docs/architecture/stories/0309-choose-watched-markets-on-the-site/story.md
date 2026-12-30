# Story 0309: Choose the Watched Markets on the Site

**Status:** Approved on 2026-12-30, developed, waits for the review and the installation
**Primary modules:** `market-intelligence`, `trading-os-web`
**Baseline:** `main` at `247475fb`, the merge of PR 394 (Story 0304)

## Goal

The trader adds or removes a watched market on the site. The change works at once, without a file to edit and without a restart.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **The list is a setting.** `MARKET_WATCH_MARKETS` is read when Market Intelligence starts. Following GBP/USD means editing
   `.env` and restarting the service.
2. **A restart has a cost.** The trader waits for a moment without an open position, and the watch has a hole.
3. **The list drives three things:** the watch, the hourly forecasts and the ideas of Market Intelligence.
4. **The site does not show the list.** A wrong name is only visible as a reading problem in Claude.

## Scope

- **A page "Marchés suivis"** in the menu, under "Markets". It shows each watched market, its last full reading and its last
  problem.
- **Add and remove.** Search a cTrader market already known by Trading OS, then one click. One click removes a market.
- **Effect at once.** A new market is read right after the click. Forecasts and ideas use the new list at their next hour.
- **The list is kept in the database.** At the first start, it is copied once from `MARKET_WATCH_MARKETS`. After that, only the
  site changes it, and an empty list means that the watch is off. While the setting is empty and nothing was chosen on the
  site, no list exists yet, so the setting can still give the first one.

## Out of Scope

- A market that Trading OS does not know yet: Story 0310.
- New rules for ideas. They still cover EUR/USD and GBP/USD only, and the page says so.
- What the watch noticed (Story 0286), messages, and the time between two readings, which stays a setting.
- Any plan, order or risk rule.

## Acceptance Criteria

- [x] After the update, the watched markets are the same as before, without any action.
- [x] A market added on the site is read without a restart, and appears in `read_market_watch`.
- [x] A removed market is not read any more. Its history stays for the usual 30 days.
- [x] A market added again shows the time in between as a period without a reading.
- [x] After a restart, the list of the site is kept, even when it is empty or when the setting is different.
- [x] An eleventh market is refused, with the reason. The same market twice changes nothing.
- [x] An agent can read the list but cannot change it: the request is refused.
- [x] The page is readable on a phone and on a computer, and shows loading and errors.

Checked with automated tests and, for the page, in a browser with test data. Not checked yet on the real installation.

## Decisions Included in This Story

- **ADR-118** replaces "in the settings" in point 5 of ADR-110. Agents still cannot change the watch.
- **Ten markets at most,** as today, because of the request limit of cTrader.
- **One list for the whole installation,** as today. Every signed-in user sees and changes the same one.

## Repository Analysis

- `MarketWatchService`, `MarketWatchQuery`, `RangeForecastRecorder` and `IdeaProducer` ask `MarketWatchProperties` for the list
  at each turn. They will ask the stored list instead, so no timer has to be restarted.
- The timers already run when the watch is off, and do nothing. Going from an empty list to a first market therefore works.
- The Gateway already routes `/api/v1/intelligence/**`. `MiAgentAccessPolicyFilter` refuses every write that is not listed.
- The search of "Comparer les marchés" can be reused.
- One new migration in Market Intelligence.

## Implementation Notes

- `GET`, `PUT /{marketId}` and `DELETE ?symbol=` on `/api/v1/intelligence/market-watch/markets`, for the trader only. An agent
  reads the watch with `read_market_watch`, as before.
- The watch finds a market by its name, as before, so a spot market is refused when a CFD has the same name.
- A market added during a reading is read when that reading ends.
- Migration `V40` of Market Intelligence (`V39` belongs to Story 0311).

## Validation

- Tests of Market Intelligence and of the site, production build, and a check of the page in a browser with test data.
- After the installation: add a market, see its first reading, remove it.

## Relevant ADRs

`ADR-089`, `ADR-090`, `ADR-110`, `ADR-115`, `ADR-118`
