# Story 0289: Stop the Growth of the Challenge Follow-up

**Status:** Approved on 2026-12-30 and implemented, waiting for the measurement after one day on the installed version
**Primary module:** `trading-core`
**Baseline:** `main` at `762c3d2a`, the merge of PR 374, which adds `V81`

## Goal

The database stops growing by hundreds of megabytes a day. The trader sees the same challenge page, and a breached limit is
detected as fast as today.

## Problem

Found by reading the code, then measured on the installed database on 2026-12-30, with read-only queries.

1. **Every check is recorded.** `ScheduledChallengeMonitoringTrigger` runs every 5 seconds. Each active PAPER challenge records a
   complete evaluation each time, even when nothing changed since the previous one.
2. **One evaluation is six rows, not one.** `AccountRiskMonitoringService` writes four rows in `risk_component_snapshot`, one in
   `risk_context_snapshot` and one in `risk_evaluation`. These three tables hold almost all of the 13 GB:

   | Table | Rows | Size with indexes |
   |---|---|---|
   | `risk_component_snapshot` | 9,989,752 | 5,462 MB |
   | `risk_evaluation` | 2,497,702 | 4,578 MB |
   | `risk_context_snapshot` | 2,497,632 | 2,939 MB |

3. **Nothing is ever deleted.** The trigger of `V3` refuses any update or deletion in these three tables.

4. **The rows repeat the same result.** Three PAPER challenges have about 830,000 evaluations each since 2026-10-27. For each account, the
   daily loss, the total loss, the decision and the status have a single value in all of them. No trade is known on these accounts.

The installed version recorded 51,210 evaluations on 2026-12-29. At about 5.4 KB each, this is an estimate of 270 MB per day.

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

- [x] An idle PAPER challenge checked for one hour records at most two evaluations, instead of 720.
- [x] A breach is detected at the next check, and the evaluation that decided it is recorded with its complete context.
- [x] A challenge that is passed, or changes phase, also keeps the evaluation that decided it.
- [x] A closed trade, a new risk day and a change of rule status are each recorded at once.
- [x] When the equity moves without another change, the page shows the new margins at the next check, and no evaluation is added.
- [x] After a restart, the page shows the latest result, and the hourly rhythm does not start again from zero.
- [x] If a record fails, the challenge does not change status without its evaluation.
- [x] LIVE challenges, plans and orders record the same evaluations as today.
- [ ] After one day on the installed version, the measured growth of the three tables is less than 1 MB per challenge.

## Constraints

- The three tables stay append-only. Only the new table of the latest result can be updated.
- The recorded evaluation is calculated from the same facts as the check that caused it, in the same transaction.
- One migration, `V82`, which only adds a table. No existing row is read again, changed or deleted.
- `trading.challenge.monitoring.interval-ms` keeps its meaning and its value.

## Relevant ADRs

`ADR-028` (Decision 10), `ADR-075`, `ADR-111`, and `ADR-112`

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

## Implementation Notes

- **Two steps.** `AccountRiskMonitoringService` calculates a check first. It records the check when its situation differs from the last
  recorded one, or after one hour. When the challenge itself changes, `ChallengeReevaluationService` asks for the record.
- **The situation** is the risk day, the policy, the balance, the decision and the status of each rule. The equity is not part of it.
- **The result is calculated again when it is recorded,** from the same facts, with the versions of the stored components.
- **`challenge_monitoring_state`** also keeps the situation and the time of the last record, so a restart does not add evaluations.
- **A limit to know.** If the equity moves back and forth across a warning or a limit of exposure, each crossing is recorded.
- **Tests.** One idle hour of 721 checks leaves 2 evaluations, 2 contexts and 8 components. Other tests cover a breach, a target reached, a
  closed trade, a new day, a moving equity and a challenge without a state row.
- **Failure of a record.** The record and the change of the challenge share one transaction. This follows from the code, and no test forces
  the failure.
