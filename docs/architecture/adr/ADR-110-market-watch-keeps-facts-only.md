# ADR-110 - The Market Watch Keeps Facts Only

## Status

Accepted - by the human engineer on 2026-12-29, with the merge of Story 0280 (PR 358)

## Date

2026-12-29

## Related ADRs

- ADR-033 - active and passive orchestration
- ADR-089 - MCP responsibility boundary
- ADR-090 - agent identity and permissions
- ADR-102 - passive discovery and active investigation

## Context

ADR-102 makes `PassiveScanRun` the way to monitor markets. Each run starts an analysis and can create observations and
opportunities, from a strategy that is not validated and accepts almost any price change.

The trader needs something smaller: to know which situations of `compare_markets` appeared while they were away.

## Decision

1. The market watch is separate from `PassiveScanRun`. It repeats the comparison at regular times and keeps the situations
   that appear, continue and end.
2. It keeps facts only. It never creates an analysis, observation, thesis, opportunity, plan or order.
3. The rules of the situations stay in the comparison. The watch adds only the rule of what is new.
4. A period without a reading is part of the answer. The watch never presents it as a period without a new situation.
5. The trader chooses the markets in the settings, and on the site since ADR-118. An agent can read the watch, but cannot start, stop or change it.
6. The watch sends no message. A client, such as a scheduled task of the Claude app, reads it and tells the trader.

## Consequences

- ADR-102 stays valid for passive scans and their candidates. The watch is not a source of candidates.
- Two mechanisms can read markets regularly. Both are off by default.
- The records are operational history. They are deleted after 30 days, and are not evidence for research or validation.
- A message on the phone would leave Trading OS and needs its own decision.
