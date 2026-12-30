# Story 0302: Market Intelligence Proposes Its Own Trade Ideas

**Status:** Approved on 2026-12-30, developed, waiting for the review and for the installation
**Modules:** `market-intelligence`, `mcp-adapter`
**Relevant ADRs:** ADR-114 (ideas kept with their results), ADR-034 to ADR-036 (strategies), ADR-038 and ADR-101 (the human decides), ADR-089 and ADR-090 (agents). ADR-115, new, because the service becomes an author of ideas

## Goal

The trade ideas come from Market Intelligence, not from Claude. Each idea is complete, dated, and followed until its result. Claude reads them and presents them to the user.

## Problem

Today the service gives a direction, not a full idea:

- On Forex, its only strategy accepts any price change over about two days. The real filter is the trend and the momentum.
- The stop is a fixed percentage of the price. It ignores the volatility of the market.
- Nobody knew if these ideas were good. We measured them.

### What the present ideas are worth

The trend, momentum and thesis code of the service was replayed at each hour on past EUR/USD and GBP/USD prices, then judged with the test bench. 1 R is the amount risked.

| Prices | Stop and target | Trades | Result after costs, with its 95 % interval |
|---|---|---|---|
| cTrader, 2021 to June 2026 | 1.5 ATR, 1.5 R, 24 h | 3,055 | -0.09 R [-0.14; -0.05] |
| cTrader, 2021 to June 2026 | 0.5 % of the price, 2 R, 24 h | 1,916 | -0.05 R [-0.09; -0.01] |
| cTrader, 2021 to June 2026 | 0.5 % of the price, 2 R, 96 h | 1,316 | -0.10 R [-0.16; -0.03] |
| cTrader, 2021 to June 2026 | 1 % of the price, 2 R, 96 h | 873 | -0.03 R [-0.09; +0.03] |
| Dukascopy, October 2025 to July 2026 | 1.5 ATR, 1.5 R, 24 h | 426 | -0.11 R [-0.22; +0.01] |
| Dukascopy, October 2025 to July 2026 | 0.5 % of the price, 2 R, 24 h | 269 | +0.03 R [-0.08; +0.13] |
| Dukascopy, October 2025 to July 2026 | 0.5 % of the price, 2 R, 96 h | 164 | +0.04 R [-0.14; +0.23] |
| Dukascopy, October 2025 to July 2026 | 1 % of the price, 2 R, 96 h | 126 | +0.03 R [-0.10; +0.16] |

No line shows an advantage, and three lines on the long history show a small loss. Limits of this measure: cTrader history has hourly candles only, so the momentum used hours instead of 15 minutes and the 15-minute role was absent. The tradeability check was assumed to be good. The stops are examples, not the profile of the user. Costs are 1.0 pip on EUR/USD and 1.4 on GBP/USD. With 0.6 and 0.9 pip, the same three lines remain losses.

## Scope

1. **A producer of ideas.** Three minutes after each hour, Market Intelligence reads the finished hourly candles of the watched markets and runs its rules. A rule gives a buy, a sell or nothing.
2. **One rule to start:** `BREAKOUT_AFTER_A_QUIET_DAY_V1`, exactly as in the test bench. After a quiet day, the price closes outside the last 24 hours. The stop is 1.5 ATR, the target is 3 R, and the idea ends after 24 hours or before the weekend. It was the best of 42 combinations, with about 4 to 5 ideas a week on the two markets. **It is not proven:** +0.04 R [-0.06; +0.14] on 1,261 trades.
3. **The idea is kept and measured** with the calculation of Story 0297, under a new author, `MARKET_INTELLIGENCE`. The user's ideas, those of Claude and those of the service stay separate.
4. **A tool to read them,** `get_trade_ideas`: the ideas still open, the reason of each one in simple facts, the past result of the rule with its interval, and the real results since the start. Claude presents them and can run `check_trade_idea` on one of them.

## Out of Scope

- A new rule, machine learning or an LLM. The producer is made to receive other rules later, one story each.
- An order, a Trade Plan, a position size, or a notification.
- A page on the site.
- A change of the present scans and strategies. They stay as they are until this producer has shown its value.

## Rules Fixed in Advance

- Each idea says "not proven" until the human engineer decides otherwise. No result changes this label automatically.
- One open idea at a time for each rule and market, as in the test bench.
- No idea without fresh and complete candles, without a live price, or during the daily pause. A missed hour is not made up for.
- An idea is never changed. Under 30 finished ideas, no average is given.
- No idea is a normal answer. The tool then says so, and Claude does not replace it with its own idea.
- The rule has no parameter in the settings. A change gives a new name, and its results start again.

## Acceptance Criteria

- [x] On the same candles, the service and the test bench give exactly the same hours and directions.
- [x] The same candles always give the same idea, and only finished candles are used.
- [x] A missing candle or an old price gives no idea, with the reason in the log.
- [x] A restart in the same hour does not create the idea twice.
- [x] The result is measured by the same code as the other ideas.
- [ ] Claude shows the "not proven" label and the past result with each idea.
- [x] No account, quantity or amount of money is kept, and no order or plan is created.

## Validation

Tests of Market Intelligence and of the MCP adapter, the comparison with the test bench on the cTrader history, the migration on PostgreSQL, then the first real ideas read in Claude.

About 4 to 5 ideas a week cannot prove an advantage of this size quickly. The real results first check that the service works live as in the test bench. The search for better rules continues on the past prices.

## Implementation Notes

- **Same rule as the test bench.** On the cTrader candles from January 2021 to June 2026, the service and the bench gave the same answer for every hour: 949 signals on EUR/USD and 942 on GBP/USD. A small file of invented prices keeps this check in the tests.
- **Markets.** Only EUR/USD and GBP/USD, and only when they are in `MARKET_WATCH_MARKETS`. The rule was never tested on another market.
- **Differences with the bench.** The idea is opened about three minutes after the hour, at the live price, with the live spread. The bench uses the first price of the hour and a fixed cost. The commission is not in the real results.
- **End of an idea.** After 24 hours, or one hour before the weekend, as in the bench. Each hour, the service checks if the stop or the target is already reached, so that a new idea can start.
- **Day off.** After a day without prices, the rule waits until its last 25 candles follow each other. The weekend is the only normal hole. The history has 7 longer holes on each market, all on days off.
- **Check in Claude.** `check_trade_idea` accepts an idea of the service without keeping it a second time.
- **No past idea is invented.** After a restart, `lastLooks` is empty until the next hour.
- **Migration.** V38. The ideas of the service are in the table of Story 0297, without an owner.
- **Number.** Approved as Story 0298. Renumbered because another story took this number first.
