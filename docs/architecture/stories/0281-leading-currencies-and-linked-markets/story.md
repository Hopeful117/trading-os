# Story 0281: See Which Currency Leads and Which Markets Move Together

**Status:** Approved and merged on 2026-12-29 (PR 359), waiting for the installation and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `75587baf`, the merge of PR 358 (Story 0280)

## Goal

The trader asks Claude: "Which currency is strong, and which one is weak?" and "Are these two ideas really different?" One
call answers both, with facts calculated from past prices.

## Context

The human engineer asked on 2026-12-29 to continue building tools before the real trial. The next one must help to find an
idea or to prepare a plan, without depending on what the trial may change.

## Why This One First

| Candidate | What it gives | Why now, or not |
|---|---|---|
| **Leading currencies and linked markets** | Where to look, and which ideas repeat each other | Its calculations do not use the distance of 0.5 ATR or the other rules that the trial will judge |
| Plans on indices | Plans on US30, US100, US500 and GER40 | Needs the contracts of the real account |
| On the site | The comparison and the watch on a page | The rules shown may change after the trial |

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **Each market is read alone.** `compare_markets` can say that EUR/USD, GBP/USD and AUD/USD rise. It does not say that the
   dollar falls against everything, which is one idea and not three.
2. **Nothing shows a repeated risk.** Buying EUR/USD and GBP/USD sells the dollar twice. A plan on each one looks separate.
3. **The number is not in Trading OS.** To know it today, the trader compares charts or searches the web.

## Scope

- One read-only operation in Market Intelligence and one MCP tool, `read_market_links`, for two to ten markets.
- **Currencies.** The change of each currency against the average of the others, over the current day, 5 days and 20 days, in
  percent, from the strongest to the weakest.
- **Linked markets.** For each pair of markets, how much their daily moves went together over the last 60 days, from −1
  (opposite) to 1 (together), with the number of days used.
- The pairs at 0.7 or more, or −0.7 or less, are marked as linked. The answer gives them first.
- What was left out and why: a missing market, too few days, or a currency without a usable pair.

**How a currency is measured**

| Rule | Reason |
|---|---|
| Each currency is compared through its pair with the dollar | EUR/USD, GBP/USD, AUD/USD and USD/JPY then give five currencies on the same scale |
| EUR/GBP is not used in the ranking | It is already contained in EUR/USD and GBP/USD, and would count the same move twice |
| At least three currencies are needed | With two, the ranking would only repeat the chart of the pair |
| Gold and indices are not ranked | They are not currencies. They appear in the linked markets only |

## Out of Scope

- A forecast, a signal, a probability, or advice such as "buy the strong one and sell the weak one".
- The positions and the plans of the trader. The tool compares markets, not an account.
- A limit or a refusal in the risk rules for linked positions. It changes a risk decision and needs its own Story.
- A new situation in `compare_markets` or in the watch.
- Interest rates, and the reasons for a move.

## Decisions Included in This Story

- **The periods of 5, 20 and 60 days, and the limit of 0.7.** They are common choices, not measured. The answer says so.
- **At least 40 common days** for a link. Below, the number is not given.
- **One new read for agents,** under the same conditions as `compare_markets`.

## Acceptance Criteria

- [x] With prices invented for the test, the ranking and the links are those calculated by hand.
- [x] When the dollar falls against all the others by the same percentage, it is last and the others are equal.
- [x] The order of the names in a pair does not change the result: USD/JPY rising means that the yen falls.
- [x] Two markets that always move together give 1, and two opposite ones give −1.
- [x] Only the days present in both markets are compared, and their number is given.
- [x] With fewer than three currencies or 40 common days, the answer gives the reason instead of a number.
- [x] One market that cannot be read does not prevent the others from being returned.
- [x] The operation writes nothing, and an agent still cannot call the other analysis endpoints.
- [ ] With the real markets, the trader finds the same order on the cTrader charts.

## Constraints

- The calculation stays in Market Intelligence, and the MCP adapter only passes the result on (ADR-089).
- One request for daily candles for each market, kept until the next hour. The limit of cTrader is 5 requests for past prices
  per second and per connection.
- No migration, no setting and no account data.

## Relevant ADRs

`ADR-020`, `ADR-089`, `ADR-090`

## Repository Analysis

- **Nothing similar exists.** A search for a strength of currencies or a link between markets finds no code in the services.
- **Daily candles.** A market reading already asks for 20 daily candles. This tool needs 61 finished days, so it has its own request.
- **Days.** cTrader gives the start of each daily candle. The comparison uses this start, so a holiday in one market is left
  out for the pair.
- **What limits it today.** Only EUR/USD and US30 are on by default. The ranking needs GBP/USD, AUD/USD or USD/JPY too, so
  it becomes useful after Part B of Story 0279. The links work with any two markets.

## Implementation Notes

- **Read:** `GET /api/v1/intelligence/market-links?marketIds=...`, and the MCP tool `read_market_links`.
- **Average of the others.** The moves are added as logarithms, so a rise and the opposite fall have the same size.
- **Periods.** The current day starts at the close of the last finished day. 5 and 20 days include the current day. Each
  period gives the day of its first close.
- **Without a recent price** for one of the ranked pairs, for example on a weekend, all the periods stop at the last finished
  day. The answer says it in `until`.
- **A market is left out as old** when its last finished day closed more than 4 days ago.
- **Two markets with the same name** are shown with their provider.
- **Time limit.** The answer comes after 25 seconds at most, as in `compare_markets`. The code that reads several markets in
  time is now shared by both.

## Validation

- Tests of Market Intelligence and of the MCP adapter, including the agent allow-list.
- Result: 1,286 tests of Market Intelligence were run. 1,284 passed, and the two others need Docker, so they are run by the
  CI. The 117 tests of the MCP adapter passed. No real price was read.
- After installation: compare the ranking and three links with the cTrader charts, and note the duration for ten markets.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 8 | Leading currencies and linked markets | This Story |
| 9 | Warn when a new plan repeats an open position | To write. It would use these links and the positions of the account |
| 5 | Plans on indices | After Part B of Story 0279 |
| 7 | On the site | After the real trial |
