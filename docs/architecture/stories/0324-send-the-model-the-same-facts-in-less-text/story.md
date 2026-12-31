# Story

## Metadata

**ID:** `0324`

**Title:** Send the Model the Same Facts in Less Text

**Status:** Approved by the human engineer on 2027-01-01. Not to be merged before the comparison

---

## Goal

The model receives every fact it receives today, in a message at most half as long.

---

## Problem

One message recorded on 2027-01-01 was 160,413 characters:

| Part | Characters | Why |
|---|---|---|
| Trend context: 3 roles × 60 candles | about 101,000 | Each candle is about 560 characters and repeats market, provider, symbol and interval |
| Historical OHLC: 200 candles | about 29,000 | One object with six named fields per candle |
| Source references of the OHLC | about 4,600 | The same reference repeated |
| Market Thesis | about 9,700 | |
| Everything else | about 16,000 | |

Every market of a scan sends such a message on the trader's ChatGPT sign-in.

---

## Scope

1. Where the message is built in the AI Engine, write a series of candles once as column names and rows.
2. Say once per series what is the same for all its candles.
3. Say once a repeated source reference.
4. Say in the instruction how to read the series.

---

## Out of Scope

* Removing, rounding or summarising any value.
* Choosing other timeframes or fewer candles: it needs the baseline of Story 0322 and its own decision.
* The contract between Market Intelligence and the AI Engine, the model, the answer schema.

---

## Acceptance Criteria

* [x] Every value of the context can be read back from the message, shown by a test which expands it
* [x] A series whose candles differ on a shared field stays correct, shown by a test
* [x] The message of a recorded call is at most half as long
* [ ] On the frozen cases of Story 0322, no check does worse after the change than before
* [x] AI Engine tests pass

---

## Constraints

* Authorized evidence identifiers stay as they are.
* The baseline is measured before the change is deployed, on the same cases.

---

## Dependencies

Story 0322: about 20 frozen cases and their baseline. Cases are inputs, so they stay valid after this change.
The work can be written before; it is merged only after the comparison.

---

## Relevant Modules

* `ai-engine`

---

## Validation

AI Engine tests, the measure command before and after, `git diff --check`.

---

## Risk

A model may read rows worse than named fields. The comparison of answers is there to show it; the four checks are
simple, so a sample of answers is also read.

---

## Result (2027-01-01)

* One recorded message goes from 160,413 to 57,536 characters, and expands back to the same facts.
* The export expands a recorded message, so a case is the same before and after this change.
* Still open: the comparison on frozen cases.
* One case replayed once on `gpt-5.6-luna` with the new form: completed in 21.4 s, nothing flagged. Not the comparison.

## Next: Collect the Cases

Run scans from the session of Monday 2027-01-04, on several markets and days: before it, markets are closed and the
data stale. First check whether `market-tradeability-analysis` still fails with the market open.
