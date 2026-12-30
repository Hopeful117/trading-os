# ADR-112 - Challenge Checks and Recorded Evaluations

## Status

Accepted - approved by the human engineer on 2026-12-30 with Story 0289

## Date

2026-12-30

## Related ADRs

- ADR-028 - Risk Domain; this ADR specifies its Decision 10 for the follow-up of a PAPER challenge
- ADR-075 - challenges
- ADR-111 - follow-up of a provider challenge

## Context

ADR-028 asks that every risk evaluation can be reproduced and audited. The follow-up of a PAPER challenge evaluates the account every
5 seconds and records each evaluation with its complete context, in six rows that can never be deleted. Almost all of them repeat the
previous one. They add about 270 MB per day for three challenges, by estimate.

## Decision

1. A **check** calculates the margins of a challenge. A **recorded evaluation** is a check kept as evidence, with its complete context.
2. For a PAPER challenge, a check is recorded when it is the first of the challenge or of the risk day, when the decision, a rule status,
   the policy, the phase, the challenge status or the balance changes, and otherwise once per hour.
3. A change of status or phase of a challenge always refers to a recorded evaluation, written in the same transaction.
4. The latest check of each challenge is kept in one row that is replaced. It is a value to display, not evidence.
5. Every evaluation of a plan or an order, and every evaluation of a LIVE challenge, is still recorded.
6. Recorded evaluations stay append-only.

## Consequences

- The growth depends on what happens on the account, not on the frequency of the checks.
- Between two records, the movement of the margins is not kept. A later curve of the equity would have at least one point per hour.
- Existing rows are not changed. Their cleanup needs its own decision.

## Alternatives

- **Check less often.** Rejected: a breach would be detected later, and every check would still be recorded.
- **Record everything and delete old rows.** Rejected: the database still writes about 270 MB per day, and evidence becomes deletable.
- **Record only when a number changes.** Rejected: with an open position, the equity changes at almost every price.
- **Keep the latest result in memory.** Rejected: the page would be empty after a restart.
