# Story 0249 - cTrader Demo Execution Correctness

## Metadata

**ID:** `0249`
**Title:** Make cTrader order outcomes, reconciliation and margin preflight safe for a first demo order
**Status:** Approved (2026-12-27, five-minute margin reuse)
**Priority:** P0 - V1 closure
**Related ADRs:** `ADR-071`, `ADR-084`, `ADR-087`
**Related Stories:** `0170`, `0174`, `0175`, `0193`, `0203`

---

## Goal

A trader can submit one cTrader demo MARKET order and trust what Trading OS
says about it. An accepted order is never shown as rejected, a missing answer is
never treated as a refusal, and a filled order is never offered for resubmission.

---

## Context

Story 0170 implemented cTrader execution without sending a provider order. The
V1 audit of 2026-12-27 read that code and found four defects, plus a margin limit
that prevents execution-time risk revalidation (T1). They were found by reading
code; the first task of the implementation is to reproduce each one in a failing
test.

---

## Problem

1. **Accepted order reported as rejected.** `submitOrder` reads `orderId` at the
   root of the execution event. cTrader nests it under `order`, as
   `closePosition` already expects. The resulting error is classified as
   `Rejected`, so the UI offers "Retry" for an order that exists.
2. **Response timeout reported as rejected.** The client raises "response timed
   out", while `isProviderUncertain` looks for "timeout". The position-close
   path has the same classifier.
3. **Filled order reported as absent.** Reconciliation searches the pending
   orders of `ProtoOAReconcileRes` only. A filled MARKET order is no longer
   pending, so the result is `ConfirmedAbsent`. The intent returns to
   `VALIDATED` and can be sent again.
4. **First order on a new account refused.** An omitted `deal` list is treated
   as unavailable, although positions, orders and PnL treat omission as empty.
   The observation is then incomplete and execution is refused.
5. **T1 blocked after T0.** The expected-margin call shares the 20-minute
   snapshot cooldown and its result is not reused. T0 consumes the only call, so
   T1 cannot obtain a margin for the next 20 minutes.

---

## Scope

- Recognise the order identity in the documented cTrader execution event.
- Classify outcomes by type, not by message text, for order submission and
  position close. Only an explicit provider refusal, or a failure proven to
  occur before the order was sent, is a rejection.
- Reconcile using pending orders and order history, matched by client order id.
- Treat an omitted deal list as empty only in a successful, account-matched
  response that is not truncated.
- Let T0 and T1 both obtain a valid provider margin for the same proposed order.

---

## Out of Scope

- Sending any provider order, or enabling
  `CTRADER_SAFETY_EXECUTION_ENABLED`. The demo run is a separate step.
- LIMIT and STOP orders on cTrader. They are refused before sending today and
  stay refused.
- Automatic reconciliation or automatic retry.
- The 20-minute account snapshot cooldown and the 5-minute snapshot freshness
  limit. T0 and T1 therefore still need a synchronization less than five
  minutes old.
- Market Thesis rules, Risk rules, Kraken execution and the frontend.

---

## Approved Decision

**Margin preflight.** Broker Service reuses a margin result only for
the same account, instrument, side and quantity, and only while it is within the
existing five-minute freshness limit. Any other request calls cTrader, under a
margin-specific minimum interval no longer than that freshness limit. The daily
request budget still applies.

---

## Acceptance Criteria

- [ ] An execution event with `order.orderId` produces `Acknowledged` with that
      identifier.
- [ ] An execution event without an order identity after sending produces
      `Unknown`, never `Rejected`.
- [ ] A timeout, interruption or lost connection after sending produces
      `Unknown` for both order submission and position close.
- [ ] An explicit cTrader refusal produces `Rejected` with a safe reason code.
- [ ] A filled order is reconciled as filled, with its cTrader order identifier.
- [ ] `ConfirmedAbsent` is returned only when pending orders and a complete order
      history both lack the client order id. A truncated or unavailable history
      is `Inconsistent`.
- [ ] After an unknown outcome on an order that was filled, the intent cannot be
      submitted again.
- [ ] A new account with no deals gets a complete observation. A truncated or
      malformed deal list still blocks execution.
- [ ] T0 followed by T1 for the same order succeeds inside 20 minutes when every
      other fact is fresh.
- [ ] A margin result is never reused for another account, instrument, side or
      quantity, nor after its freshness limit.
- [ ] A missing or stale margin still blocks execution.
- [ ] Kraken and PAPER behavior is unchanged.

---

## Constraints

- An ambiguous broker response is unknown and requires reconciliation.
- Keep cTrader payloads and errors inside the Broker Service adapter.
- Expected margin stays provider-authoritative (`ADR-084`).
- Keep existing safety gates fail-closed.
- Do not merge or contact a provider automatically.

---

## Relevant Modules

- `broker-service`
- `ctrader-openapi-technical`, if order-history payload types are missing
- `trading-core`, for T0/T1 and recovery regression tests

---

## Validation

- A failing test for each of the five problems before its fix, using documented
  cTrader message shapes and no network.
- Controlled broker extended with a filled order whose answer is lost. The
  current one keeps every order pending, so it cannot reveal problem 3.
- Full `broker-service` and `trading-core` Maven suites.
- `git diff --check`.

---

## Definition of Done

- [x] Story and margin decision approved
- [x] Repository Analysis approved
- [x] Implementation completed
- [ ] Relevant validation executed
- [ ] Diff reviewed in the GitHub pull request
- [ ] Code Review approved
- [ ] Engineering Report completed
- [ ] Pull request merged by the human engineer
