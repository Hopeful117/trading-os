# Story 0273: Find the Order Again on the Plan Page

**Status:** Approved on 2026-12-29, developed, waiting for the review
**Primary module:** `trading-os-web`
**Baseline:** `main` at `5a960afc`

## Goal

When a trader opens or reloads the page of a plan that already has an order, the page shows this order and its result.

## Context

The closing drill "lost answer" (Story 0272) asks the trader to check an order without a clear result on the plan page.
The [known limits](../../../V1_KNOWN_LIMITS_AND_OPERATIONS.md) describe the same procedure.

## Problem

Found by reading the code. A plan gets a new version at each step: proposed, accepted, checked for risk, ready. The
address of the page keeps the first version, and the order is linked to the last one.

1. **After a reload, the page shows the first version again,** with its "Accept" button. Nothing says that an order
   exists. The server refuses a second decision, so no second order can leave this way.
2. **"Vérifier le résultat" can miss the order.** It compares the version of the page with the version of the order. It
   then says that no execution was found for this plan.
3. **An order being sent is shown as "Execution authorized",** with a button to continue. The server refuses to send it
   twice, but the page is misleading.

The order can still be found through Trade History, then "View Trade Plan".

## Scope

- When the plan page is opened, it looks for an execution of the same plan, in this version or a later one. If there is
  one, it shows its result, with "Vérifier auprès du broker" when the result is unknown.
- "Vérifier le résultat" uses the same rule.
- An order being sent or checked is shown as such, and the page follows its progress.
- If the executions cannot be read, the page says that an order may exist and does not offer to accept the plan.

## Out of Scope

- The server, the rules that prevent a second order, and the versions of a plan.
- An automatic check with the broker.

## Acceptance Criteria

- [x] After an order, a reload of the page shows the state of the order, not the proposal.
- [x] An unknown result offers the check with the broker after a reload.
- [x] An order of an earlier version is never shown for a later version.
- [x] A plan without an execution is shown as today.
- [x] No request to send an order is made by opening or reloading the page.

## Relevant ADRs

- Broker rules of `AGENTS.md`: an ambiguous answer is unknown and must be reconciled.

## Repository Analysis

- `plan-page.ts`: `loadPlanView` reads the executions only when the version of the address is `READY_TO_EXECUTE` or
  `EXECUTED`. `checkOutcome` requires the same version.
- `ValidateAndCreateService` links the execution to the version returned by `prepareForExecution`, not to the accepted
  one. `TradePlanDecisionService.loadForActor` returns exactly the version asked for.
- `ExecutionSummaryDto` already gives the plan and its version, so the server does not change.

## Choices Made During Development

- The page describes the exact version of the plan that was sent. It reads this version when the address keeps an
  earlier one.
- A rejected or expired version is final: the page does not look for an execution.
- An execution created but not sent keeps the "Continue Authorized Execution" button. The trader must click on it.
- A cancelled execution is now shown as cancelled. The page showed the plan as ready, without any action.

## Validation

- Tests of the site, production build and `git diff --check`.
- Visual check on a wide screen and on a phone.
