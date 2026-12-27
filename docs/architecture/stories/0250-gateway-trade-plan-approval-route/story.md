# Story 0250: Gateway Route for Agent-Requested Plan Approvals

**Status:** Implemented, awaiting pull request review
**Primary module:** `gateway`
**Baseline:** `main` at `ad6211b`

## Goal

A trader can open, approve or reject a trade plan submitted for approval by an
agent, through the public Gateway.

## Problem

The web page `/trade-plan-approvals/:challengeId` calls
`/api/v1/trade-plan-approvals/**`. Trading Core exposes these endpoints, but the
Gateway has no matching route, so the page cannot work.

This does not affect plans the trader accepts on the plan page. Those use
`/api/v1/trade-plans/{id}/versions/{version}/decisions`, which is already routed.
The gap therefore does not block the first cTrader demo order.

## Scope

- Add one Gateway route: `/api/v1/trade-plan-approvals/**` to `trading-core`.
- Add Gateway tests for that route.

## Out of Scope

- Any change to Trading Core, the web application, the MCP Adapter or permissions.
- Any other route. Every other URL called by the web services already has one.
- Execution, cTrader and Kraken.

## Acceptance Criteria

- [x] `GET /{id}`, `POST /{id}/approve` and `POST /{id}/reject` reach Trading Core
      with the path and `Authorization` header unchanged.
- [x] A request without a valid token is refused by the Gateway and never reaches
      Trading Core.
- [x] The existing agent route `/api/v1/agent/trade-plan-approvals` keeps its
      current behavior.
- [x] Existing Gateway tests still pass.

## Security

- The path is not added to the Gateway's public list, so a token stays mandatory.
- Trading Core already refuses agent tokens on this path: its agent allow-list only
  covers `/api/v1/agent/**`. An agent cannot approve its own request.
- Trading Core already limits each approval to its owner.

## Repository Analysis

- Routes: `GatewayRouteConfig.marketRoutes`. The new route follows the form of
  `execution-authorizations`. No existing route pattern covers this path.
- Tests: extend `GatewayExecutionRouteTest` and
  `GatewayDownstreamRoutingIntegrationTest`, which already check forwarding and
  unauthenticated refusal with local stub servers.
- ADR: none needed. The responsibility boundary does not change.

## Validation

- Full Gateway test suite and `git diff --check`, then CI on the pull request.
