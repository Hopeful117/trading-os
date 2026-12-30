# Story 0313: Review of My Trades, From the Idea to the Real Result

**Status:** Developed. Approved by the human engineer on 2026-12-30
**Modules:** `trading-core`, `market-intelligence`, `mcp-adapter`, `trading-os-web`
**Baseline:** `main` at `38adada`
**Relevant ADRs:** ADR-105 (plan prepared by an agent), ADR-114, ADR-115. ADR-119, see below

## Goal

Read in one place what each trade really gave, compared with the idea behind it, and what became of the ideas that were dropped.

## Problem

Found by reading the code at the baseline. Nothing was run on the installation.

1. **The real result of a LIVE order is never attached to its plan.** The record of the order is created without its trade, and nothing
   adds it later. "Trade History" should therefore show "Result unavailable" for every cTrader order.
2. **The result excludes the costs.** The closed trade keeps the gross result. cTrader gives the commission and the overnight fee of
   each deal, but they are not kept with the trade.
3. **Nothing says which idea led to a plan.** `check_trade_idea` keeps the idea but does not return its identifier.
4. **It cannot be repaired late.** Trading OS reads the cTrader deals of the last 7 days only. An older trade cannot be completed.

## Scope

1. **Attach the trade to its order.** At each synchronization, the opening deal gives both the order and the position. This exact link
   is kept. Trades of the last 7 days at the installation are attached too.
2. **Keep the costs.** The commissions and overnight fees of all the deals of the position are kept with the trade.
3. **Attach the idea to the plan.** `check_trade_idea` returns the identifier of the idea, and `prepare_trade_plan` accepts it. This
   also works with an idea of Market Intelligence.
4. **A page "Mon bilan"** in the menu, under "Trading", for one account and one period:
   - each closed trade: net result in money and in R, where 1 R is the risk of the plan;
   - when it has an idea: the result of the idea, then the difference in three parts: entry price, costs, and the rest (exit, stop,
     size);
   - the ideas without a trade, with what they would have given: no plan, or a plan that was not sent.

## Out of Scope

- An advice, a score of the trader, or a change of a risk rule, a plan or an order.
- A link guessed from the market and the hour, or added after the order.
- A plan written on the site: it is in the review, marked "no linked idea".
- Trades older than the 7 days, except those already complete. They are shown as incomplete.
- A tool to read the review in Claude. It can come later.

## Rules Fixed in Advance

- The idea is given before the plan exists. It can never be added or changed when the result is known.
- The idea must belong to the trader or to Market Intelligence, with the same market and the same direction. Otherwise the plan is
  refused with a clear reason.
- A missing cost, price or trade is shown as missing. It is never replaced by zero, and the trade then has no net result in R.
- The result of an idea stops after 24 hours and does not include commissions. The page says so next to the comparison.
- The three parts always add up to the exact difference. The last one is a remainder and is named so.
- The page gives the number of trades and their total. Under 30 closed trades, it gives no average and no success rate.
- A PAPER account is never mixed with a LIVE one.

## Decision to Accept With This Story: ADR-119

1. Trading Core keeps the link between the idea and the plan, because it owns the plans and the results.
2. Market Intelligence still knows no account, quantity or money (ADR-114). It only answers if an idea exists and what it gave.
3. The review is a reading. It is not evidence for a strategy and never enters a risk decision.

## Acceptance Criteria

- [ ] A cTrader trade opened from a plan and closed shows its net result, equal to the one of cTrader. Tested with invented deals;
      the comparison with cTrader is done after the installation.
- [x] A position closed in several parts, or directly in cTrader, is complete too.
- [x] Two positions on the same market at the same time are never exchanged.
- [x] The same synchronization done twice changes nothing.
- [x] A plan request without an idea works as before, also when it is a retry of an old request.
- [x] An idea of another trader is refused, without saying that it exists.
- [x] If Market Intelligence does not answer, the real results stay visible.
- [x] "Trade History" shows the result of the attached trades.
- [x] The page is readable on a phone and on a computer.

## Repository Analysis

- `ExecutionFinalizationStep` gives a trade to `TradeOutcomeService` for PAPER only. `TradeOutcome.tradeId` exists already.
- `BrokerDealSnapshotV2Dto` has `filledOrderReference`, `providerPositionReference`, `fee` and `swap`. `LiveOrderFillService` already
  finds the order from the first one, and `Trade.brokerPositionReference` holds the second one.
- `AgentPlanPreparationDtos.Request` already has fields absent from the digest when unused. The identifier of the idea does the same.
- One migration in Trading Core, none expected in Market Intelligence.

## Validation

Tests of the four modules, the migration on PostgreSQL, a check of the page in a browser with test data. After the installation, compare
one closed trade with cTrader. No order is placed for this test.

## Implementation Notes

- The deals are kept in a new table, `broker_deal`, one row for each deal, instead of two totals on the trade. A total could not say if
  a deal is missing. The costs are complete only when the closed quantity equals the opened quantity.
- **Limit found during the development.** cTrader takes a conversion fee when the market is not quoted in the currency of the account,
  such as USD/JPY on an account in USD. Broker Service does not read this fee. The page shows the known costs of such a trade, and says
  that its net result is unknown.
- A position opened by several orders has no result in R, because it has no single planned risk.
- 1 R of price is the distance from the reference price of the plan to its stop, as for the planned risk.
- An idea replaced by a better one within the hour is not listed, unless a plan used it (ADR-114).
- A PAPER account has its own review. Its costs are the simulated fees of the two orders.
- The migration is V84 in Trading Core. Market Intelligence gets two reads for Trading Core only, and no migration.
