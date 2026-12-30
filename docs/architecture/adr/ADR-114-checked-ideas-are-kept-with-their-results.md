# ADR-114 - Checked Ideas Are Kept With Their Results

## Status

Proposed - accepted by the human engineer with the merge of Story 0297. ADR-113 belongs to Story 0291, still under review

## Date

2026-12-30

## Related ADRs

- ADR-038 and ADR-101 - only the human decides on the validation of a strategy
- ADR-089 and ADR-090 - MCP responsibility boundary, agent identity and permissions
- ADR-110 - the market watch keeps facts only

## Context

Trading OS keeps the Trade Plans and the results of executed trades. An idea that is only checked with `check_trade_idea` was lost
(Story 0275: "nothing is created or stored"). So nobody could know if the dropped ideas were good, or if the ideas of Claude are.

A language model cannot be judged fairly on old prices, because it may already know them. Only ideas written before the result count.

## Decision

1. An idea checked in Claude is kept, with its author: the trader or Claude. This replaces the sentence of Story 0275. A check on the
   site is not kept.
2. The record holds public prices only, and the identifier of the trader. It never holds an account, a quantity or an amount of money.
3. An idea never changes. Its result is written once, from the finished candles that start after it. A missing price gives no result.
4. The record is separate from observations, opportunities, plans and executions, and creates none of them.
5. It is not evidence for the validation or the activation of a strategy. It never changes a risk result, an approval or an order.
6. An agent can add an idea and read those of its owner. It cannot change or delete one.

## Consequences

- `GET .../trade-idea` writes one row when it receives an origin. Asking twice gives two rows, and the first one is shown as revised.
- The records are kept without a time limit, because a useful comparison needs months.
- A comparison with luck, a page or a score needs its own story.
