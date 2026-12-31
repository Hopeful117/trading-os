# Story 0319: Warn When the Forecast Meets an Economic Announcement

**Status:** Scope approved by the human engineer on 2026-12-31
**Modules:** `market-intelligence`, `mcp-adapter`, `trading-os-web`
**Relevant ADRs:** ADR-113. No new ADR

## Goal

The four-hour forecast is no longer misleading when an economic announcement falls inside its four hours.

## Problem

Story 0317 (report in PR #408) measured the forecast of Story 0291 on EUR/USD and GBP/USD. With an announcement of one of six
categories inside the four hours, the range stayed within the value "8 times out of 10" only 26 % of the time (April 2020 to
December 2024) and 32 % (January 2025 to June 2026), against 80 to 81 % otherwise. The answers only said that
announcements are not included.

## Scope

- The answers of `forecast_range` and `check_trade_idea` (chances in four hours), and the forecasts on the site, carry an
  `announcements` block read from the economic calendar.
- **Six categories:** US inflation (CPI), US employment, Federal Reserve decision, ECB decision, Bank of England decision,
  UK inflation (CPI). Recognized by currency and by the name the live calendar source gives.
- **Three states:** `ANNOUNCEMENT` (at least one of the six inside the four hours), `NONE_KNOWN`, and `UNKNOWN` (calendar
  not readable, or a currency of the market not covered). `UNKNOWN` is never shown as "no announcement".
- The measured figures are given only for EUR/USD and GBP/USD. On another market, the answer says that the effect was not
  measured there.
- Other announcements of high importance inside the four hours are listed, as not measured. A renamed announcement so stays
  visible.
- **Record.** Each recorded forecast keeps its state and categories before its result is known. The track record adds, for
  each state, how often the range stayed within each value.

## Out of Scope

- The forecast values, the chances, the method name, risk, plans, orders.
- A new method that widens the values (next Story, with its own protocol and check on new prices).
- The chances kept with the ideas of Market Intelligence (`get_trade_ideas`).
- The error of the chances of `check_trade_idea` around announcements: not measured.

## Acceptance Criteria

- [x] Each of the three states has a test, and a calendar failure never stops a forecast or a check.
- [x] Announcements at the start of the window count, at its end do not.
- [x] The state is recorded with the forecast; older forecasts have none and are left out of the split.
- [x] MCP descriptions and the site show the warning, and never call `UNKNOWN` safe.
- [x] No forecast value changes.

## Validation

Tests of Market Intelligence (including the migration), the MCP adapter and the web app. A trial on the real calendar after
installation.

## Implementation Notes

- The names of the six announcements were checked on 2026-12-31: a live XOOMAR read (CPI, employment, FOMC) and the raw
  biquote answers saved the same day (ECB, Bank of England, UK inflation).
- The migration is V42. The calendar is read one day ahead. A currency counts as covered only if a source was read up to the
  end of the four hours.
- Not tried yet with the installed services.
