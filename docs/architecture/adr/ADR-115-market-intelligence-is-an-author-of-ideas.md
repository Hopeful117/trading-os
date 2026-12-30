# ADR-115 - Market Intelligence Is an Author of Trade Ideas

## Status

Proposed - accepted by the human engineer with the merge of Story 0298

## Date

2026-12-30

## Related ADRs

- ADR-034 to ADR-036 - strategy definitions, matches and governance
- ADR-038 and ADR-101 - only the human decides on the validation of a strategy
- ADR-089 and ADR-090 - MCP responsibility boundary, agent identity and permissions
- ADR-114 - checked ideas are kept with their results

## Context

The human engineer wants the trade ideas to come from Market Intelligence. Claude is the assistant and the interface. Until now, the
service gave a direction, and the stop came from a fixed percentage. On past prices, its present ideas showed no advantage.

## Decision

1. Market Intelligence produces complete ideas: market, direction, entry, stop, target and end. A fixed rule gives them, from finished
   candles only. The same candles always give the same idea.
2. A rule has a name with a version, no setting, and the same code logic as in the test bench of `research/ml`. A change needs a new name.
3. Each rule carries the result of its past test, and is used only on the markets of this test.
4. The ideas are kept with those of ADR-114 and measured by the same code. They have the author `MARKET_INTELLIGENCE` and no owner, because
   they hold public prices only. Every authenticated trader can read them. Nobody can write under this name through the API.
5. Every rule is "not proven". Only a decision of the human engineer, in a later story, can change this. A result never does.
6. An idea creates no opportunity, plan, approval or order, and never changes a risk result.
7. Claude presents the ideas and does not replace a missing one.

## Consequences

- This is a second path beside the strategies of ADR-034, which stay unchanged. If a rule proves useful, a later story decides how it
  becomes a strategy that can lead to a Trade Plan, and what happens to the present ones.
- A new rule needs its past test and its own story.
- The records are kept without a time limit.
