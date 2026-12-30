# Story 0296: A First Machine Learning Filter for the Plan Rules

**Status:** Developed. Started on the coordinator's choice on 2026-12-30, after the human engineer asked to continue the predictive work.
The human engineer approves the story with the review of the pull request
**Module:** `research/ml`, offline. No service changes
**Relevant ADRs:** ADR-038 and ADR-101 (the human decides). No new ADR is expected

## Goal

A simple rule gives many trades. Learn from the past which ones to skip, and measure honestly if this makes money after costs.

## First Study

This is the result of the delivered tool. On Dukascopy prices from October 2025 to July 2026, a simple model learned from the past trades only, then chose among the next ones.

| Trades | Taken | Average after costs |
|---|---|---|
| All, wide stop | 1,056 | -0.02 R |
| Kept by the model, wide stop | 531 | -0.08 R |
| All, near stop | 1,366 | -0.02 R |
| Kept by the model, near stop | 586 | -0.06 R |

With these ten months, the model does not help. A model that learns from mixed-up market data does as well 99 % of the time with the wide stop, and 47 % with the near one.

Invented trades with a known advantage show what more data can change. The number is the chance to find the advantage:

| Advantage hidden in the trades | One filter for each rule, 5 years | One filter for all ideas, 5 years |
|---|---|---|
| None | 0 % | 0 % |
| 0.2 R | 2 % | 56 % |
| 0.3 R | 37 % | 100 % |

The invented trades are independent. Real ones often happen together, so the real chances are lower. Choice: one filter shared by all the ideas.

## Scope

1. `plan_bench filter` trains one simple model on the trades of the seven ideas, and keeps those with an expected gain above zero.
2. It always learns from earlier weeks and is judged on later ones, month after month.
3. The model sees at most ten facts known at the entry: hour, volatility, recent moves, distance from the average, size of the last day.
4. The result is compared with taking every trade, and with a model that learned from mixed-up market data.
5. The journal counts each filter as one more attempt, together with the 42 rules.

## Out of Scope

- A complex model (trees, neural network), an LLM, and news. They need a first proof that something can be learned.
- A service, a page, a signal during trading, and enabling a strategy.
- The prices of October to December 2026, and the final part of the bench.

## Rules Fixed in Advance

- One model, a ridge regression, with fixed settings. No search for better settings.
- Two filters only: one for the near stop (1.5 ATR) and one for the wide stop (3 ATR), both with a target of 2 R.
- The filter is worth a final check only if the kept trades have a proven gain after costs, and if it beats mixed-up data 95 times out of 100.
- The verdict waits for the long cTrader history. The result on ten months only proves that the tool works.

## Acceptance Criteria

- [x] On random prices, the filter announces an advantage at most 5 times out of 100. Seen: 13 out of 300, with the gain alone. The
      comparison with mixed-up data can only lower this number.
- [x] It finds an advantage hidden in invented prices.
- [x] Changing the later prices never changes an earlier decision.
- [x] The same prices always give the same result.
- [x] The result on the long cTrader history is written, also when it is bad.

## Result on the Long History

Run on 2026-12-30, on the same prices as Story 0294, from January 2021 to June 2026. **The filter does not help.**

| Stop | Kept trades | With the filter | Without | Mixed-up data does as well |
|---|---|---|---|---|
| 1.5 ATR | 4,372 of 16,108 | -0.04 R [-0.09 ; +0.01] | -0.06 R | 59 % of the time |
| 3 ATR | 5,304 of 12,270 | -0.01 R [-0.05 ; +0.02] | -0.01 R | 18 % of the time |

So the lack of prices was not the reason of the first result. These nine facts do not separate the good trades from the bad ones.

## Implementation Notes

- **Learning.** The model starts after 16 weeks, then decides for 4 weeks at a time. It learns only from trades that were closed before.
- **Mixed-up data.** The facts are exchanged between trades of the same idea, 200 times. So the choice of a good idea is not counted as a
  merit of the facts.
- **Attempts.** The two filters are in the journal, which now counts 44 attempts. Before this story, a separate filter for each idea was also
  explored on the same ten months. It showed nothing either and is not in the journal. The long history is needed for this reason too.
- **Final check.** `judge` accepts rules only. The final check of a filter needs a new story, if one ever deserves it.
