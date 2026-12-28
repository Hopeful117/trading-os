# ADR-106 - Quantity Calculated From the Accepted Risk

## Status

Accepted - approved by the human engineer on 2026-12-28 with Story 0263

## Date

2026-12-28

## Related ADRs

- ADR-028 - deterministic risk engine
- ADR-047 - Trade Plan sizing, which leaves any sizing algorithm to a separate decision
- ADR-087 - broker refreshes are never forced by a risk calculation
- ADR-105 - manual Trade Plan prepared by an agent
- ADR-107 - the trader changes the risk policy of an account

## Context

ADR-105 lets an agent prepare a plan, but the agent must supply the quantity. The trader thinks in money
at risk, so somebody converts it into units by hand. An AI that does this conversion can be wrong without
anyone noticing.

## Decision

1. For a plan prepared by an agent, the request contains either a quantity or an amount to risk, never
   both.
2. With an amount, Trading Core alone calculates the quantity, rounded down to the market increment. The
   planned risk never exceeds the amount.
3. The amount comes from the trader. Trading OS has no default amount, and the agent must not choose one.
4. The stop loss is never changed and the amount is never reduced silently. An impossible amount is
   refused with the reason, the limit and the largest quantity allowed.
5. The early check covers the new position alone, with the limits of the policy assigned to the account.
   The official risk evaluation remains the only authority.
6. The early check uses the last synchronized balance and equity, at most 35 minutes old, and never asks
   the broker for new ones. Older or unreliable facts refuse the request.

## Accepted Limits

- Trading OS cannot verify that the trader really stated the amount. The decision form shows the
  calculated quantity and the planned risk before the trader accepts anything.
- The balance and the equity can have changed since the last synchronization. The official evaluation
  refreshes them, and can reject a plan that passed the early check.

## Alternatives

- **Let the agent calculate the quantity.** Rejected: position sizing must stay deterministic.
- **Reduce the amount to fit the limits.** Rejected: the trader would accept a trade they did not ask for.
- **Synchronize the account during the preparation.** Rejected: an agent may not start a synchronization
  without approval, and it uses the daily request budget of cTrader.

## Consequences

- The preparation record keeps the amount and the calculated quantity, so a repeated request creates the
  same plan even when the price has moved.
- 35 minutes is the 30-minute automatic synchronization of Story 0260 plus a margin. Changing that
  interval requires a change of this value too.
