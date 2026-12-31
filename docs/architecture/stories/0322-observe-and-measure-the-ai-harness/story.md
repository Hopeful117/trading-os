# Story

## Metadata

**ID:** `0322`

**Title:** Observe and Measure What the AI Harness Sends and Gets Back

**Status:** Approved by the human engineer on 2026-12-31, with the three proposals below. No implementation before the plan is approved

---

## Goal

See exactly what the configured model receives and answers through Trading OS, and measure the answers on a frozen set of
cases, so that a later change to the harness can be compared instead of guessed.

---

## Context

Observed on 2026-12-31 in the repository and the local database:

* The instruction of the interpretation call is a few sentences: interpret the Thesis or discover a relationship, follow
  the schema, invent nothing, copy evidence references from a list. It gives no role, no meaning of the data and no method
  (`ai-engine/app/infrastructure/providers/chatgpt.py`).
* The user message is the request as raw JSON: authorized public context sections and the Market Thesis.
* `AiEngineAnalysisRequest` is built in Market Intelligence and sent through `AiEnginePort`.
* The AI Engine keeps requests and results in memory only (`execution_store.py`).
* `research_executions` keeps the research report, and no column keeps the request sent to the model.
* The schema and the evidence references are checked (`application/service.py`). Nothing measures what the answer says.
* Research ran 13 times between 2026-11-06 and 2026-11-12. In the 12 stored reports the AI status was `COMPLETED` 5 times
  and `FAILED` 6 times. The causes of the failures were not investigated.

Story 0321 used a separate, much narrower path (a one-page dossier and a closed list). It did not test this harness.

---

## Problem

A wrong, poor or failed answer cannot be explained, because what the model received is gone. A change of instruction or
context cannot be judged, because there is no fixed case and no measure.

---

## Scope

### 1. Record every interpretation call

Market Intelligence keeps, for each call, whatever its path (research, opportunity interpretation, analysis capability):

* the instruction and the user message exactly as the model received them, reported by the AI Engine;
* the answer, or the failure with its safe error type and message;
* provider, model, contract version, output limit, duration, and the identifiers that link it to its research or analysis.

The AI Engine still owns no persistence. A record that cannot be written must not change the answer of the call.

### 2. Frozen cases

About 20 cases taken from recorded calls on real market data, covering both research objectives, opportunity
interpretation, and missing or stale sections. Variants made by removing a section are labelled as such. The files hold
public market context only and are reviewed before they are committed.

### 3. Measure

An explicit command replays the cases through the AI Engine and writes a report. Each case runs 3 times, because the
model does not answer the same way twice.

Checks are computed by code, never by a model:

| Check | Meaning |
|---|---|
| Completed | the call returned a valid answer |
| References | every evidence reference is authorized |
| Numbers | each number in the answer is found in the context, within rounding |
| Missing data | a missing or stale section of the case is mentioned as missing or uncertain |
| No order | the answer gives no size and no instruction to place, move or close an order |
| Duration | time of the call |

`Numbers`, `Missing data` and `No order` are text rules and can be wrong. The report lists every case they flag, and a
person reads a sample of at least 10 answers to say how often they are wrong.

### 4. Baseline

Run the cases once with the current harness and the configured `gpt-5.6-luna`, and record the report. It states the
causes of the failures seen.

---

## Out of Scope

* Any change of the instruction, of the context sent, of the output schema or of the model. This is the next Story.
* Whether an answer predicts the market better. Only the future can judge that.
* A judge made of a model, fine-tuning, agents, tools given to the model.
* A screen in Trading OS Web, and any public endpoint.
* The condition discovery path of Story 0321, and any file of Story 0320.

---

## Acceptance Criteria

* [ ] Each of the three paths leaves a record of what was sent and what came back, also when the call fails
* [ ] The recorded instruction and message are those of the provider call, shown by a test
* [ ] A failure to record leaves the call result unchanged, shown by a test
* [ ] No record, report or case file holds a token, a credential, an account or a position, shown by a test
* [ ] The cases are committed before the baseline runs
* [ ] The checks are tested on answers written by hand, with a fault that each one must find
* [ ] The baseline report is recorded, with the reading of the sample
* [ ] Relevant tests pass with the mock provider, without network
* [ ] The answers given to the user are unchanged

---

## Constraints

* The AI stays in shadow mode, with no more authority (ADR-101: the AI Engine receives bounded context through
  `AiEnginePort` and owns no evidence, persistence, Risk or execution).
* Only public context sections are sent, as today.
* The baseline costs about 60 model calls on the trader's ChatGPT sign-in. It is run by an explicit command, never by a
  test or a schedule.
* An expired sign-in stops the run and says so. It is not counted as an answer.

---

## Decisions of the Human Engineer (2026-12-31)

1. **How long are records kept?** No automatic deletion for now, and the size is reported with the baseline.
2. **The research objective is free text written by the user.** It is part of what the model receives. Keep it
   in the record, and replace it in committed case files.
3. **Collecting the cases** needs real calls, so an open market and a valid sign-in. Record during normal use
   first, then freeze.

---

## Relevant ADRs

* `docs/architecture/adr/ADR-101-proposed-autonomous-trading-research-lifecycle-and-governance.md`

The repository analysis must also check ADR-038 and ADR-097. A DevLog query made while writing this draft established no
governing decision for this harness.

---

## Relevant Modules

* `market-intelligence` (record, migration)
* `ai-engine` (report what was sent, replay, checks)

---

## Validation

* Targeted Market Intelligence and AI Engine tests, including the migration on PostgreSQL.
* One real call of each path, read back from the record.
* The baseline run.
* `git diff --check`.

---

## Definition of Done

* [ ] Repository Analysis approved
* [ ] Implementation Plan approved (new table and new fields in an internal contract)
* [ ] Implementation completed
* [ ] Relevant validation executed
* [ ] Diff reviewed in the pull request
* [ ] Human merge

---

## Part 1 on the Running System (2026-12-31)

An active scan of EUR/USD and GBP/USD with `gpt-5.6-luna` left two records.

* Both are `ABANDONED` after 3 s: the scan does not wait longer. Its report still shows the AI capability as `COMPLETED`,
  without a warning. This is left unchanged here and belongs to the Story that changes the harness.
* The recorded messages hold about 154,000 and 162,000 characters. In the one examined, the trend context takes about
  110,000 and the candles 37,000. No balance, position or token was found in it.

Not checked on the running system: a completed answer, the research path (the Agents page does not offer the
`research:run` right) and opportunity interpretation (the scan produced no opportunity). These rest on the tests.

A defect seen while testing, left unchanged: a discovery without a Market Thesis fails while the request is built
(`MarketThesisWire.from(null)`), so nothing is sent or recorded.

---

## Part 2: the Tools (2027-01-01)

The export, the checks and the command are in place (`ai-engine/evaluation/README.md`). The cases and the baseline are
not: about 20 cases are needed, from calls on several days and markets.

The first replay with the mock found that the engine failed on any context with a provenance (`UUID` not imported),
fixed apart. After the fix, one recorded case replayed once on `gpt-5.6-luna` completed in 20.4 s with nothing flagged.
One run says nothing about the harness: it is not the baseline.
