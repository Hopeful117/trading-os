# Story 0306: Each Idea Keeps Its Context

**Status:** Approved on 2026-12-30, developed, waiting for the review and for the installation
**Module:** `market-intelligence`, `mcp-adapter` (description of the tool only)
**Relevant ADRs:** ADR-114, ADR-115. No new ADR expected

## Goal

When the service proposes an idea, say what is around it, and keep it. Later, we can learn which ideas to skip.

## Problem

An idea holds only the numbers of its rule. It does not say if a major announcement comes during its life, or if it goes against the trend.
This context cannot always be rebuilt later: the calendar and the forecast are read at one moment.

## Scope

With each new idea, keep these facts, when they can be read:

1. The number of announcements of high importance for its two currencies before its end, and the hours until the first one.
2. The trend on four hours and on one hour: with the idea, against it, or none.
3. The chances that the stop and the target are touched in about four hours.

`get_trade_ideas` gives them, and Claude tells them with the idea.

## Out of Scope

- Skipping, ranking or changing an idea because of its context. The rule stays the same.
- Machine learning. It needs many finished ideas first.
- An order, a plan or a notification.

## Rules Fixed in Advance

- A part that cannot be read is absent, never guessed. It never blocks the idea.
- The context is written once, with the idea, and never changed.
- No conclusion is drawn from it before at least 30 finished ideas in each compared group.

## Acceptance Criteria

- [x] An idea is kept when the calendar, the reading or the forecast fails.
- [x] A missing calendar is not shown as "no announcement". A currency that is not covered is said.
- [x] The same rule gives the same ideas as before.
- [x] No migration is needed.

## Validation

Tests of Market Intelligence and of the MCP adapter, then a first real idea read in Claude.

## Implementation Notes

- **Number.** Approved as Story 0305. Renumbered because another story took this number first.
- **Storage.** The context is kept with the facts of the rule, under names that start with `context.`, and shown apart. No migration.
- **Announcements.** High importance only, from now to the end of the idea. With only the day, every announcement of those days counts.
  Without any covered currency, no count is given.
- **Track record.** `chancesTrackRecord`: 1 better than usual, 0 not verified yet, -1 not better than usual.
