# ADR-107 - The Trader Changes the Risk Policy of an Account

## Status

Accepted - approved by the human engineer on 2026-12-28 with Story 0264

## Date

2026-12-28

## Related ADRs

- ADR-028 - Risk Domain and deterministic risk evaluation
- ADR-075 - challenges, whose phases set the risk policy
- ADR-086 - facts required by the rules of the assigned policy
- ADR-090 - agent identity, permissions and delegated authorization

## Context

A risk policy is chosen when a broker account is connected and could not be changed afterwards. Every
policy limited the total value of the positions to 3% of the equity. This limit was chosen for PAPER
accounts and makes the limit of 1% of loss per position almost unreachable on forex CFDs.

## Decision

1. Stored policies stay immutable. A new limit means a new policy, and the existing ones do not change.
2. Only the authenticated trader can change the policy of their broker-connected account, with an explicit
   confirmation and a reason. No agent permission or agent route covers it.
3. Every change is kept in an append-only table: old policy, new policy, person, time and reason. Past
   evaluations keep the policy they used.
4. The policy of an account with an active challenge cannot be changed, because the challenge sets it.
   Since ADR-111, the challenge requires a policy at least as strict as its own.
5. A new policy applies to the next evaluation, including the check made just before an order. An earlier
   approval never bypasses it.

## Policy `TRADING_OS_CFD_RISK` 1.0.0

| Limit | Value | Origin |
|---|---|---|
| Loss per position | 1% | Trading OS rule. FTMO has no limit and recommends 1 to 1.5% |
| Daily loss | 3% | Strictest FTMO limit (1-Step) |
| Total loss | 10% | FTMO limit |
| Total value of the positions | 200% | Trading OS rule: (3% - 1%) divided by an assumed sudden move of 1% |

FTMO publishes no number for the position size. The sudden move of 1% is an assumption chosen for this
policy, not a measured maximum.

## Accepted Limits

- Trading OS measures the daily loss against the balance at the start of the day. FTMO uses the initial
  capital, so Trading OS is slightly less strict after profits on a 1-Step account.
- Trading OS measures the total loss against the starting balance. On 1-Step and Instant accounts, the
  FTMO limit rises with the balance.
- A price jump above 1%, fees or a second loss on the same day can still break the daily limit.

## Alternatives

- **Change the 3% limit of the existing policy.** Rejected: past evaluations and other accounts use it.
- **Let the trader type any limit.** Rejected: a typing error would weaken the protection.
- **Create the account again with another policy.** Rejected: the history would be split between two
  accounts.
