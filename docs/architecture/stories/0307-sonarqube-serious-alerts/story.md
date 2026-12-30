# Story 0307: Review the Serious SonarQube Alerts

**Status:** Requested by Ludo on 2026-12-30, developed, waiting for the review
**Modules:** `trading-core`, `market-intelligence`
**Relevant ADRs:** None

## Goal

Each alert that SonarQube calls a vulnerability or a blocker is read in the code. What is misleading is cleaned, and what is not a danger is
written down. The behaviour of Trading OS does not change.

## What Changes

- **Agent operations (`AgentOperationService`)**: `complete` carried a `@Transactional` that had no effect, because the class calls it on
  itself. The annotation is removed and the comment says why the status and the audit are saved apart: an audit outage must not leave a
  request `EXECUTING`. Two new tests cover this outage and a broker answer that is not clear.
- **Plan generation (`OpportunityTradePlanGenerationService`)**: the method without the opportunity version is removed. It skipped the
  transaction, and only tests used it. The real path always gives the version.
- **Two tests without a check** (`HistoricalReconstructionPolicyTest`, `MarketThesisDomainTest`) now check their result.

## Alerts Reviewed, No Danger Found

| Alert | Why |
|---|---|
| SQL built from text, five places in the order book of `market-data-service` | Only fixed text is joined. All the values are bound with `?`. |
| CSRF cookie readable by the page, `SpringSecurityConfig` | The usual setup for a single page site. The session uses the `Authorization` header, not a cookie. |
| `service-refusal.ts` on the site | False alert. |
| `EntryPriceLimit`, `EvidenceBasedOpportunityRankingPolicy` | Two names that differ only by their case. |
| `ResearchReadinessService` | The executor is already shut down in a `finally`. |
| `Ml01DukascopyExperimentRunner` | The format receives the right type. |

## Out of Scope

- The other alerts, including most of the 28 comparisons with `==`, which are not all reviewed.
- Closing the alerts in SonarQube, and the date from which it counts new code.

## Acceptance Criteria

- [x] The behaviour of Trading OS does not change.
- [x] All the tests and the coverage checks of `trading-core` and `market-intelligence` pass.
