# ADR-105 - Manual Trade Plan Prepared by an Agent

## Status

Accepted - approved by the human engineer on 2026-12-28 with Story 0262

## Date

2026-12-28

## Related ADRs

- ADR-047 - origins of a Trade Plan, including `MANUAL`
- ADR-090 - agent identity, permissions and delegated authorization
- ADR-098 - human-authorized MCP trading execution
- ADR-104 - Trade Plan decision confirmed in a client form

## Context

The trader wants to discuss a trade with Claude and record it without filling in the web form. ADR-047
says that a `MANUAL` plan is authored from an explicit human proposal, and forbids inventing an
opportunity for it. The web form also takes the reference price and the planned risk as typed by the
trader. Written by an AI, these numbers would look like facts in the decision form.

## Decision

1. An agent may prepare a `MANUAL` plan for the trader. It is a proposal and has no effect until the
   trader decides.
2. The origin stays `MANUAL` and the trader stays the owner. Trading OS also records which agent
   prepared the plan, and shows it in the decision form and on the plan page. The plan is never presented
   as typed by the trader.
3. The agent supplies the market, direction, order type, quantity, stop loss, take profits and texts.
   Trading Core reads the price and calculates the planned risk. The agent cannot supply either of them.
4. The existing permission `plans:create` on the exact broker account covers this action. It never allows
   accepting a plan or sending an order.
5. Trading Core saves the record, with the identifier of the future plan, before it asks for the creation.
   If the record cannot be saved, no plan is created.

## Accepted Limit

Trading OS cannot verify that the trader agreed to the values before the agent sent them. The label, and
the decision that remains with the trader, cover this limit.

## Alternatives

- **A new origin `AGENT`.** It would change the contract of Market Intelligence and the plan rules, for
  information that the record already gives.
- **Let the agent supply the risk, as the web form does.** Rejected: an unverified number would be shown
  to the trader as a fact.
- **Create an opportunity from the discussion.** Rejected by ADR-047.

## Consequences

- Trading Core gains one audit table and two endpoints: one for agents, one for the trader. The Gateway
  routes do not change.
- Point 5 relies on the way Market Intelligence derives the identifier of a manual plan from the owner,
  the account and the idempotency key. Changing that rule requires a change here too.
- The first version supports CFD markets only, because the risk calculation it reuses covers CFDs.
- An agent that already has `plans:create` on an account can prepare plans there without a new grant.
