# Story 0315: See the Ideas and the Forecasts on the Site

**Status:** Developed. Approved by the human engineer on 2026-12-30, under the number 0312 that another story took meanwhile
**Module:** `trading-os-web`
**Baseline:** `main` at `38adada`
**Relevant ADRs:** ADR-113 (forecasts with their verified results), ADR-114, ADR-115 (ideas). No new ADR

## Goal

See on one page what Market Intelligence proposes, what it announces and how far the price can move, without asking Claude.

## Problem

The ideas, the announced levels and the forecasts exist, but only Claude shows them. Market Intelligence already serves them through
the Gateway (`trade-ideas`, `checked-ideas`, `range-forecasts`), and no page of the site reads them.

## Scope

A page "Idées" in the menu, under "Market Intelligence", in this order:

1. **Now.** For each market of the rule: the open idea with its entry, stop, target, end and context. Without an idea: the two closes
   that would give one and the hour of the candle, or the reason why there is nothing.
2. **The next four hours.** For each watched market: each range that the service gives with its chance, such as 8 times out of 10,
   against the usual range of that hour, with the verified results of the forecast.
3. **What the ideas gave.** The finished ideas of Market Intelligence, of the trader and of Claude, in three separate groups, with
   the result in R. The past test of the rule and its interval are always next to its real results.

## Out of Scope

- A button that turns an idea into a plan or an order. An idea stays "not proven" (ADR-115).
- A new rule, a new forecast, a notification, or a change of a calculation.
- The old opportunities. Their page stays as it is. The human engineer decides on them once this page is in use.
- The real trades: Story 0313.

## Rules Fixed in Advance

- The page shows what the service answers and calculates no result, average or success rate.
- "Not proven" is next to each idea of the rule, not in a footnote.
- Under 30 finished ideas, no average, and the page says why.
- Announced levels are not orders to place: the page says that only the close of the candle counts.
- A context that was not read is said to be absent, never shown as calm.

## Acceptance Criteria

- [ ] The page gives the same values as `get_trade_ideas`, `read_checked_ideas` and the forecast tool in Claude. It reads the same
      endpoints; the comparison is done after the installation.
- [x] No open idea is shown as a normal answer, with its reason.
- [x] If one part cannot be read, the two others stay visible, and the page says which one is missing.
- [x] Levels of a finished candle are not shown as current, even if the page stayed open.
- [x] Times are those of the trader. The page is readable on a phone and on a computer.

## Validation

Tests and production build of the site, then a check in a browser with test data. After the installation, compare with Claude on the
same minute.

## Implementation Notes

- The page has its own clock. When the announced candle ends, its levels disappear and the page asks to be read again.
- The forecasts are read three at a time, and each market appears when it is ready.
- The ideas of the trader and of Claude are those of the last 30 days, the default period of the service.
