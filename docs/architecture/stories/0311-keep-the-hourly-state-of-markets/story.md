# Story 0311: Keep the State of the Watched Markets Each Hour

**Status:** Developed. It follows the first axis given by the human engineer on 2026-12-30: data that research can use. The human
engineer approves the story with the review of the pull request
**Module:** `market-intelligence`
**Relevant ADRs:** ADR-113, ADR-115. No new ADR

## Goal

Keep, for each watched market and each hour, what cannot be rebuilt later from the candles.

## Problem

Candles can be read again. The live spread, the announcements that were known, and the trend as the service read it cannot. Ideas are
few, so their context alone is not enough to study the market.

## Scope

At minute 5 of each hour, for each market of `MARKET_WATCH_MARKETS` with a live price: the bid and ask, the trend on four hours and
one hour, the announcements of high importance in the next 24 hours, and the currencies that the calendar does not cover.

## Out of Scope

- A page, a tool for Claude or an export. The study tool comes in a later increment.
- Any signal or decision from these records.

## Rules Fixed in Advance

- One record for a market and an hour, never changed. A missed hour is not made up for.
- A value that cannot be read is empty. A market without a live price is taken as closed.
- Public market facts only. The records are kept without a time limit, about 9,000 lines for each market in a year.

## Acceptance Criteria

- [x] A restart in the same hour adds nothing.
- [x] A closed market gives no record.
- [x] A failure for one market does not stop the others.

## Validation

Tests of Market Intelligence, the migration on PostgreSQL, then the first records on the installation.
