# Story 0267: Errors the Trader Can Understand and Act On

**Status:** Approved by the human engineer on 2026-12-28. Part 1 merged (PR 336). Part 2 merged (PR 337) and tried. Part 3 merged (PR 338). Part 4 merged (PR 339)
**Primary modules:** `trading-core`, `broker-service`, `mcp-adapter`, `trading-os-web`
**Also changed:** `market-intelligence` and `market-data`, for the format of their refusals only
**Baseline:** `main` at `5ce5e0ca`
**Replaces:** the first draft of Story 0267, limited to the risk evaluation. It is now part 2.

## Goal

When Trading OS refuses or fails, the trader reads in French, on the site and in Claude, what happened, why,
and what to do next.

## Context

A plan was refused with `maximum-exposure` only, and a database check was needed to understand it. The
[investigation](investigation.md) shows that this is general, and that some messages are false.

## Problem

- Some messages are false. A close request without an answer is shown as "Rejetée", and an order refused
  because the market is closed is shown as a changed plan.
- The reason and the values exist in the services, but are lost before they reach the trader.
- Each page and tool guesses the meaning from the HTTP status, and the languages are mixed.

## Decision Included in This Story

Approving this Story also approves a new
[`ADR-108`](../../adr/ADR-108-refusals-the-trader-can-act-on.md), limited to this:

1. Every refusal that can reach the trader has a stable `code` and a `detail`: one French sentence.
2. It says what to do with one of four values: correct the request, wait and try again, do something else
   first (for example reconnect the account), or check the outcome before anything else.
3. When a limit is exceeded, it contains the measured value and the limit, as calculated by the service.
4. The service that refuses writes the sentence. The site and the MCP Adapter show it and do not rebuild it
   from the HTTP status. They write their own sentence only when no service answered.
5. A lost answer to an order or a close request is never described as a refusal, and never offers to send it
   again before the outcome is checked.
6. Existing fields stay, so that current clients keep working.

## Scope

Four parts, each with its own pull request, in this order. Each one is useful alone.

### Part 1: No More False Messages

- A close request without a clear answer is shown as uncertain, with the instruction to check the position.
- A lost answer to an order submission says that the outcome is unknown and offers to check it.
- A closed market, or a market state that is too old, is named as the reason.
- The title of an error names the action that failed, not the loading of the plan.
- A wrong password at an authorization stays on the page and does not sign the trader out.
- An internal failure of Broker Service is a failure, not an expired session.
- A refused action keeps the trader on the page, with its reason.

### Part 2: Risk Refusals and Claude

- A risk refusal or warning gives the measured value and the limit, in Claude and on the plan page. Example:
  "Valeur totale des positions : 213,5 % du capital, limite 200 %".
- The four limits have the names of the Accounts page:

| Rule | Name | Percentage of |
|---|---|---|
| `MAX_POSITION_RISK` | Perte par position | the balance |
| `MAX_EXPOSURE` | Valeur totale des positions | the equity |
| `DAILY_DRAWDOWN` | Perte par jour | the balance at the start of the day |
| `MAX_TOTAL_DRAWDOWN` | Perte totale | the starting balance |

- Claude receives the reason of every refusal of its tools, and a next step that fits it. No code is invented.
- Added on 2026-12-28 with the approval of the human engineer, for the Positions page:
  - A cTrader account without an open position shows the time of the last synchronization and asks to check in
    cTrader. It never says that no position is open now. A late synchronization is shown as a warning.
  - An account linked to no broker account says so, instead of "temporarily unavailable".

### Part 3: One Form for Every Refusal

- Apply `ADR-108` to the public refusals of the services, including the reasons of the broker, in French.
- Replace the separate lists of sentences of the site with one shared way to show an error.

### Part 4: Silent Failures

- Review the 50 places that ignore an error. A failed action always shows its reason. Missing optional data is
  shown as unavailable, never as empty or zero.

## Out of Scope

- Changing a risk rule, a limit, a calculation, an order or the reconciliation.
- Translating the rest of the English pages. Their error messages will be in French before the pages are.
- Technical logs, alerts and monitoring.
- Automatic retries.

## Acceptance Criteria

Part 1:

- [ ] After a timeout or a service failure, a close request is never shown as "Rejetée".
- [ ] After a lost answer to an order, no button sends an order before the outcome is checked.
- [ ] With a closed market, the message says so and does not mention a changed plan.
- [ ] A wrong password, or a failure of Broker Service, does not end the session. An expired session still does.

Part 2:

- [ ] Claude and the plan page show the same sentence for the same evaluation, with the value and the limit.
- [ ] Rounding never shows a value above the limit as equal to it.
- [ ] A reason without values keeps its code, and nothing is invented. Older evaluations are readable too.
- [ ] No tool answers "Gateway request failed" when the service gave a reason.
- [ ] A synchronization to repeat later is not described as a definitive refusal.
- [ ] The Positions page gives the time of an old synchronization without a position, and warns when it is late.
- [ ] An account linked to no broker account is not described as a temporary failure.

Part 3:

- [ ] Every public refusal code has a French sentence and a next step. A test fails when one is missing.
- [ ] A broker rejection shows its known reason. An unknown reason is shown as unknown, with its code.

Part 4:

- [ ] Every action of the site shows a message when it fails.

All parts:

- [ ] No sentence contains a secret, a token, a raw provider answer or the data of another user.
- [ ] No risk result, order or execution state changes.

## Constraints

- Values come from the service or the stored result. Neither Claude nor the site calculates them again.
- Codes stay stable. Programs use the code, never the sentence.
- An ambiguous broker answer stays unknown and goes to reconciliation.
- Refusals do not reveal whether a resource of another user exists.

## Relevant ADRs

`ADR-028`, `ADR-090`, `ADR-098`, `ADR-104`, `ADR-105`, `ADR-107`, and the new `ADR-108`.

## Repository Analysis

- **Part 1:** `positions.ts`, `plan-page`, `trade-flow-error.ts` and `auth-interceptor.ts` on the site.
  `BrokerSubmissionStep` and `ExecutionExceptionHandler` need a code for the market state.
  `BrokerSecurityConfiguration` needs the correction already made in Trading Core.
- **Part 2:** `ThresholdRuleSupport` already gives `current` and `maximum`. `ClientDecisionService.reasons`
  must keep them. `client.py` must read the three existing text fields and stop inventing codes.
- **Part 3:** about 20 exception handlers in four services. `AgentOperationException` already accepts a code
  and a sentence.
- No database migration and no new Gateway route are expected.
- The step-up password refusal can keep its status 401 if the site recognizes its code.

## Validation

- Tests of the changed modules, frontend production build, `git diff --check`.
- Part 1: automated tests for lost answers, a closed market, a wrong password and a Broker Service failure. No
  real order is needed.
- Part 2: on "FTMO Free Trial 100K" with execution disabled, one plan of 200,000 units of EUR/USD refused by the
  evaluation. Compare Claude, the plan page and the database. The MCP Adapter change needs a new Claude session.
- The trader reads the messages in the built-in browser before each merge.

## Trial of Part 2 (2026-12-28)

- Plan `95f153bf-b477-3c36-88a7-eb1da308f4c9`, version 2: EUR/USD LONG, 200,000 units, stop 1.064, evaluated at
  21:11:23 UTC with `TRADING_OS_CFD_RISK` 1.0.0. Order execution was disabled.
- Result: `REJECTED`, with the single reason `MAX_EXPOSURE` and no warning. The stored value is 2.133445973…, the
  limit is 2.0. The three other limits are respected.
- Claude, the plan page and the database give the same sentence: "Valeur totale des positions : 213,34 % du
  capital, limite 200 %".
- No execution intent and no execution authorization exist for this plan. The Positions page was checked for both
  accounts.
- Not seen in real use: a risk warning, a limit reached exactly, and the orange alert for a late synchronization.

## Trial of Part 3 (2026-12-28)

- In Claude, the read of a missing plan returned `APPROVAL_NOT_AUTHORIZED`. Its sentence spoke of asking for an
  approval, which was not the action. The code stays, and the sentence now names the read and its permission.
- The preparation of a plan returned `RECENT_PRICE_UNAVAILABLE`, with its French sentence and `RETRY_LATER`.
