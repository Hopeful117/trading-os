# Story 0264: Exposure Limit Suited to CFD Accounts

**Status:** Completed on 2026-12-28 after the trial on "FTMO Free Trial 100K"
**Primary modules:** `trading-core`, `trading-os-web`
**Baseline:** `main` at `b4eb171c`
**Comes before:** Story 0263 (quantity calculated from the accepted risk)

## Goal

The trader can give an existing cTrader account a risk policy whose limit on the total value of the
positions suits CFDs, without weakening the limits on losses.

## Problem

`MAX_EXPOSURE` limits the total value of all positions compared with the equity. The code says that it is
not a stop-loss, margin or leverage calculation. Every stored policy sets it to 3%. The first one was
approved for PAPER accounts, and the FTMO policy describes it as a generic Trading OS rule, not an FTMO
rule.

On "FTMO Free Trial 100K", this allows about 3,000 USD of positions, so 2,000 units of EUR/USD. With a
stop 30 pips away, a trade cannot risk more than about 6 USD, although the same policy accepts 1% per
position, about 1,000 USD. The 1% limit can therefore almost never be used.

Trading OS also has no way to change the policy of an existing account. It is chosen once, when the
account is connected.

## Limit Derived From the FTMO Rules

The human engineer asked for a limit that follows the FTMO rules. The official pages were read on
2026-12-28:

| Rule | 2-Step | 1-Step | Instant |
|---|---|---|---|
| Daily loss, in % of the initial capital | 5% | 3% | 3% |
| Total loss, in % of the initial capital | 10%, fixed | 10%, follows the end-of-day balance | 10%, follows the balance during the day |

- The day restarts at 00:00 CE(S)T. The Free Trial uses the loss limits of the product it simulates.
- FTMO sets no general limit on the position size or the margin. It recommends, without requiring it, a
  risk of 1 to 1.5% per trade. It forbids overleveraging and overexposure without giving a number.
- The leverage is up to 1:100 on a Standard account and up to 1:30 on a Swing account.

FTMO therefore gives no value for `MAX_EXPOSURE`. The limit is derived from the strictest daily loss:

- 3% of daily loss, minus one trade already lost that day at the limit of 1%, leaves 2%.
- The remaining positions must survive a sudden move of 1% that jumps over the stops.
- 2% divided by 1% gives a total value of **200%** of the equity.

The sudden move of 1% is an assumption, not an FTMO rule or a measured maximum. A larger jump, fees or a
second loss on the same day can still break the daily limit.

With 100,000 USD of equity, EUR/USD at 1.0675 and no other position, 200% allows 187,000 units. A stop
30 pips away then loses 561 USD, and the limit of 1% per position is reached with a stop of about 54 pips.
The margin used would be about 2% of the equity at 1:100, or 7% at 1:30.

**Approved limit:** 200%.

| Other limit | Current policy | Compared with FTMO |
|---|---|---|
| Loss per position | 1% | Compatible: FTMO has no limit and recommends 1 to 1.5% |
| Daily loss | 3% | Same as 1-Step and Instant, stricter than 2-Step |
| Total loss | None | Missing: FTMO sets 10%, so the new policy adds it |

## Decision Included in This Story

Approving this Story also approves a new `ADR-107`, limited to this:

1. Stored policies stay immutable. A new limit means a new policy, and the existing ones do not change.
2. Only the authenticated trader can change the policy of their account, with an explicit confirmation.
   No agent permission covers it.
3. Every change is kept: old policy, new policy, person, time and reason. Past evaluations keep the policy
   they used.
4. The policy of an account with an active challenge cannot be changed, because the challenge sets it.
5. A new policy applies to the next evaluation, including the check made just before an order. An earlier
   approval never bypasses it.

## Scope

- Add one policy for CFD accounts: 1% per position and 3% daily loss, as in the current policy, a limit of
  200% on total value, and a total loss limit of 10% of the starting balance.
- Add an action that replaces the policy of an existing trading account, and keep its history.
- In the Accounts page, show the current policy and its limits, let the trader choose another one, and
  compare the old and new limits before the confirmation.
- Keep the policy stored on the broker account consistent with the one of the trading account.

## Out of Scope

- Changing how losses are calculated. Two differences with FTMO remain and are recorded in `ADR-107`:
  Trading OS measures the 3% against the balance at the start of the day, while FTMO uses the initial
  capital, so Trading OS is slightly less strict after profits; and Trading OS measures the total loss from
  the starting balance, while 1-Step and Instant follow the balance upwards.
- A free value typed by the trader. The list contains approved policies only.
- Limits per market, per currency or on the margin.
- Changing the FTMO, Kraken and PAPER policies, or the PAPER accounts.
- The default budget of plans created from an opportunity. It was calculated from the 3% limit when the
  account was connected (30 USD) and stays unchanged.
- Any order. Execution stays disabled.

## Acceptance Criteria

- [x] The trader can replace the policy of "FTMO Free Trial 100K" in the Accounts page, after seeing the
      old and new limits.
- [x] Without a confirmation, for an account of another owner, or with an unknown or incomplete policy,
      nothing changes.
- [x] An agent cannot read or use this action.
- [x] An account with an active challenge is refused with a clear reason.
- [x] The next risk evaluation uses the new policy, and its stored result names it. Earlier results are
      unchanged.
- [x] The check made just before an order also uses the new policy.
- [x] A plan above 200% is still rejected with `MAX_EXPOSURE`.
- [x] The new policy also evaluates the total loss, with a limit of 10%.
- [x] The history shows both policies, who made the change, when and why.
- [x] Accounts that are not changed keep exactly the same results.

## Constraints

- The risk rules and their calculation do not change. Only a new policy and its assignment are added.
- Two simultaneous changes cannot silently overwrite each other.
- A policy change starts no evaluation, no synchronization and no order.

## Relevant ADRs

`ADR-028`, `ADR-075`, `ADR-086`, `ADR-090`, and the new `ADR-107`

## Repository Analysis

- Policies are in `risk_profile` and `risk_profile_rule`, which a database trigger makes immutable. A new
  one needs a migration, as in `V14`.
- `account_risk_profile_assignment` has one row per account and no history. `RiskPersistence.assignProfile`
  only creates it. The migration adds a history table.
- `TradePlanRiskEvaluationService` and `ExecutionTimeRiskRevalidationService` both read the assigned
  policy at each evaluation, so they need no new rule.
- The policy is also stored on `broker_account`, where it is used when the trading account is created.
- `MaximumExposureRule` accepts a limit above 100%: neither the ratio type nor the database forbids it.
- The Accounts page already lists the eligible policies and their limits when an account is connected.
- The account "FTMO Free Trial 100K" has no challenge in Trading OS today. Its risk day already restarts at
  00:00 Europe/Paris, and its starting balance is 100,000 USD.
- Trading OS does not store which FTMO product this Free Trial simulates, nor whether it is Standard or
  Swing.
- The migrations are `V75` (policy and history) and `V76` (PostgreSQL trigger that keeps the history
  append-only).

## Sources

- https://ftmo.com/en/trading-objectives/
- https://ftmo.com/en/ftmo-free-trial/
- https://ftmo.com/en/faq/what-are-the-account-specifications/
- https://ftmo.com/en/forbidden-trading-practices/
- https://ftmo.com/en/blog/why-ftmo-monitors-certain-patterns-in-trading-behaviour/

## Validation

- Trading Core, Gateway and frontend tests, production build, `git diff --check`.
- With execution disabled, on "FTMO Free Trial 100K": the trader changes the policy, then one plan above
  3% is approved and one plan above the new limit is rejected.

## Trial Results

Done on 2026-12-28 on "FTMO Free Trial 100K" with EUR/USD, LONG, stop at 1.0640, execution disabled. The
trader changed the policy in the Accounts page first. The history keeps both policies, the person, the
time and the reason, and no other account changed.

| Plan, accepted in the form | Planned risk | Value compared with equity | Official evaluation |
|---|---|---|---|
| 50,000 units, `bd6da1b1-3694-34ba-98e4-be4e4ef23555` | 171 USD | 53.4% | Approved |
| 200,000 units, `aba2153c-85f6-3c9e-a45b-fcbc53149da2` | 666 USD | 213.5% | Rejected with `MAX_EXPOSURE`, limit 200% |

- Both stored results name `TRADING_OS_CFD_RISK` 1.0.0 and the four rules.
- No execution intent or authorization was created for these plans.
- Covered by automated tests only: active challenge, PAPER account, account of another owner, missing
  confirmation, and the check made just before an order.
- The answer in Claude gives only the code `MAX_EXPOSURE`. The stored result also has the measured value
  and the limit, which a later Story can show in the form.
