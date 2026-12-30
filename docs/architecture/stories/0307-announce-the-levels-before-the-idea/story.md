# Story 0307: Announce the Levels Before the Idea

**Status:** Developed. It follows the second axis given by the human engineer on 2026-12-30: research tools to anticipate the market,
not only to react. The human engineer approves the story with the review of the pull request
**Modules:** `market-intelligence`, `mcp-adapter` (description of the tool only)
**Relevant ADRs:** ADR-114, ADR-115. No new ADR

## Goal

Know before the candle ends what would give an idea.

## Problem

The service only speaks after the fact: an idea appears once the price has already closed outside the last day. But before that close,
the rule already knows if the day is quiet, and which two prices count.

## Scope

After each hourly look, when no idea is open and the next candle can give one, `lastLooks` gives: the end of that candle, the price
above which it would be a purchase, and the price below which it would be a sale.

## Out of Scope

- A pending order, a notification, or the stop and the target before the close.
- Any change of the rule.

## Rules Fixed in Advance

- The levels are those of the rule itself: on the same candles, a close beyond a level gives a signal, and nothing else does.
- Nothing is announced during an open idea, before the daily pause, near the weekend, or with old or missing candles.
- A level passed and left before the close gives nothing. Claude says so and never proposes a pending order.

## Acceptance Criteria

- [x] For every hour of a file of invented prices, the announced levels and the signal agree.
- [x] Levels of a finished candle are not shown.
- [x] No migration.

## Validation

Tests of Market Intelligence and of the MCP adapter, then a real announcement read in Claude.
