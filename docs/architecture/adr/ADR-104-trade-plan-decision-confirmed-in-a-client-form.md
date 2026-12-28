# ADR-104 - Trade Plan Decision Confirmed in a Client Form

## Status

Accepted - approved by the human engineer on 2026-12-28 with Story 0261

## Date

2026-12-28

## Related ADRs

- ADR-087 - account facts are refreshed separately from the risk evaluation
- ADR-090 - agent identity, permissions and delegated authorization
- ADR-098 - human-authorized MCP trading execution

## Context

The trader wants to review and decide Trade Plans in Claude, with the browser as a visual support.
An MCP server can ask the client to show a form (elicitation). ADR-098 rejects such a prompt for
financial authorization, because it does not prove who answered. Accepting a plan is a different
step: it leads to a risk calculation, and no order can follow without a separate action in the web
interface.

## Decision

1. A form confirmed in an agent's client may record the human decision to accept or reject **one
   version of one Trade Plan**.
2. It never authorizes an execution. ADR-098 is unchanged: a chat message, a plan acceptance or a
   risk result is not an authorization to send an order.
3. The decision is recorded as submitted by the agent after a confirmation in its client. It is never
   recorded as the action of an authenticated human.
4. The agent needs the permission `trade-plan-decision:submit-confirmed` on the exact broker account.
   It is not granted by default, and only the trader can grant it.
5. Trading Core owns the form: it supplies the values to show, stores their digest, and compares them
   with the current plan before recording. A form can be answered once, within four minutes and before
   the plan expires.
6. The tool has no argument for the decision. The assistant can open the form but cannot answer it
   through the tool.
7. Without an explicit choice, nothing is recorded.

## Accepted Limit

Trading OS cannot see the form. A program that holds the agent's credential could claim that a
confirmation took place. The worst result is a plan wrongly accepted or rejected, and a risk
calculation. The trader can see on the plan page that a decision came from an agent's client, and can
revoke the permission in the Agents page.

## Alternatives

- **Decide only in the web interface.** Safer about identity, but it keeps every step in the browser.
- **Open a one-time approval page from Claude.** It proves the identity of the trader, but still moves
  each decision to the browser. It remains the required path for an execution (ADR-098).
- **Accept a decision written in the chat.** Rejected: the assistant would interpret the text, and
  nothing would bind it to the values of one plan version.

## Consequences

- Trading Core gains one audit table and two agent endpoints. The Gateway routes do not change.
- Extending this form to another action, above all to an execution, requires a new ADR.
