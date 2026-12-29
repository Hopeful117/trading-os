# Story 0271: Show That a Strategy Is Not Validated

**Status:** Approved by the human engineer on 2026-12-29. Developed, waiting for the review
**Primary modules:** `market-intelligence`, `trading-os-web`
**Baseline:** `main` at `ab143d89`

## Goal

Before preparing a plan, the trader sees which strategy produced the opportunity and that its value is not proven.

## Context

On 2026-12-29, the human engineer accepted to close V1 with a strategy whose value is not proven, on the condition that
this limit is displayed. It is recorded in §C of the V1 Definition of Done.

## Problem

No page shows the strategy behind an opportunity or its validation state. The score, which can be 100, can be mistaken
for a probability of success.

## Scope

- The opportunity response gives the name, version and validation state of its strategy.
- The list of opportunities and the opportunity page show « Stratégie non validée » when that is its state.
- The opportunity page explains in one sentence that the strategy reacts to any price change and that the score is not a
  probability of success.
- The same notice is visible when the plan is accepted.

## Out of Scope

- Validating, changing or disabling a strategy.
- Blocking a plan because of this state.

## Acceptance Criteria

- [x] The state comes from the saved strategy, not from a text fixed in the site.
- [x] If the state cannot be read, the site says that it is unknown, never that the strategy is validated.
- [x] The notice is visible on a phone, without opening a detail.
- [x] A manual plan does not show the notice.
- [x] Existing clients of the response keep working.

## Constraints

- A technical success is never presented as proof of value.
- The existing authorization on opportunities is unchanged.

## Relevant ADRs

- ADR-036, strategy governance. ADR-038, empirical validation.

## Repository Analysis

- `StrategyDefinition` already holds the validation state, and `StrategyMatch` links an opportunity to a strategy.
- `OpportunityResponse` only exposes `strategyMatchId`.

## Validation

- Tests of the modified modules, production build of the site and `git diff --check`.
- Visual check of both pages, on a wide screen and on a phone.
