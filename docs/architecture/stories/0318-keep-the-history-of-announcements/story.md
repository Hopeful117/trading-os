# Story 0318: Keep the History of Economic Announcements

**Status:** Developed. Approved by the human engineer on 2026-12-31, waits for the review and the installation
**Module:** `news-service`
**Baseline:** `main` at `5079a231`
**Relevant ADRs:** None. No new ADR
**Related:** Story 0278 (calendar read for Claude), Story 0317 (study of the announcements, in `research/ml`)

## Goal

Keep what the calendars said about each announcement, and when it was read, so that their predictive value can be studied.

## Context

`news-service` reads the XOOMAR and biquote calendars. XOOMAR events are stored in `economic_events`, where each read replaces the
previous one. biquote is kept in memory only (`CalendarBook`, Story 0278) and gives about 90 days of past.

## Problem

No history exists. A forecast that changed before a release, or a result that was revised, is lost. Every day, the oldest day of
biquote can no longer be read.

## Scope

1. Each distinct state of an announcement read from XOOMAR or biquote is stored in `economic_calendar_states` (migration `V4`):
   source, identifier, series identifier, name, agency, country, currencies, period, planned time, precision of the time,
   importance, previous, revised previous, forecast, actual, unit, multiplier, first and last read dates.
2. A state is never overwritten: a different content adds a row. An unchanged content only moves its last read date. A value that
   comes back after another one adds a new row.
3. biquote is read for the history in its own job, every 15 minutes, from 7 days back to 14 days ahead, for US, EU, DE, FR, IT, ES
   and GB. US is read for the history only. A country that fails does not stop the others.
4. XOOMAR states are recorded from the reads that already happen.
5. One takeover reads the last 100 days of biquote and marks these rows `reconstructed`. It is all or nothing, and it is tried
   again until it succeeds once.

## Out of Scope

The study, the scan, the opportunities, the site, the existing calendar reads, `economic_events`, the risks and the execution. No new
endpoint. No takeover of the past of XOOMAR.

## Reading the History

- `reconstructed = true`: read by the takeover, after the announcement. It is **not point-in-time**: the forecast and the previous
  value may have been corrected since.
- `reconstructed = false` does not prove that a value was known before the release. A live read also covers the past days. A value
  was known before the release only if `first_read_at < scheduled_at`.
- Between `first_read_at` and `last_read_at`, no other content was seen. Times when the service did not run are not covered.
- `time_precision`: `EXACT`, `TENTATIVE` (announced but not confirmed) or `DAY` (only the date is real).

## Acceptance Criteria

* [x] Two equal reads give one row whose first and last read dates differ
* [x] A changed forecast or result adds a row and keeps the earlier one
* [x] The takeover runs until it succeeds once, and its rows are marked `reconstructed`
* [x] US announcements are recorded and are not in the calendar read for Claude
* [x] A failure of the history does not fail the XOOMAR synchronization
* [x] The `news-service` tests pass
* [ ] After installation, the table is filled by the takeover and the live reads

## Constraints

* biquote terms (https://biquote.io/terms.html): storing for one's own use is allowed, redistributing the feed is not. Only dates and
  countries are sent.
* XOOMAR data is for internal and personal use only.

## Validation

`mvn test` in `news-service`; migration and application start against an empty PostgreSQL 16.

Raw biquote answers were saved on 2026-12-31, before the code, in `histData/biquote-calendar-raw-20261231T191830Z/` (not in git).
They reach back to 2026-10-02 and are not imported by the takeover.
