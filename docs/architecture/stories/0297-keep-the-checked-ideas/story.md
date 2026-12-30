# Story 0297: Keep the Ideas That We Check, and What Happened Next

**Status:** Approved on 2026-12-30, developed, waiting for the review and for the installation
**Modules:** `market-intelligence`, `mcp-adapter`
**Relevant ADRs:** ADR-038 and ADR-101 (the human decides). ADR-114, new, because the check of an idea stored nothing before

## Goal

Know if our own ideas are good: those of Ludo, and those of Claude. Also the ideas that never became a trade.

## Problem

- Trade Plans and the results of executed trades are already kept.
- An idea that we only check in Claude is lost. If we drop it, nobody knows if this was a good choice.
- Claude cannot be judged fairly on old prices, because it may already know what happened. Only ideas written before the result count.

So each week without a record is lost.

## Scope

1. **Keep the idea.** Each successful `check_trade_idea` keeps the market, the direction, the entry, the stop, the targets, the current price,
   the usual spread ahead, and who had the idea: `TRADER` or `CLAUDE`.
2. **Measure the result.** Later, a job reads the finished candles and writes the result once: stop, first target, closed after 24 hours,
   entry never reached, or not measurable. The result is in R, where 1 R is the amount risked.
3. **Read them back.** A new tool lists the ideas with their results, and the number and average for each origin.

## Out of Scope

- Any advice, score, block or change of a plan, a risk result or an order.
- A page on the site, and the money or account of the trader.
- An LLM called by Trading OS itself. Claude in the conversation is enough for this step.
- The comparison with luck. It comes in a next story, when there are enough ideas.

## Rules Fixed in Advance

- An idea is never changed or deleted. If the same market and direction are checked again within one hour, only the last idea counts, and
  the first ones are shown as revised.
- An idea lasts 24 hours at most and ends before the weekend. A limit order has these 24 hours to be reached.
- When the stop and the target are in the same candle, the loss is kept, as in the test bench.
- The spread is counted. Commissions and overnight fees are not, and the answer says so.
- Under 30 finished ideas for an origin, the tool gives no average, only the list. After that, it still says that luck is possible.

## Acceptance Criteria

- [x] A failure to keep an idea never prevents its check.
- [x] The result of an idea uses only candles that start after it, and is always the same for the same candles.
- [x] A missing candle gives "not measurable", never an invented result.
- [ ] Claude says who had the idea. If this is not clear, it asks or uses `TRADER`.
- [x] Nothing about an account, a quantity or an amount of money is kept.

## Validation

Tests of Market Intelligence and of the MCP adapter, the migration on PostgreSQL, then one real idea followed for 24 hours on the installation.

## Implementation Notes

- **Author.** `check_trade_idea` has a new field, `idea_from`. The site does not send an author, so its checks are not kept.
- **Prices.** Candles of one minute, from the first full minute after the check. They are BID: a purchase enters one spread higher, and a sale
  closes one spread higher. The spread is the one of the check. So a sale kept during the daily pause can look better than it was.
- **Limit order.** In the candle of the entry, the stop counts but the target does not, because it may have come before the entry.
- **Missing candle.** A calm minute can have no candle. A hole of more than 15 minutes before the result gives "not measurable".
- **Old price.** Without a price from the last two minutes, the idea is kept but not measured.
- **Timing.** The result comes about 30 minutes after the end of the idea. Without an answer from the provider, Trading OS tries for 7 days.
- **Migration.** V35. Stories 0291 and 0293 are not merged and take the next numbers.
