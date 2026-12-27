# Implementation Report: 0249 cTrader demo execution correctness

Status: awaiting human code review in the pull request.
Base: `main` at `ac34bc1`.

## What changed

| Area | Before | Now |
|---|---|---|
| Order identity | Read at the wrong level, so an accepted order looked refused | Read from `order.orderId` |
| Outcome after sending | Guessed from words in the error message | Typed: explicit cTrader refusal is `Rejected`; anything unclear after sending is `Unknown` |
| Position close | Same guess | Same typed rule |
| Reconciliation | Pending orders only, so a filled order looked absent and could be sent again | Pending orders, then order history |
| Confirmed absence | Immediate | Requires a complete history and 60 s since the attempt |
| New account with no deals | Observation incomplete, order blocked | Omitted deal list means no deals; truncated or malformed still blocks |
| Margin preview | One call per 20 minutes | Same request reused for up to 4 min 45 s; otherwise one call per 10 s |

New setting: `CTRADER_SAFETY_MARGIN_INTERVAL` (default `PT10S`, maximum 5 minutes).
`CTRADER_SAFETY_EXECUTION_ENABLED` stays `false`. Trading Core production code is unchanged.

## Suggested review order

1. `JsonWebSocketCTraderOpenApiClient.java`: `mutate`, `findOrders`, `collectMatches`
2. `CTraderExecutionCapability.java`: `execute`, `reconcile`, `SubmissionAttempts`
3. `CTraderMarginCapability.java` and `CTraderRequestSafetyGuard.java`
4. `CTraderExecutionProtocolTest.java`: one case per behavior, against a local fake cTrader server

## Validation

| Check | Result |
|---|---|
| New protocol tests on the old code | 34 run, 27 failed: the defects are reproduced |
| New protocol tests on the new code | 34 run, 34 passed |
| `broker-service` full suite | 449 run: 442 passed, 3 failed, 4 could not start (Docker) |
| The 3 failures, after correction | Pass; only test files changed, so the full suite was not repeated |
| `trading-core` full suite | 1,069 run: 1,058 passed, 0 failed, 11 could not start (Docker) |
| `ctrader-openapi-technical` | 3 passed |
| `git diff --check` | Clean |

### Three existing tests had their expectations changed

They described the old behavior, so please check them:

- `mapsPrecisionAndVolumeWithoutInferringMissingFacts`: `clientOrderId` moved from `tradeData` to the order, as cTrader documents.
- `preservesExplicitlyEmptyCollectionsAsAvailableEmptyState`: an omitted deal list is now complete and empty.
- `rejectsExecutionWhenConnectionIsMissing`: now `Rejected` instead of `Unknown`, because nothing was sent.

`reconciliationConfirmsAbsentOrder` was removed: it asserted the defect. Protocol tests replace it.
Tests using text-based timeouts now use the typed exception.

### Not validated here

- 15 test classes need Docker, including `CTraderRequestSafetyGuardTest` and
  `CTraderRequestSafetyGuardSpringTest`. These cover the guard modified by this story:
  **check their result in CI before merging**. `CTraderMarginIntervalTest` does not replace them.
- Docker-based E2E.
- No call was made to cTrader. Message formats come from its documentation and must be confirmed on the demo account.
- T0 then T1 is covered by separate broker and core tests, not by one end-to-end test.

## Known limits

- Submission times are kept in memory. After a `broker-service` restart, a missing order can no longer be
  confirmed absent: the intent stays `RECOVERY_BLOCKED`, can be reconciled again, and cannot be resent.
- If cTrader omits the order list from an empty history, the result is `Inconsistent`, not absent.
- After an unknown **close**, reconciliation can still conclude too early that the close did not happen.
  This predates the story and is outside its scope; check the position in cTrader before closing again.
- The account snapshot still has a 5-minute freshness limit and a 20-minute cooldown.
