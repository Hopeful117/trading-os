# Story 0252: Manual Trade Plan on a Connected cTrader Account

**Status:** Approved on 2026-12-27, implemented, awaiting pull request review
**Primary modules:** `trading-os-web`, `trading-core`
**Baseline:** `main` at `de946f2`

## Goal

A trader can prepare a manual Trade Plan on a connected cTrader account, then take
it through the existing risk evaluation, human validation and execution flow.

## Problem

Two defects block step 3 of the V1 closure plan (first order on the FTMO Free
Trial). Both were found by reading the code, not reproduced in a running product.

1. The manual trade page lists PAPER accounts only (`manual-trade-page.ts`). A
   connected cTrader account is `LIVE` in Trading OS terms, even when it is a demo,
   so it never appears.
2. A manual plan requires a trade-planning profile. Trading Core creates one for
   PAPER accounts only. A connected account has none, no page can create one, and
   the backend answers `PLANNING_PROFILE_MISSING`.

The rest of the backend path (plan creation, T0, T1, submission) has no PAPER-only
rule that refuses these accounts.

## Scope

- List connected cTrader accounts on the manual trade page, with a visible label
  that separates them from PAPER accounts.
- State on the page that an order on such an account goes to the broker.
- Create and assign a default planning profile when a cTrader trading account is
  provisioned, using the calculation already used for PAPER accounts.
- Give the same profile to an existing connected cTrader account that has none, at
  its next successful synchronization. An assigned profile is never replaced.

## Out of Scope

- Any change to T0, T1, risk policies, execution or reconciliation.
- Enabling execution: `CTRADER_SAFETY_EXECUTION_ENABLED` stays `"false"`.
- Kraken LIVE accounts, which stay hidden on the manual page.
- A screen to edit planning profiles.
- The cTrader authorization return page and its 401/403 errors.

## Acceptance Criteria

- [x] A connected cTrader account with a planning profile can be selected.
- [x] Kraken LIVE and disconnected cTrader accounts are not listed.
- [x] The page tells apart simulated accounts and accounts sent to the broker.
- [x] A new cTrader trading account receives a planning profile.
- [x] An existing cTrader account without a profile receives one at synchronization.
- [x] A second synchronization changes nothing, and an assigned profile is kept.
- [x] PAPER behavior is unchanged.

## Relevant ADRs

`ADR-078`, `ADR-084`, `ADR-086`

## Validation

Trading Core and frontend tests, Prettier, production build, `git diff --check`,
then the first plan on the FTMO Free Trial with the human engineer.

## Implementation Notes

- Provisioning and synchronization share one persistence step, so the default
  profile is created there (`ConnectedAccountPlanningProfileProvisioner`).
- The default entry type is `MARKET`, the only one the cTrader execution adapter
  accepts. PAPER profiles keep `LIMIT`. The risk budget uses the PAPER formula.
- For a cTrader account the page offers cTrader markets only. Several providers can
  list the same symbol, and the page shows the symbol alone.
- Without a risk policy or a known capital no profile is created. A warning is
  logged and the next synchronization tries again.

## Validation Results

- Frontend: 646 tests pass, Prettier and the production build pass.
- Trading Core, local run without Docker: no assertion failure; the 11 errors are
  the Testcontainers classes. They run in the pull request CI.
- `git diff --check` is clean.
- Not tested yet: a plan on the real FTMO Free Trial account.
