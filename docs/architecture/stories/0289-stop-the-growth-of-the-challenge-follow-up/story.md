# Story 0289: Stop the Growth of the Challenge Follow-up

**Status:** Proposed on 2026-12-30, waiting for approval
**Primary module:** `trading-core`
**Baseline:** PR 374 at `3b607f03`, which adds `V81`. This Story starts after its merge.

## Goal

The database stops growing by hundreds of megabytes a day. The trader sees the same challenge page, and a breached limit is
detected as fast as today.

## Problem

Found by reading the code. The sizes come from the installed database, except where an estimate is stated.

1. **Every check is recorded.** `ScheduledChallengeMonitoringTrigger` runs every 5 seconds. Each active PAPER challenge records a
   complete evaluation each time, even when nothing changed since the previous one.
2. **One evaluation is six rows, not one.** `AccountRiskMonitoringService` writes four rows in `risk_component_snapshot`, one in
   `risk_context_snapshot` and one in `risk_evaluation`. The last table has about 2.5 million rows and 4.6 GB. The two others would
   then have about 10 million and 2.5 million rows, which can explain the rest of the 13 GB. **To confirm** on the installed database.
3. **Nothing is ever deleted.** The trigger of `V3` refuses any update or deletion in these three tables.

Estimate: 13 GB for 2.5 million evaluations is about 5 KB each. Three challenges then add about 270 MB per day of operation.

**What reads these rows:** the Challenges page reads only the latest one, and only if it is less than 24 hours old. A LIVE evaluation
can read the balance at the start of the day from an earlier one. A challenge that is passed or breached keeps the identifier of the
evaluation that decided it. No code reads the four component rows.

## Scope

- **Check every 5 seconds, as today.** The calculation, the rules and the detection of a breach do not change.
- **Record a PAPER evaluation only when it is useful:**
  - the first one of a challenge, and the first one of each risk day;
  - when the decision, the status of a rule, the policy, the phase or the status of the challenge changes;
  - when the balance changes, so after each closed trade;
  - otherwise once per hour.
- **Keep the latest result apart.** One row per challenge, replaced at each check, supplies the page. The margins and the time of the
  last evaluation stay as fresh as today, also after a restart.
- **LIVE challenges do not change.** They already record one evaluation per account reading, about 48 per day.

Expected result: about 30 evaluations per challenge and per day instead of 17,280, so less than 1 MB per day for three challenges.

## Out of Scope

- **Deleting the existing rows.** The database stays at about 13 GB after this Story. A cleanup removes data for good and needs its own
  Story, a backup and the explicit agreement of the trader.
- Ending or pausing a PAPER challenge.
- The evaluations of plans and orders, which are all still recorded.
- The other databases of Trading OS.

## Acceptance Criteria

- [ ] An idle PAPER challenge checked for one hour records at most two evaluations, instead of 720.
- [ ] A breach is detected at the next check, and the evaluation that decided it is recorded with its complete context.
- [ ] A challenge that is passed, or changes phase, also keeps the evaluation that decided it.
- [ ] A closed trade, a new risk day and a change of rule status are each recorded at once.
- [ ] When the equity moves without another change, the page shows the new margins at the next check, and no evaluation is added.
- [ ] After a restart, the page shows the latest result, and the hourly rhythm does not start again from zero.
- [ ] If a record fails, the challenge does not change status without its evaluation.
- [ ] LIVE challenges, plans and orders record the same evaluations as today.
- [ ] After one day on the installed version, the measured growth of the three tables is less than 1 MB per challenge.

## Constraints

- The three tables stay append-only. Only the new table of the latest result can be updated.
- The recorded evaluation is calculated from the same facts as the check that caused it, in the same transaction.
- One migration, `V82`, which only adds a table. No existing row is read again, changed or deleted.
- `trading.challenge.monitoring.interval-ms` keeps its meaning and its value.

## Relevant ADRs

`ADR-028` (Decision 10), `ADR-075`, `ADR-111`, and the proposed `ADR-112`

ADR-028 asks that every evaluation can be audited. This Story does not keep each check, so it needs a decision: `ADR-112` separates a
check from a recorded evaluation.

## Repository Analysis

- **Order of the work.** `ChallengeReevaluationService` evaluates and records, then applies the result to the challenge. The need to
  record is known only after the second step, for example when the target is reached. The calculation and the record must be separated.
- **Identifiers.** The result contains the database versions of the four component rows. A check that is not recorded has none, so a
  recorded evaluation must write its components first and be calculated with their versions, as today.
- **The version of the account is not a reliable signal.** The valuation of a CASH account can change its equity at each price. The
  balance changes only at a settlement.
- **Reads.** `latestAccountMonitoringEvaluation` moves to the new table for PAPER and LIVE. `monitoredDayStartBalance`
  is used only for LIVE and keeps reading the recorded evaluations.
- **First start after the installation.** The new table is empty. The first check fills it within 5 seconds for a PAPER challenge. For a LIVE
  one, the page reads the recorded evaluations until the next account reading.

## Validation

- Tests of Trading Core, with the migration on PostgreSQL, and `git diff --check`.
- A test that runs one hour of checks and counts the rows in the three tables.
- On the installed version: size and number of rows of the three tables, before and one day after.

## Installation

Trading Core only, after a backup of the database. The challenges keep running and do not have to be started again.
