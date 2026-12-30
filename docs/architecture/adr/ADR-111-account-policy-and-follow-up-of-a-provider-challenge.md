# ADR-111 - Account Policy and Follow-up of a Provider Challenge

## Status

Accepted - approved by the human engineer on 2026-12-30 with Story 0288

## Date

2026-12-30

## Related ADRs

- ADR-028 - Risk Domain and deterministic risk evaluation
- ADR-075 - challenges, whose phases set the risk policy
- ADR-107 - the trader changes the risk policy of an account; this ADR replaces its point 4

## Context

A challenge could only be followed on a PAPER account, and it required its own risk policy on that account. An FTMO
account is LIVE for Trading OS, and the trader may protect it with a policy stricter than the FTMO limits. FTMO also
counts the daily loss in a way that the existing evaluation could not express.

## Decision

1. The policy of an account in a challenge must be **at least as strict** as the policy of the challenge, for each of its
   blocking rules. A looser policy is refused when the challenge starts. The policy still cannot change while the
   challenge is active.
2. The follow-up measures the account against the limits of the challenge. Plans and orders keep using the policy of the
   account.
3. A definition states the basis of its daily loss: the balance at the start of the day, as before, or the initial
   capital, as FTMO does. The loss itself is always counted from the balance at the start of the day.
4. A LIVE challenge is evaluated once after each account reading, from the facts already read. It never asks the broker
   for more, and it places no order.
5. The balance at the start of the day comes from the balance that the broker gives after each closed trade. When it
   cannot be established, the daily margin is unavailable. It does not change the balance shared with plans and orders.
6. The follow-up of a challenge can end without a result: when its duration is over, or when the trader stops it with a
   reason. It stays in the history.
7. The provider remains the reference. Trading OS shows its own calculation and the time of the reading behind it.

## Accepted Limits

- Between two readings, a loss that crossed the limit and came back is not seen.
- The total value of the positions is not evaluated in the follow-up of a LIVE account. It is a Trading OS rule, not an
  FTMO one, and plans still check it.
- The broker gives seven days of closed trades. After a longer interruption, the balance at the start of the day can stay
  unavailable until the next day.
- Deposits, withdrawals and corrections made during the day are not separated from the trading result.
- The rule that ends a Free Trial without a trade in the first seven days is not followed.
- FTMO opens another account for the Verification, so it is followed as another challenge if its account changes.

## Alternatives

- **Assign the policy of the challenge to the account.** Rejected: it would loosen the protection chosen by the trader.
- **Use the first balance read in the day.** Rejected: it is wrong when a trade was closed before the first reading.
- **Rebuild that balance from profits and fees.** Rejected: cTrader gives the exact balance after each close.
- **Store the result as if FTMO had decided it.** Rejected: only FTMO decides whether an evaluation is passed.
