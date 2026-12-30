# Story 0294: A Test Bench for Plan Rules

**Status:** Approved on 2026-12-30, developed, waiting for the review and for the cTrader history
**Primary module:** `research/ml`, offline. No service changes
**Baseline:** `main` at `fcd63d33`

## Goal

Answer one question about a rule written in advance (entry, stop, target, duration): "would it have made money after costs, or was
it luck?" Machine learning and an LLM can propose rules later. Both need this judge first.

## First Study

Seven ideas, each with six pairs of stop and target, were fixed before looking at the results: 42 rules. Dukascopy prices of EUR/USD
and GBP/USD from October 2025 to July 2026. 1 R is the amount risked on a trade. This is the result of the delivered tool, for the best
version of each idea:

| Idea | Trades | Average after costs | 95 % interval |
|---|---|---|---|
| Breakout after a quiet day | 150 | +0.12 R | [-0.09 ; +0.34] |
| 24 h breakout with the trend | 136 | +0.10 R | [-0.10 ; +0.31] |
| Fade far from the average | 325 | +0.03 R | [-0.14 ; +0.21] |
| Failed 24 h breakout | 335 | +0.01 R | [-0.13 ; +0.15] |
| London breaks the night | 279 | 0.00 R | [-0.15 ; +0.14] |
| 24 h breakout | 302 | -0.02 R | [-0.13 ; +0.10] |
| Pullback in the trend | 191 | -0.11 R | [-0.29 ; +0.07] |

No rule has a proven advantage. Ten months are too short: they show only an advantage of about 0.2 R or more for each trade. Five years would
show about 0.1 R. The costs are 1.0 pip on EUR/USD and 1.4 pip on GBP/USD for a whole trade.

## Scope

1. An offline command reads the exported candles and a file of fixed rules.
2. It simulates each trade: one position at a time, the loss is kept when the stop and the target are in the same candle, no position
   during the weekend, costs included.
3. It gives a verdict: proven, no advantage, or not enough data.
4. It keeps every attempt, and the verdict takes their number into account.
5. It hides the last part of the prices. A rule is judged on it only once.

## Out of Scope

- Enabling or validating a strategy: ADR-038 and ADR-101 keep this decision for the human engineer.
- A database, a service, a page, machine learning and an LLM.
- The prices of October to December 2026, kept for the final checks of Stories 0291 and 0293.

## Acceptance Criteria

- [x] On random prices without costs, it announces an advantage at most 5 times out of 100. Seen: 9 out of 400. Without the correction for
      the number of rules, it would have been 233 out of 400.
- [x] It finds a known advantage in invented prices.
- [x] The same prices and rules always give the same result, and no decision uses a later price.
- [x] The 42 rules run on the longest cTrader history available, and the result is written, also when it is bad.

## Implementation Notes

- **Verdict.** The trades of one week count together, because they share the same market. The chance of luck is corrected with Holm's
  method for all the rules of the journal, not only those of the run.
- **Entry.** At the first price after the hour that gave the signal. A hole in the prices gives no trade.
- **A stop crossed by a jump** is filled at the next opening price, so a loss can be more than 1 R.
- **Costs.** On 2026-12-30, the prices received from cTrader had an average spread of 0.1 pip on EUR/USD and 0.4 pip on GBP/USD in the
  day. The commission is deduced from four very small orders: 0.5 to 0.7 pip for a whole trade. The costs used here are higher, to leave
  room for fills worse than expected. The exact commission is still to be read in cTrader.
- **Daily pause.** Around 17:00 in New York the average spread was 3 pips on EUR/USD and 17 pips on GBP/USD. No trade starts between 17:00
  and 19:00. A trade that is already open can cross the pause. The candles are BID, so a stop of a sale touched only by a wide spread is
  not seen, and such a rule can look a little better than it is. This limit was added after the first run, and both runs are in the journal.
- **Candles of one hour.** On the prices of the study, hours instead of minutes changed the average of a rule by 0.013 R at most.
- **First check on random prices.** It gave 20 false alarms out of 200. The cause was the invented prices: they moved in large steps and
  jumped over the stops, which created a false gain. With fine steps, the result above was obtained. Real fills worse than the stop are
  not measured, so the costs must be chosen with care.
- **Final part.** From 1 August 2026. It can be used after the final checks of Stories 0291 and 0293, and when it has 26 weeks.

## Result on the Long History

Run on 2026-12-30, on cTrader candles of one hour from January 2021 to June 2026, EUR/USD and GBP/USD, 1,141 to 4,230 trades for each rule.

- **No rule deserves the final check.** 41 of the 42 rules lose money or stay near zero, between -0.14 R and +0.03 R for each trade.
- The best one, a breakout after a quiet day, gives +0.04 R [-0.06 ; +0.14]. This is not different from luck.
- On ten months, the best rule had +0.12 R. This advantage disappeared with more prices.
- **The costs are not the reason.** With costs near the measured ones (0.6 pip on EUR/USD and 0.9 on GBP/USD, instead of 1.0 and 1.4), the
  best rule gives +0.06 R [-0.03 ; +0.16], and still no rule passes.
- The spread of each hour was not used: it is not measured yet on GBP/USD.
- The prices after June 2026 were not used here, so the final part is still new for the rules.

## Next Increments

| Order | Increment | Condition |
|---|---|---|
| 1 | This test bench | |
| 2 | Machine learning that keeps or drops the trades of a simple rule | Several years of prices and hundreds of trades |
| 3 | An LLM that proposes new rules, made of known parts | The bench judges, never the LLM |
| 4 | Follow a rule in real time, without an order | A rule passed the previous steps |

## Relevant ADRs

`ADR-035`, `ADR-038`, `ADR-097`, `ADR-101`

## Validation

Tests of `research/ml`, the 400 random markets, and the run on the prices of the study, kept in `research/ml/plans/journal.jsonl`.
