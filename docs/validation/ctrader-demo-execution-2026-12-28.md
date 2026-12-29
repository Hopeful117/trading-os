# cTrader Demo Execution Runs, 2026-12-28

Status: two orders executed. Three drills remain before §E of the
[V1 Definition of Done](../TRADING_OS_V1_TRADER_DEFINITION_OF_DONE.md) is complete.

This report was written on 2026-12-29 from the notes taken during the runs. The database and cTrader were not
read again for it.

## Environment

- Account: "FTMO Free Trial 100K", a cTrader account with simulated money. In Trading OS its mode is `LIVE`,
  because an external broker is involved.
- Market: EUR/USD CFD. Size: 1,000 units (0.01 lot). Order type: `MARKET`.
- Execution was enabled for each attempt, after the trader agreed, and disabled again afterwards.
- The trader accepted each plan and clicked "Execute Trade" for every attempt. Times are in Paris time.

## Attempts

| Attempt | Result | Sent to cTrader | Cause |
|---|---|---|---|
| 1, 2026-12-27 around 23:36 | Refused: `CTRADER_MARKET_PROTECTION_REFERENCE_REQUIRED` | No | The reference price was not saved with the order. Fixed in PR 317 |
| 2, 2026-12-28 around 00:05 | Refused: `CTRADER_DISTANCE_UNIT_UNAVAILABLE` | No | cTrader gives the unit of the stop distance as a number. Fixed in PR 317 |
| 3, 2026-12-28 at 00:28 | Executed | Yes | |
| 4, 2026-12-28 at 06:16 | Executed | Yes | |

## Executed Orders

| | Order of 00:28 | Order of 06:16 |
|---|---|---|
| Side | Short | Short |
| Entry price | 1.06971 | 1.06856 |
| Stop loss read in cTrader | 1.07214 | 1.07246 |
| Take profit | 1.06214, read in cTrader | Confirmed by the trader in cTrader |
| Exit price | 1.06991 | 1.06852 |
| Result before fees | -0.20 USD | +0.04 USD |
| Fees, both sides | 0.06 USD | 0.06 USD |
| Closed | By the trader, in cTrader | By the trader, in cTrader |

## What the Runs Prove

- **Risk before the order (T0) and at the time of the order (T1)** both complete on a cTrader account.
- **An accepted order is recognised.** Trading OS stored the cTrader order identifier.
- **The position is protected.** The stop loss and the take profit are placed at the planned distance from the
  real entry price.
- **A refusal is visible and safe.** In attempts 1 and 2, the page showed a failure and nothing was sent.
- **Fills, fees and closed trades are recorded.** For the first order, this needed Stories 0258 and 0259. For the
  second, it was automatic: the fill appeared about one minute after the order, and the closure at the next
  synchronization.
- **Every order comes from a human decision:** plan accepted, risk evaluated, then a click by the trader.

The first run also found that an account with an open position could not be synchronized. PR 318 fixed it.

## What Is Not Proven Yet

| Drill | Today | How to run it |
|---|---|---|
| **Repeated request** | Covered by automated tests. A plan can create only one execution, and a finished execution cannot be submitted again | On a plan already executed, send the creation and the execution again. Expected: two refusals, no new execution, no new order. No open market needed |
| **Refusal by cTrader itself** | Never seen with the real provider. Attempts 1 and 2 were stopped by Trading OS | Trading OS checks most causes first, so a natural refusal is hard to produce. Method proposed in [Story 0272](../architecture/stories/0272-ctrader-drill-relay/story.md) |
| **Lost answer after sending** | Covered by tests with a local fake cTrader server | cTrader answers too quickly to cut the network by hand. Method proposed in [Story 0272](../architecture/stories/0272-ctrader-drill-relay/story.md): a local relay that drops the answer |

The last two need an open market, execution enabled and the agreement of the trader.
