# Story 0316: One Page for the Markets

**Status:** Developed. Approved by the human engineer on 2026-12-30, waits for the review and the installation
**Module:** `trading-os-web`. In `mcp-adapter`, only the name of the page in one description
**Baseline:** `main` at `f341bd9`
**Relevant ADRs:** ADR-110 (the watch keeps facts only), ADR-118 (the trader chooses the markets). No new ADR

## Goal

Open one page and see the markets that matter to the trader: their price, what happens there, and which ones can receive an order.

## Problem

The trader says that the page has display errors and is hard to use as it is. Points 1 to 7 were found by reading the code at the
baseline. Points 8 and 9, and the figures, were read on the installed version `d4dd1af9`, in a window of 1212 px. Neither a Kraken
market nor a phone was looked at.

1. **The page is a catalogue.** Every market of every provider is in one table, in alphabetical order, without a limit: 1,699 lines, of which 7
   are cTrader markets. The first one is 0G/EUR.
2. **The columns do not help to choose.** Symbol, provider, provider ID, product, base, quote and status. No price and no situation.
3. **Two markets with the same name look alike.** USD/JPY exists as a cTrader CFD and as a Kraken spot market.
4. **Nothing says which market can receive an order.** Only those with an accepted contract can.
5. **Eight lists, a search and two buttons** stand above the table. The page is in English, the recent pages are in French.
6. **"Marchés suivis" is another page,** although it holds the markets that the trader really uses.
7. **The whole catalogue is loaded at each visit.** About 1 MB was measured on the page of a plan, for the same request.
8. **Display errors of the list.** The search field is crushed and covers "All providers". The filter shows "Spot" twice, because the
   CFDs are named "Spot". The status column is cut on the right.
9. **Display errors of the page of a market.** For USD/JPY of cTrader, the header and the price block have no layout: "Bid162.394",
   an empty "Last price", a button over "Live market". The axis of the chart has 8 decimals. "Order book" and "Recent trades" are
   shown although cTrader does not give them. English and French are mixed.

## Scope

"Markets" and "Marchés suivis" become one page, "Marchés", with one entry in the menu. `/watched-markets` leads to it.

1. **"Trouver un marché", at the top.** One search field replaces the lists. The results come in three groups: cTrader markets known by
   Trading OS, other markets of the cTrader account, then Kraken. Each result shows its product. A market can be opened, followed, or
   added and followed, with the same confirmation of the product type as today.
2. **"Mes marchés".** The followed markets, one line each:
   - name, provider and product. The name opens the market;
   - live bid and ask, with a warning when the price is old;
   - the situations present now, and since when. "Nouveau" marks those that appeared in the last 24 hours;
   - or the problem of the last reading, as today;
   - "Préparer un plan" when the market has a contract, otherwise "Lecture seule";
   - "Ne plus suivre".
3. **"Comparer les marchés"** stays a page of its own, with a link here.
4. **The page of one market is repaired, not redesigned.** The header and the prices get a layout. The price axis has the precision of
   the market. A value or a block that the provider does not give is not shown. The texts are in French.
   "Préparer un plan" is added next to the link to the Decision Cockpit, with the same rule as in the list.

## Out of Scope

- New content or a new organization for the page of one market. It can be the next Story.
- A new contract, so an order on another market. It stays in the settings.
- The other pages that load the whole catalogue, such as the page of a plan.
- What appeared and ended while the trader was away, and the periods without a reading (Story 0286).
- A score, an advice, or a change of a risk rule, a plan or an order.

## Rules Fixed in Advance

- "Préparer un plan" only opens the existing form with the market filled in. It sends nothing.
- A price that is old, interrupted or missing is never shown as live.
- "Rien de particulier" is said only after a full reading. An incomplete reading says so first.
- The rules of the watch do not change: ten cTrader markets at most, and one list for the installation.

## Acceptance Criteria

- [x] The page opens without loading the whole catalogue. It is loaded at the first search only.
- [x] Each followed market shows its price, its situations or the problem of its last reading.
- [x] Two markets with the same name are told apart by their provider and product, everywhere on the page.
- [x] "Préparer un plan" appears only for a market with a complete contract, and opens the form on this exact market.
- [x] Everything that "Marchés suivis" does today still works, and its old address too.
- [x] A live price that stops is marked, then comes back alone. Leaving the page stops the live prices.
- [x] If the situations cannot be read, the list and the prices stay visible.
- [x] The errors of points 8 and 9 are gone, checked at 1212 px, on a computer and on a phone, for cTrader and for Kraken.
- [x] The page is readable on a phone and on a computer.

## Repository Analysis

- No change of a service is expected. The Gateway already routes every address below.
- List: `GET /api/v1/intelligence/market-watch/markets`. Situations: `GET /api/v1/intelligence/market-watch`, which reads what the watch
  kept and asks nothing from cTrader. No page uses it today. Its sentences exist in `MarketSituations`.
- Details: `GET /api/v1/markets/by-ids`, only for the followed markets. The answer already has the fields of the contract, which the
  model of the site does not declare. They must all be present, as in `InstrumentFinancialContractMapper`.
- Prices: the live ticker of the page of a market, for ten markets at most. Market Data counts the subscribers, so two pages can share
  one. The subscriptions follow each other, to respect the request limit of cTrader.
- `/trade-planning/manual?marketId=…` already fills in the market.

## Implementation Notes

- The criteria were checked with automated tests and in a browser with invented data, at 1212 px, on a computer and on a phone. The real
  prices, contracts and situations are checked after the installation.
- "Nouveau" is not given to a situation that was already there at the first reading: nobody knows when it appeared.
- "Rien de particulier" also waits until the watch has answered for the last reading. After an incomplete reading, the known situations
  follow the problem, with the time when they were last seen.
- A live price is requested, then given back when the page leaves, even when the answer comes late.
- Each group of the search shows 12 markets at most, the names that start with the text first, and says when some are left out.
- The order book of Kraken had room for one level only. It now shows several, on a phone too.
- The other charts of the site keep 8 decimals on their price axis.

## Validation

Tests of the site, production build, and a check of the page in a browser with test data, on a computer and on a phone. After the
installation, a check on the real page with the trader. No restart while a position is open. No order is placed for this test.
