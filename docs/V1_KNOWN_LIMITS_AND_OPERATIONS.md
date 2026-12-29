# Trading OS V1: Known Limits and Operations

This document says what the trader must know to use V1 safely: what happens after a restart, what to do when an
order has no clear result, and which limits are accepted.

Checked by reading the code at `6ffe8fdc` on 2026-12-29. Lines marked "seen" were also observed in a real run.

## An Order Without a Clear Result

"Unknown" means that the order may have been executed. Trading OS never sends it again by itself.

1. Do not prepare another order for the same idea.
2. On the plan page, click "Vérifier auprès du broker". Trading OS then looks for the order in the pending orders
   and in the history of cTrader.
   A reload of the page shows the order again. It is also reached through Trade History, its details, then
   "View Trade Plan".
3. If the order is found, its status is recorded.
4. If cTrader confirms that the order does not exist, the execution can be started again. This needs a complete
   history and at least 60 seconds since the attempt.
5. If the result stays unknown, open cTrader and check the orders and positions there. cTrader is the reference.

No scheduled job does this check. The trader starts it. Without an action, the execution stays unknown.

**After a restart of Broker Service,** Trading OS no longer knows when the order was sent. It can still find an
order that exists, but it can no longer confirm that an order is absent. The execution then stays blocked and
cannot be sent again. Prepare a new plan after checking cTrader.

## A Close Without a Clear Result

**Close cTrader positions in cTrader, not in Trading OS, until this defect is corrected.** On 2026-12-29, the first real
close sent from the Positions page (Story 0269) left the position open: Trading OS sends the message number that changes
the stop loss and the take profit. If a close was sent from Trading OS, check at once in cTrader that the position is
closed. If it is still open, check that its stop loss is still there.

The rest of this section describes the intended behaviour. It is not validated.

- An accepted or uncertain close stays on the page, also after a restart. A new close of this position is refused
  until the first one has a final result.
- "Réconcilier" checks the result. During the first minute, a position that is still open proves nothing, and the
  result stays unknown. For a request interrupted by a restart, the button appears after two minutes.
- When the check proves that the close was not executed, the position can be closed again.
- A check that stays inconclusive must be settled in cTrader.
- When the sending of orders is disabled, nothing is sent and the page says to close in cTrader.

## After a Restart

| Subject | Effect |
|---|---|
| Opportunities, plans, risk results, orders and trades | Stored in the database, so kept |
| Expired opportunities | Checked about 10 seconds after the start, then every 30 seconds. What expired during the stop is caught up |
| Account synchronization | Accounts that are due are synchronized shortly after the start (seen) |
| Positions opened and closed during the stop | Recorded at the next synchronization, if cTrader still gives their whole life. The window is seven days |
| Prices | Lost. Trading OS asks cTrader for a new price when a plan is prepared or evaluated. Without an answer, it refuses |
| Execution switch | Comes from the configuration. It is disabled in `docker-compose.yml`, and an override file must enable it |
| Order being sent during the stop | Kept as "in progress". After five minutes, the plan page offers the check with the broker |

## One Instance Only

Run one instance of each service. These parts are not designed for several:

- prices, order books and market subscriptions in Market Data;
- the time at which an order was sent, and the recent margin results, in Broker Service;
- the locks on plan decisions, and the running analyses, in Market Intelligence;
- the timer of the automatic synchronization, and the limit on agent sign-ins, in Trading Core.

## Accepted Limits of V1

- **Strategies.** No strategy is empirically validated. The one that produces opportunities reacts to any price
  change. An opportunity is not evidence that a trade is good.
- **Economic calendar.** It covers American announcements only. For EUR/USD, the trader must check the euro area
  announcements, such as those of the ECB. A pair without the dollar gets no plan from an opportunity.
  In Claude, `read_economic_calendar` also reads the euro area and the United Kingdom from biquote, a free service
  without a guarantee (Story 0278). The opportunities and the site do not use it. After a restart of the News Service,
  a calendar is "not read" until its first read.
- **Analysis tools.** They are used in Claude. With Stories 0284 and 0285, the site shows a part of them. They describe past
  prices. Nobody measured if the situations they show come before a gain. A quiet answer does not mean that there is no
  risk.
- **Order types.** cTrader accepts `MARKET` orders only through Trading OS. `LIMIT` and `STOP` are refused before
  sending.
- **Take profit.** It is sent to cTrader but not read back. Check it in cTrader.
- **Results.** Closed trades are shown before fees.
- **Dashboard figures.** They can be 30 minutes old. Their time is shown.
- **Requests to cTrader.** Trading OS stops at 800 per day, and at 500 for automatic synchronizations.
- **Kraken.** Execution on Kraken is outside V1.
