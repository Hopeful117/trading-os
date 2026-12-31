# Story

## Metadata

**ID:** `0323`

**Title:** Let a Scan Receive the Answer of the AI, or Say That It Did Not

**Status:** Approved by the human engineer on 2027-01-01, with option A

---

## Goal

An active scan that asks the AI either gets its answer or reports that it did not, without slowing or breaking the
deterministic analysis.

---

## Problem

Observed on 2026-12-31 with `gpt-5.6-luna` (see `repository-analysis.md`):

* the scan waits 3 s for the AI, and one replayed call took 20.4 s;
* the call is then abandoned, while the engine still sends it to the model;
* the capability is reported `COMPLETED`, with no warning.

---

## Scope

1. The AI capability gets its own time limit, 45 s by default, and its own threads. Deterministic capabilities keep
   3 s and their threads.
2. The limit sent to the AI Engine is the same one.
3. A timeout or a failure is reported as such on the scan, with a warning. The deterministic result stays usable.
4. The number of AI calls running at once is bounded (2 by default).

---

## Out of Scope

* The instruction, the context and its size, the model: the next harness Story.
* Using the AI answer in a strategy, an opportunity or a risk decision.
* Publishing the deterministic result before the AI one (see the choice below).
* Opportunity interpretation, which today reaches no AI call. It needs its own decision.
* A new screen.

---

## Choice to Make

**When does the scan end?**

| Option | Effect | Cost |
|---|---|---|
| A. The scan waits for the AI (proposed) | A market takes about 25 s instead of a few seconds | Small change, undone by one setting |
| B. The deterministic result first, the AI added later | No delay | New state and a later change of a stored result |
| C. No AI in a scan | No delay, no model call | Nothing in the web app calls the AI, and no case is collected for Story 0322 |

---

## Acceptance Criteria

* [x] A scan of two markets records two calls `COMPLETED` with the real model
* [x] An AI slower than its limit leaves the deterministic findings unchanged and a warning on the scan, shown by a test
* [x] With more markets than AI threads, no deterministic capability times out, shown by a test
* [x] A failed or abandoned call is never reported `COMPLETED`
* [x] Relevant tests pass

---

## Constraints

* The AI stays in shadow mode, with no authority.
* A scan with the AI disabled behaves as today.

---

## Relevant ADRs

* `docs/architecture/adr/ADR-101-proposed-autonomous-trading-research-lifecycle-and-governance.md`

A DevLog query on 2027-01-01 failed (`PROVIDER_INCOMPLETE_RESPONSE`): no decision on this timeout was established.

---

## Relevant Modules

* `market-intelligence`

---

## Validation

Targeted and whole Market Intelligence tests, one real scan read back from the records, `git diff --check`.

---

## Result (2027-01-01)

* Market Intelligence: 1412 tests, 0 failures, 4 skipped.
* One real scan of EUR/USD and GBP/USD: two calls `COMPLETED` on `gpt-5.6-luna`, in 19.4 s and 16.6 s, and their
  findings on the scan.
* Recorded durations of the other capabilities include the wait for the ones awaited before them, so they now read
  about 20 s. This was already so with 3 s.
* `market-tradeability-analysis` fails on these markets, as it did before this change. Not examined.
* A market without a Market Thesis now shows the AI capability as failed, where it showed `COMPLETED`.
