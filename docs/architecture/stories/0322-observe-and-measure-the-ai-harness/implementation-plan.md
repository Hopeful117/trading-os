# Story 0322 — Implementation Plan

Two parts, two pull requests. The first records, so that real calls collect while the second is written.

## Part 1 — Record

### AI Engine

1. Each provider builds its messages in one method, used both to call the model and to report. The text sent does not
   change; a test compares it with the current one.
2. The accepted response gains an optional `sent`: provider, model, instruction, user message, output schema name and
   output limit. It is known at submit, so a timeout keeps it.
3. A failed result gains an optional `rawOutput`, truncated at 20,000 characters, when the model answered something that
   was rejected. It is never logged.

### Market Intelligence

4. Migration `V44__ai_interpretation_calls.sql`: id, execution id, phase, research mode, capabilities, market id,
   provider, model, instruction, user message, output limit, status, error type, error message, answer, raw output,
   submitted and completed times. No unique constraint on the execution id.
5. `JdbcAiCallStore`.
6. The record is written by `HttpAiEngineAdapter`:

   | Moment | Status |
   |---|---|
   | accepted | `SUBMITTED` |
   | submit refused or engine unreachable | `NOT_SENT`, with the request built by Market Intelligence |
   | result read | `COMPLETED` or `PARTIAL` |
   | progress says so | `FAILED` or `CANCELLED`, with the message read from the result |
   | `cancel` by the caller | `ABANDONED` |

   Every write is caught and logged without content.

### Tests

* AI Engine: unchanged text, `sent` equal to the provider call, rejected answer keeps its raw output.
* Market Intelligence: one test per row of the table, a failing store changes nothing, a private section never reaches
  the record, migration on PostgreSQL.

### Check on the running system

One real call per path, read back from the table. Needs a valid ChatGPT sign-in. The capability deadline and the
provider time limit are unchanged, so failures stay visible as they are.

## Part 2 — Cases and measure

7. `scripts/export-ai-cases.sh` reads chosen records with `psql` and writes one file per case. It replaces the objective
   and writes the sections missing or stale. A person reviews the files before the commit.
8. `ai-engine/app/evaluation/`: load a case, run it through `InterpretationService` with the configured provider, apply
   the checks, write a report. Run by hand inside the AI Engine container:
   `python -m app.evaluation --cases … --repeat 3 --report …`. It stops on an authorization error.
9. Cases and reports live in `ai-engine/evaluation/`.
10. Tests of each check on hand-written answers with one fault each, and of the run with the mock provider.
11. Freeze about 20 cases, commit them, run the baseline, read a sample of at least 10 answers, record the report.

Part 2 starts when enough records exist to cover the cases asked by the Story. Normal use may not cover all of them;
missing ones are then produced by explicit calls.

## Not changed

Instructions, context, schema, model, limits, public API, frontend, the answers given to the user.
