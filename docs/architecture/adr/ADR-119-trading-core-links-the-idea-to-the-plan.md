# ADR-119 - Trading Core Links the Idea to the Plan

## Status

Proposed - accepted by the human engineer with the approval of Story 0313, on 2026-12-30

## Date

2026-12-30

## Related ADRs

- ADR-089 and ADR-090 - MCP responsibility boundary, agent identity and permissions
- ADR-105 - a Trade Plan prepared by an agent
- ADR-114 - checked ideas are kept with their results
- ADR-115 - Market Intelligence is an author of ideas

## Context

The human engineer wants to compare what an idea gave with what the trade really gave. Market Intelligence keeps the ideas and measures
them on public prices. Trading Core keeps the plans, the orders and the results. Nothing linked the two.

## Decision

1. Trading Core keeps the identifier of the idea with the plan prepared by the agent. The idea is given before the plan exists, and can
   never be added or changed later. A link is never guessed from the market and the hour.
2. The idea must belong to the trader or to Market Intelligence, with the same market and direction, and must not be finished. Otherwise
   the plan is refused. An idea of another trader gets the same answer as an unknown one.
3. Market Intelligence still knows no account, quantity, plan or money (ADR-114). It only answers to Trading Core which ideas exist and
   what they gave, on an internal path that needs the token of Trading Core.
4. Trading Core keeps each deal reported by the broker, once and without a change. The opening deal links the order to its position, and
   the deals hold the exact costs.
5. The review is calculated when it is read. It is for the trader only, and no agent can read it.
6. The review is not evidence for a strategy, and never enters a risk decision, a plan or an order.

## Consequences

- A deal is read during the 7 days after it only. A longer stop of Trading OS leaves trades without their costs, shown as such.
- If Market Intelligence does not answer, a plan with an idea is refused and can be asked again. A plan without an idea works as before.
- A later story is needed before Claude can read the review.
- The deals are kept without a time limit.
