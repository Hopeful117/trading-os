# ADR-108 - Refusals the Trader Can Act On

## Status

Accepted - approved by the human engineer on 2026-12-28 with Story 0267

## Date

2026-12-28

## Related ADRs

- ADR-028 - Risk Domain and deterministic risk evaluation
- ADR-098 - human-authorized execution
- ADR-104 - Trade Plan decision confirmed in a client form

## Context

Each service chose its own format for a refusal, and each page or tool guessed the meaning from the HTTP
status. The same status covers a closed market, a duplicate and a changed plan. Some messages were false,
including for orders and position closes.

## Decision

1. Every refusal that can reach the trader has a stable `code` and a `detail`: one French sentence.
2. It has a `nextStep`:

   | Value | Meaning |
   |---|---|
   | `CORRECT_REQUEST` | Change the request |
   | `RETRY_LATER` | Wait, then send the same request |
   | `ACT_FIRST` | Do something else first, or do not repeat this request |
   | `CHECK_OUTCOME` | Check the outcome of an order or a close before anything else |

3. When a limit is exceeded, the refusal contains the measured value and the limit, as calculated by the
   service.
4. The service that refuses writes the sentence. The site and the MCP Adapter show it and do not rebuild it
   from the HTTP status. They write their own sentence only when no service answered.
5. A lost answer to an order or a close request is never described as a refusal, and never offers to send it
   again before the outcome is checked. A conflict without a `nextStep` counts as a lost answer.
6. Existing fields stay, so that current clients keep working.

## Consequences

- Programs use the `code` and the `nextStep`, never the sentence.
- A sentence never contains a secret, a raw provider answer or the data of another user.
- Services adopt this form progressively, in the parts of Story 0267. Until then, a refusal without a
  `nextStep` keeps its former handling, except for orders and closes.
