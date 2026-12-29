# Story 0261: Review and Decide a Trade Plan in Claude

**Status:** Approved by the human engineer on 2026-12-28
**Primary modules:** `mcp-adapter`, `trading-core`, `gateway`, `trading-os-web`
**Baseline:** `main` at `1d3676a2`

## Goal

The trader reviews one Trade Plan in a form that opens in Claude, accepts or rejects it there, and
reads the risk result in the conversation. The browser is only a visual support for these steps.
Sending the order stays in the Trading OS web interface.

## Context

This is the first step toward validating most of the workflow in Claude. DevLog already does this
for its proposals: its MCP server opens a form in the client (MCP elicitation) and records nothing
without an explicit confirmation.

## Problem

- A plan can only be accepted in the web interface.
- The existing agent approval path cannot replace it, as read in the code at the baseline. The
  approval table of the local database is empty, so it has never been used there.
  - It requires a risk evaluation before the plan is accepted, but the evaluation available to an
    agent requires a plan that is already accepted.
  - It checks the agent's grant with the trading account id, while grants use the broker account id.
  - Its permission, `trade-plan-approval:request`, is missing from the Agents page.

## Decision Included in This Story

ADR-098 rejects a native MCP prompt **for financial authorization**, because such a prompt does not
prove who answered. Approving this Story also approves a new `ADR-104`, limited to this:

1. A form confirmed in the client can record the human decision to accept or reject **one plan**.
2. It never authorizes an execution. ADR-098 is unchanged: a chat message, a plan acceptance or a
   risk result is not an authorization to send an order.
3. The decision is recorded as "confirmed in Claude by agent X", never as an authenticated human.

**Accepted limit.** Trading OS cannot see the form. A program that holds the agent's credential could
claim that a confirmation took place. The worst result is a plan wrongly accepted or rejected, and a
risk calculation. No order can follow without the trader's own action in the web interface.

## Scope

- Add one MCP tool that opens the decision form for one plan version.
- The form shows the values read from Trading OS: account and its execution mode, market, direction,
  order type, quantity, stop loss, take profit, planned risk, expiry and thesis. Text written by an
  AI or the user is shown as a quotation.
- The trader chooses "accept" or "reject". Nothing is selected in advance.
- After an acceptance, Trading OS refreshes account facts that are too old, then evaluates the risk.
  The tool returns the result, the reasons for a refusal, and the link to the plan page.
- Add one agent permission for this action. It is off by default, and the trader grants it per broker
  account in the Agents page.
- Record each decision with its channel, agent, plan version, digest of the values shown and time.
- Show in the web interface that a plan was decided in Claude.

## Out of Scope

- Sending, changing, cancelling or closing an order from Claude.
- Creating a manual plan from Claude. This is the proposed next Story.
- Repairing or removing the existing agent approval path.
- Any change to risk rules, the five-minute limit or the execution switch.
- Reading the take profit back from cTrader.

## Acceptance Criteria

- [x] The form opens in the Claude desktop app and shows the values stored for that plan version.
- [x] Accepting records the decision once, then returns the risk result in the conversation.
- [x] Rejecting records the decision once and starts no risk evaluation.
- [x] Closing the form, submitting without a choice, a timeout, a disconnection or a client without
      forms records nothing. The answer then gives the link to the plan page.
- [x] A plan that changed, expired or was already decided is refused with a clear reason.
- [x] Without the new permission on that exact broker account, the action is refused.
- [x] A plan of another owner is refused without revealing that it exists.
- [x] If the refresh or the risk evaluation fails after an acceptance, the answer says that the plan is
      accepted and the risk is not evaluated. The trader can continue on the plan page.
- [x] No path of this Story creates an execution or calls an order endpoint.
- [x] The web interface shows the decision channel.

## Constraints

- The form text is built from data read by Trading OS. The assistant cannot add to it or replace it.
- Trading Core compares the digest of what was shown with the current plan before recording.
- Trading Core resolves the owner from the agent identity, never from the request.
- The form waits at most four minutes, and never longer than the plan's own expiry.
- The refresh stays a separate step before the evaluation (ADR-087) and follows the existing cTrader
  request limits. The agent receives no general synchronization right.
- The adapter calls only the public Gateway. Risk and decisions stay in the existing services.

## Relevant ADRs

`ADR-041`, `ADR-087`, `ADR-088`, `ADR-090`, `ADR-098`, `ADR-099`, and the new `ADR-104`

## Repository Analysis

- **Form.** The installed MCP library (2.3.0) provides `Context.elicit`. The adapter does not use it yet.
- **Permission.** The agent currently has rights on "FTMO Free cTrader", and none on "FTMO Free Trial
  100K". The trader must add the new permission after installation.
- **Decision.** Market Intelligence stores the decision with the owner as actor. The channel and the
  agent need their own audit record in Trading Core, so one migration (`V72`) is expected.
- **Risk.** The existing agent evaluation works on an accepted plan, so it can follow the decision.

## Validation

- MCP Adapter, Trading Core, Gateway and frontend tests, production build, `git diff --check`.
- In the real Claude desktop app, with execution disabled: one acceptance, one rejection, one closed
  form, and one answer given after more than 20 seconds.

## Analysis

- **Form.** Trading Core creates a form record with the digest of the values shown (migration `V72`).
  The answer refers to this record, so it can be used once and only before its end time.
- **Two client protocols.** Older MCP clients answer during the tool call. Clients of the 2026-07-28
  protocol answer in a second call, and the adapter then reads the plan again. Both are supported and
  tested. The end time is part of the form text, so an old answer cannot be reused for a new form.
- **Unknown result.** If the answer was sent but no result came back, the tool says that the result is
  unknown and gives the plan page. It does not send the decision again.
- **Permission.** The Agents page always used the first broker account linked to the agent. It now lets
  the trader choose the account, which is needed for "FTMO Free Trial 100K".
- **Links.** The adapter's default web address was the development port 4200. It is now 17085, the port
  served by Docker Compose. `TRADING_OS_WEB_URL` still overrides it.
- **Gateway.** The existing agent and trade-plan routes already cover the new paths.

## Validation Results

- Trading Core: 1,179 tests pass. Gateway: 61. MCP Adapter: 73. Frontend: 669, and the production
  build passes. `git diff --check` is clean.
- After installation, the first real call failed: the name of the new permission has 36 characters and
  the database accepted 32. The permission could not be granted, and nothing was recorded. Migration
  `V73` widens the two columns. A test now stores and checks every permission that applies to a
  broker account.
- **Real trial on 2026-12-28,** on "FTMO Free Trial 100K" with execution disabled, in an ordinary Code
  session of the Claude desktop app. The trader confirmed that the forms showed the values of the two
  plans, then accepted one and rejected the other. Each decision was recorded once. The risk was
  evaluated only for the accepted plan, and no execution was created.
- **Known limit.** The form cannot open in a project thread: the application cancels it because the
  session is not on screen. The tool recorded nothing and gave the link to the plan page.
- **Not tried for real:** a form closed by the trader, and an answer after more than 20 seconds. Both
  are covered by automated tests only.
- After the trial, the plan page did not show the risk result already computed. It now reads the last
  official evaluation of that plan version
  (`GET /api/v1/trade-plans/{planId}/versions/{version}/risk-evaluations/latest`, for the signed-in
  trader only). This was information only until 2026-12-29. A
  plan version is linked to one approval, so a second one could never be executed. The page now continues with
  the stored approval, and the risk is checked again just before the order is sent (ADR-041).
