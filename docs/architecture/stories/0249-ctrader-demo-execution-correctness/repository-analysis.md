# Repository Analysis - Story 0249

## Status

Approved (2026-12-27). At analysis time, no repository file was changed. Provider facts come from
the public cTrader Open API documentation; no cTrader call was made.

## Baseline

- Commit `ac34bc1`, clean working tree.
- `broker-service` suite, run in a scratch copy: 409 tests, 405 passed, 0 failed,
  4 errors. The four errors are tests that need a Docker environment, which this
  machine does not have (`CTraderRequestSafetyGuardTest`,
  `CTraderRequestSafetyGuardSpringTest`, `BrokerRevocationPostgresIntegrationTest`
  and `BrokerPostgresFreshInstallMigrationTest`).
- `trading-core` was not run.

## Confirmed Problems

| # | Location | Finding |
|---|---|---|
| 1 | `JsonWebSocketCTraderOpenApiClient.submitOrder` | Reads `orderId` at the event root. `ProtoOAExecutionEvent` has no such field; it is `order.orderId`. |
| 2 | `CTraderExecutionCapability.isProviderUncertain`, `CTraderPositionManagementCapability.uncertain` | Classify by message text. "response timed out", "request interrupted" and "account disconnected during" match nothing, so they become rejections. |
| 3 | `CTraderExecutionCapability.reconcile` | Searches pending orders only and ignores `observation.complete()`. |
| 4 | `dealCollectionState` | An omitted `deal` field is unavailable. `collectionState` treats the same omission as empty. |
| 5 | `CTraderRequestSafetyGuard.acquireExpectedMargin` | Uses `snapshotCooldown` (20 min). `BrokerRequiredMarginClient` calls the provider at T0 and T1 and keeps nothing. |

## New Findings

**A. Reconciliation never matches any order.** `mapObservation` reads
`tradeData.clientOrderId`. The documentation defines `clientOrderId` on
`ProtoOAOrder`, next to `tradeData`. Every uncertain order, pending or filled,
would therefore be reported as absent and made resendable. This is wider than
problem 3 and must be fixed with it.

**B. A refusal can look like an acceptance.** An execution event can carry
`executionType` `ORDER_REJECTED` (7), or an `errorCode`, together with an
`order`. Once problem 1 is fixed, reading only `order.orderId` would report that
order as accepted. The execution type must be checked too.

**C. A missing executed volume blocks later actions.** `executedVolume` is
optional on `ProtoOAOrder`, but the mapping requires it. An order without it
makes the observation incomplete, which refuses new orders and position closes.
Protection orders are requested in the same call, so an open position with a stop
could trigger this.

A and B are needed to meet the approved acceptance criteria. C is an addition to
the Story: an absent executed volume would be read as zero for an order that is
not filled, and would stay incomplete for a filled one.

## Existing Tests

- Execution tests mock the client after parsing, so they cannot see problem 1, A
  or B. They also build filled orders inside the pending list, which hides
  problem 3.
- `reconciliationConfirmsAbsentOrder` expects "absent" from pending orders
  alone. It must also provide a complete, empty order history.
- The controlled broker keeps every order pending and marks it `ACCEPTED`.

## Proposed Change

### Broker Service

1. Add a typed outcome to the exceptions raised during a mutation: refused by
   the provider, failed before sending, or unknown. Both capabilities use the
   type. Anything unclassified after sending is unknown.
2. Parse the execution event in one place for submission and close. Accept only
   `ORDER_ACCEPTED`, `ORDER_FILLED` and `ORDER_PARTIAL_FILL` with an order
   identity. `ORDER_REJECTED` or an `errorCode` is a refusal. Everything else is
   unknown.
3. Read `clientOrderId` from the order.
4. Add a dedicated reconciliation read: pending orders plus
   `ProtoOAOrderListReq` (2175) and its response (2176). It covers the existing
   seven-day window. `hasMore` or a missing list means the history is not
   complete, so the result is `Inconsistent`.
5. Treat an omitted `deal` list as empty when `hasMore` is not true.
6. Keep margin results in memory in `CTraderMarginCapability`, keyed by account,
   instrument, side and quantity. Reuse them for slightly less than five minutes,
   so that Trading Core's own five-minute check does not reject them in transit.
7. Add a `margin-interval` safety setting, default 10 seconds. After a restart
   the memory is empty and the next request calls cTrader again.

### Other modules

- `ctrader-openapi-technical`: payload constants 2132, 2175 and 2176.
- `trading-core`: no production change expected. Add regression tests showing
  that a filled order after an unknown outcome completes the intent and cannot be
  resent, and that T0 then T1 resolve a margin.
- No database migration, Gateway or frontend change.

## Risks

- **History delay.** The documentation does not say how quickly a new order
  appears in the order list. "Absent" could be returned too early, just after a
  timeout. Proposal: return `Inconsistent` until 60 seconds after the submission
  attempt. The reconciliation request does not carry the attempt time, so the
  adapter would record it when sending. If it is unknown, for example after a
  restart, absence is never confirmed automatically and the trader is told to
  check the broker account.
- **Unknown shapes.** Message shapes come from documentation. The demo run must
  confirm them before V1 closure.
- **Request budget.** Reconciliation adds one request. The daily budget still
  applies.

## ADR Check

No conflict found with ADR-071, ADR-084 or ADR-087. No new ADR is needed. An
Implementation Plan is not needed either: this analysis gives the sequence.

## Validation

- One failing test per problem and per finding before its fix, using a local
  WebSocket server or documented payloads, with no provider call.
- Full `broker-service` and `trading-core` suites. Docker-based tests must run on
  a machine that has Docker.
- `git diff --check`.

## Approved Decisions

1. The proposed change, including addition C.
2. The 60-second rule before an order can be declared absent.

## Sources

- https://help.ctrader.com/open-api/messages/
- https://help.ctrader.com/open-api/model-messages
