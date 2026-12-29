# Story 0270: Let a cTrader Opportunity Become a Plan

**Status:** Approved by the human engineer on 2026-12-29. Developed, waiting for the review
**Primary modules:** `market-intelligence`, `news-service`, `trading-os-web`
**Baseline:** `main` at `ab143d89`

## Goal

When the market is favourable, a cTrader Forex opportunity found from the site can become a plan. When it is not,
the refusal comes from the market and not from missing information.

## Context

A plan needs a thesis in the state `CANDIDATE`. §B of the V1 Definition of Done asks for one cTrader opportunity that
becomes a plan. The only recorded attempt, on 2026-11-13, ended in `NO_TRADE`.

## Problem

Found by reading the code. Points 1 and 2 each block every cTrader opportunity, whatever the market does.

1. **The site does not ask for the tradeability evidence.** A scan must carry the profile `FOREX_QUOTE_BASIC`
   (ADR-100). The site never sends it, so the server uses `UNSUPPORTED` and does not run the tradeability analysis.
   The thesis requires that analysis, so it becomes `NO_TRADE`. Only the MCP adapter sends the profile.
2. **The economic calendar is always unreadable for a scan.**
   - News Service looks for events by market identifier, but the calendar provider only gives currencies. The saved
     market list is always empty, so no event is ever returned.
   - The answer is dated at the time of the call, which is after the time of the scan. Market Intelligence rejects an
     empty answer dated after the scan. The thesis requires this evidence, so it becomes `NO_TRADE`.
   - For the same reason, an important event close in time is never seen.
3. **A quote can arrive just after the time of the scan.** The scan sets its time first, then asks for a fresh quote. A
   quote dated a few milliseconds later makes the tradeability analysis fail. This depends on chance.
4. **The calendar can be declared too old between two updates.** It is updated every 15 minutes and is declared too
   old after 15 minutes. The thesis then becomes `WATCH`.
5. **No test covers the whole path.** No test of the thesis composer reaches `CANDIDATE`.

A local test on 2026-12-29 confirmed point 2 with favourable trend and momentum. With the calendar as it is served
today, the result is `NO_TRADE`. With a readable calendar and no nearby event, it is `CANDIDATE`. That test was not kept.

## Scope

- The site requests `FOREX_QUOTE_BASIC` for a manual scan and for the investigation of a passive candidate. The server
  applies it market by market, only to a Forex CFD, using the market identity and not its name.
- The calendar context is found with the two currencies of the market.
- A calendar that was read recently and has no nearby event is accepted as "no known event". It is not presented as an
  absence of risk.
- The evidence of a live scan is evaluated at a time that is not before its collection. The time stays unique for the
  whole analysis and is saved.
- The maximum age of the calendar is longer than its update interval.
- The page of a blocked opportunity shows in plain French what blocks it, and separates "information missing" from
  "the market does not confirm".

## Out of Scope

- The rules of trend, momentum, structural invalidation and risk.
- A new strategy or its validation.
- Gold, indices and other markets that are not Forex.
- `STRICT_OBSERVED` analyses, which keep their exact time limits.
- Sending an order.

## Acceptance Criteria

- [x] A scan of a cTrader Forex market from the site runs the tradeability analysis.
- [x] The profile has no effect on a market that is not a Forex CFD, and does not replace `LEVEL_II_REQUIRED`.
- [x] An event in EUR or USD is found for EUR/USD, and a JPY event is not.
- [x] An important event within the existing window still blocks.
- [x] A calendar that is unavailable, incomplete or too old still prevents `CANDIDATE`.
- [x] A quote collected during the live scan is accepted. A quote that is too old is still refused.
- [x] A test goes from the scan to the plan with favourable evidence, and each missing required evidence blocks it.
- [x] A blocked opportunity shows its reason on the site.
- [ ] After installation, a scan on the real account no longer reports missing tradeability or calendar evidence while
      the calendar is up to date.

## Constraints

- Missing evidence is never replaced by an assumption.
- No threshold is lowered to obtain a plan.
- Provider details stay in their adapters.
- Story 0271 is delivered at the same time or before, because more opportunities may become plans.

## Relevant ADRs

- ADR-100, quote-based tradeability for Forex. This story applies it and does not change it.
- ADR-079, liquidity evidence.
- ADR-076, market thesis. ADR-065 and ADR-069, evidence time limits.

## Repository Analysis

- Site: `active-scan.model.ts`, `scan-panel.ts` and `passive-candidate-investigate-panel.ts` have no profile.
- Server: `CreateActiveScanCommand` uses `UNSUPPORTED` by default, and `ActiveAnalysisStrategy` then leaves out the
  tradeability analysis. `TradeabilityAnalysisCapability.execute` does not check that the market is a Forex CFD, while
  `analyze` does.
- Calendar: `XoomarEconomicCalendarSource` saves an empty market list, `NewsCatalogService.context` filters by market,
  and `NewsContextContextContributor` rejects an empty answer dated after the scan.
- Time: `ActiveScanCreationTransaction` sets the time of the scan before the quote is collected.
- Not checked: whether the calendar provider answers on the installed version, and whether it dates its answers. Without
  that date, the calendar stays incomplete.

## Validation

- Tests of the modified modules, production build of the site and `git diff --check`.
- After installation, one scan of EUR/USD with an open market. A plan also needs a favourable market, so it may take
  several scans on several days.

## Findings During Development

- **A sixth cause blocked cTrader.** Market Data returns the candle that is still forming. The analysis of the range
  then failed. A live scan now keeps only closed candles, and their age is counted from their close.
- **An important event just published was not seen** when the provider gave no publication time. The scheduled time now
  opens the existing 15-minute window.
- **The calendar covers American announcements only.** XOOMAR publishes releases from US agencies. It documents no
  currency, so the adapter gives USD only to an event from an agency it knows. Any other event without a currency makes
  the calendar incomplete.
- **Decision of the human engineer on 2026-12-29:** a plan stays possible on EUR/USD, and the site says that the
  announcements of the other currency must be checked by the trader. The missing coverage is saved with the thesis.
- **A pair with no covered currency, such as EUR/JPY, stays blocked.** The decision above does not cover this case, and
  nothing is known about the announcements of either currency.
- Not verified: the passive scans were not changed. The installed calendar was not read from here.

## Validation Results

- Market Intelligence: 1,173 tests passed. `CTraderScanToPlanTest` goes from the scan to the plan.
- News Service: all tests passed.
- Site: 739 of 740 tests passed, then the test that expected the old request was corrected and its file passed.
  Production build done. The new block was checked on a wide screen and on a phone, with test data.
