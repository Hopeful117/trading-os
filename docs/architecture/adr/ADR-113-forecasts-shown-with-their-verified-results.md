# ADR-113 - Forecasts Are Shown With Their Verified Results

## Status

Proposed - accepted by the human engineer with the merge of Story 0291

## Date

2026-12-30

## Related ADRs

- ADR-020 - Market Intelligence
- ADR-059 - observed market outcomes
- ADR-089 - MCP responsibility boundary
- ADR-093 and ADR-097 - the ML-01 experiment, which this decision does not change
- ADR-110 - the market watch keeps facts only

## Context

The tools of V1 describe the market and exclude probabilities. Trading OS now starts to forecast. A number with a chance looks
certain, even when nobody has checked it, and it could slowly become a reason to take a trade.

## Decision

1. A forecast is separate from the facts. It has its own read. One V1 tool shows a forecast: `check_trade_idea` gives the chance
   that a price is touched (Story 0293), in a separate block. Without a forecast, its facts do not change.
2. A method is delivered only after one check on prices that were not used to build it, against a simple rule. The limits are
   written before the check. A method that fails is not delivered. A method
   under check may be calculated and recorded without being shown. The size of its check is fixed before, and no
   intermediate score is read.
3. Each forecast is kept before its result is known. Afterwards, only the result is added.
4. An answer always shows the verified results of that market. Under 100 of them, it says that nothing is proven yet.
5. A forecast never enters a risk decision, a quantity, a plan or an order, and it is never a signal.
6. Java calculates it, from the candles, the announcement times known when the forecast is made and, if the method has one,
   a versioned table frozen before the check. The same inputs give the same forecast. Python may prepare this table
   offline; it calculates no forecast that is shown.
7. A change of method has a new name, and starts its results again from zero. A method that changes only some forecasts
   gives its new name to those only. The others keep their name and their results.

Rules 2, 6 and 7 were amended on 2026-12-31 for Story 0320.

## Consequences

- The trader sees when a forecast stops being right, without another study.
- The first days show a forecast without proof.
- Forecasts of neighbouring hours share prices. 100 results are worth about 25 independent ones, so the first conclusion is weak.
- The records are kept for two years (one before Story 0320, whose check is longer than a year). They are not evidence to validate a strategy.
