# Investigation: What the Trader Reads When Trading OS Refuses or Fails

**Status:** Complete on 2026-12-28
**Baseline:** `main` at `5ce5e0ca`
**Covers:** `trading-os-web`, the MCP tools used in Claude, and the services and broker answers behind them

## Answer

Most refusals are correct, but their reason is lost or replaced before the trader reads it. In a few cases
the message is false, and it can lead to a wrong action on an order or a position. Those cases come first.

Method: **Run** means that the behavior was reproduced. **Read** means that it comes from reading the code.
Nothing was tested against a broker.

## A. False Messages

| # | What happens | What the trader reads | Evidence |
|---|---|---|---|
| A1 | Closing a position fails without a clear answer (timeout, service down, conflict) | "Rejetée". The close may have reached the broker | Read: `positions.ts`, `error:` of the close request sets `REJECTED` for every failure |
| A2 | An order is refused because the market is closed or its state is too old | "This trade plan changed. Reload it before trying again." | Read: `BrokerSubmissionStep` throws without a code, `ExecutionExceptionHandler` answers 409, `tradeFlowErrorMessage` turns every unknown 409 into this sentence |
| A3 | The answer to an order submission is lost | "Unable to load trade plan", "Trading services are temporarily unavailable. Try again later." and a "Retry action" button | Read: `plan-page.html`, one title for every failure. A database constraint prevents a second execution of the same plan version, but the message says nothing about checking the first one |
| A4 | Wrong password when approving an execution authorization | The trader is signed out: "Session expirée" | Read: the service answers 401 `STEP_UP_AUTHENTICATION_FAILED`, and `auth-interceptor.ts` removes the token on every 401 |
| A5 | Broker Service has an internal failure on a route used by the Accounts page | The trader is signed out: "Session expirée" | Run: a test controller that throws answers 401 with an empty body. Read: the site then removes the token. Trading Core had the same defect, corrected in `2595d8c` |
| A6 | Any refusal with status 403 | A full error page, "Accès refusé". The page and the reason are lost | Read: `auth-interceptor.ts`. The 403 sentences of `trade-flow-error.ts` are replaced by that page |

## B. Lost Reasons

| # | What happens | Evidence |
|---|---|---|
| B1 | A risk refusal shows `maximum-exposure`, without the value or the limit. Risk Domain gives both | Read: `ClientDecisionService.reasons` removes them for Claude. `plan-page.html` receives them and does not show them |
| B2 | In Claude, a refusal whose text is in `message` or `error` becomes "Gateway request failed" | Run: `_http_error` reads only `detail` |
| B3 | In Claude, an answer without a code gets an invented one: 404 becomes `ACCOUNT_ACCESS_DENIED`, 409 `ACCOUNT_FACTS_INCOMPLETE`, 422 and 429 `INTERNAL_ERROR` | Run |
| B4 | In Claude, every HTTP error gives the next step "Retry only when the error is marked retryable." A synchronization to repeat in two minutes is marked not retryable | Run |
| B5 | In the agent and authorization endpoints, 67 codes are sent with the code itself as the sentence, for example `STOP_LOSS_ON_WRONG_SIDE` | Read: `AgentOperationException` with two arguments |
| B6 | An order rejected by the broker shows "Order rejected by broker", whatever reason code Broker Service returned | Read: `ExecutionDto.mapFailureReason` |
| B7 | The reason given by Market Intelligence is searched under `message`, but it is sent under `error` | Read: `OpportunityTradePlanOrchestrationService`, `MarketIntelligenceExceptionHandler` |
| B8 | A second close request for the same position is an internal error instead of a conflict | Read: `PositionCloseConflictException` has no handler |
| B9 | Approving a plan or an authorization can fail with no message or a general one | Read: `approval-page.ts` has no error handling on the decision. `execution-authorization-page.ts` reads `message`, the service sends `detail` |
| B10 | 50 of the 74 `catchError` calls of the pages ignore the error they receive | Read. Some are correct, for optional data |

## C. Mixed Forms

- **Four response formats.** Text is in `detail`, `message`, `error`, or a plain string. Some have no code.
- **Two languages.** Accounts, Agents, Positions, Challenges and Dashboard are in French. Their service
  messages can be English, for example "Broker rejected the credentials". The plan, opportunity, market and
  research pages are in English.
- **Separate lists of sentences** for the same codes in `trade-flow-error.ts`, `accounts.ts` and
  `account-risk-policy.ts`.

## Cause

There is no common rule for a refusal. Each service chooses its format, and each page or tool guesses the
meaning from the HTTP status. The status is too general for that: 409 covers a closed market, a recent
synchronization, a duplicate and a changed plan.

## What Works Already

- Broker Service hides secrets from provider messages, and internal details are not sent to the trader.
- An unknown order outcome recorded by Trading Core is shown as unknown, with the right warning.
- Story 0263 introduced a code with a sentence that names the limit and the largest quantity. It is the
  model to extend.
