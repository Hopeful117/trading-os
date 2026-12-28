# Story 0268: A cTrader Market State the Trader Can Trust

**Status:** Approved by the human engineer on 2026-12-28. Developed, waiting for the real trial and the review
**Primary module:** `market-data`
**Also checked:** `trading-core`, `broker-service`, `market-intelligence` and `trading-os-web`, which use the market state
**Baseline:** `main` at `74c948da`

## Goal

An open cTrader market stays shown as open while it is open. When Trading OS no longer knows, it says so for a
real reason, and an old price is never used as a current one.

## Context

The trader reported on 2026-12-28 that a market is shown open after a refresh, then becomes `UNKNOWN` or
`CLOSED`. The problem interrupted the trial of Story 0267, part 3.

It was reproduced the same day on the two EUR/USD cTrader markets, by reading the database and the logs:

| Time (UTC) | Stored state | Event |
|---|---|---|
| 22:12:10 | | cTrader closes the connection (`reason=Bye`) |
| 22:12:12 | `OPEN` | connection restored, prices received |
| 22:12:45 | `UNKNOWN` | more than 30 seconds without a new price |
| 22:13:11 | | cTrader closes the connection again |
| 22:13:12 | `OPEN` | connection restored, prices received |
| 22:13:45 | `UNKNOWN` | more than 30 seconds without a new price |

The `CLOSED` state seen that evening, from about 21:59 to 22:05, matches the daily break and is not a defect.

## Problem

1. **A quiet market is treated as an unknown one.** After 30 seconds without a price, `refreshFreshness` replaces
   `OPEN` with `UNKNOWN`, although the schedule says open and the connection works. Observed.
2. **The connection is not kept alive.** cTrader asks for a heartbeat every 10 seconds
   ([documentation](https://help.ctrader.com/open-api/connection/)). Market Data sends none. The server closes the
   connection after about one minute, and each closure sets the markets to `UNKNOWN`. The closures were observed.
3. **Two markets can share one subscription.** The CFD and the Spot record of EUR/USD have the same provider
   symbol, and the subscription key does not contain the market. The second market can receive no price, and
   leaving one can stop the other. Read in the code, not reproduced.

The heartbeat alone is not enough. Today the reconnections bring back `OPEN`: without them, a quiet market would
stay `UNKNOWN` for longer.

The refusal `RECENT_PRICE_UNAVAILABLE` seen in the same trial is another subject. Its known cause, no price recorded
after a restart, was corrected in Story 0262 (PR 342).

## Decision Included in This Story

Story 0167 requires that provider silence never leaves old facts looking current. This stays true, but silence is
now applied to the price, not to the market state. Approving this Story also approves a new `ADR-109`, limited
to this:

1. The market state and the age of the price are two separate facts.
2. The state comes from the cTrader schedule, holidays and trading mode. It is `OPEN` only while the connection is
   proven alive.
3. The connection is alive when any message, including a cTrader heartbeat, was received recently. A lost or silent
   connection gives `UNKNOWN`.
4. The absence of a new price makes the price old. It does not change the state.
5. `OPEN` never proves that a price is recent. Whatever needs a current price checks its age.

## Scope

- Send the heartbeat on the long-lived cTrader connection of Market Data, and stop it with the connection.
- Detect a connection that is still open but receives nothing.
- Apply the decision above to the market state.
- Identify each subscription by its market. Two markets with the same provider symbol both receive prices, and share
  one subscription at cTrader.
- Check every use of the market state that relied on `UNKNOWN` to stop on an old price. Add the missing price check
  where there is one.

## Out of Scope

- Removing the old Spot record of EUR/USD.
- Kraken markets.
- The cTrader connections of Broker Service.
- Changing the trading hours, a risk rule, a limit or a calculation.
- Refreshing the Markets page automatically.

## Acceptance Criteria

Market state:

- [ ] With an open schedule and a living connection, a market without a new price for several minutes stays `OPEN`.
- [ ] A lost connection gives `UNKNOWN`. A restored one gives the state of the schedule, without waiting for a price.
- [ ] A connection that receives nothing, not even a heartbeat, gives `UNKNOWN` after a defined delay, then reconnects.
- [ ] The daily break, the weekend, a holiday and a disabled symbol still give `CLOSED`.
- [ ] A missing or invalid schedule still gives `UNKNOWN`.
- [ ] No intermediate state is stored during one check.

Connection:

- [ ] A heartbeat is sent at least every 10 seconds, and none after the connection ends.
- [ ] The connection stays open for 30 minutes without a closure caused by inactivity.

Subscriptions:

- [ ] The CFD and the Spot record of EUR/USD, followed together, both receive each price.
- [ ] Leaving one does not stop the other. cTrader receives one subscription, and one end when both are left.

Safety:

- [ ] An old price keeps its real time and is never shown as recent.
- [ ] A plan at the market price is refused when no recent price exists, even if the market is `OPEN`.
- [ ] An order is not sent when the state is `UNKNOWN`, `CLOSED` or too old.
- [ ] The analysis shows, for each use of the market state, how an old price is stopped.

## Constraints

- When Trading OS does not know, it refuses. No check before an order becomes weaker.
- A quote alone never proves that a market is open.
- cTrader messages stay inside the cTrader adapter (`ADR-077`).
- Reconnections stay limited, and the request budget of Story 0203 is respected.
- No secret or token in the logs.

## Relevant ADRs

`ADR-006`, `ADR-011`, `ADR-077`, `ADR-081`, `ADR-094`, and the new `ADR-109`.

## Repository Analysis

- **State and subscriptions:** `CTraderDataStreamProvider`, in `refreshFreshness`, `handleTermination`,
  `markUnavailable` and `key`. `CTraderMarketStateResolver` already applies the schedule and should not change.
- **Heartbeat:** `JsonWebSocketCTraderOpenApiClient`. The server already sends its own (payload type 51), about 30
  seconds after its last message. Sends must not overlap on the same connection.
- **Existing test to change:** `providerSilenceInvalidatesStateEvenWhenSymbolMetadataIsCached` protects the current
  rule. It must be replaced because of the decision above, not only adapted to pass.
- **Plan prepared by Claude:** `AgentPlanPreparationService` uses a price of at most five minutes, asks cTrader once for a
  new one, then refuses. It does not check the age of the market state, unlike `ManualTradePlanOrchestrationService`.
- **Order:** `BrokerSubmissionStep` checks the state and its age (30 seconds), but no price age was found in this step.
  Today, `UNKNOWN` also stops an order on a silent market. **This must be settled before the state changes.**
- **To check:** a request for a new price on a quiet market that is already followed. Today each reconnection makes
  cTrader send its last price again. This will no longer happen every minute.
- **To check:** the state of a market that nobody follows any more. It may keep its last value until the hourly
  synchronization.
- No database migration and no new Gateway route are expected.

## Validation

- Tests of `market-data` with a controlled clock: quiet market, lost connection, silent connection, two markets with
  one symbol. Tests of each other changed module, and `git diff --check`.
- Real trial, without an order: follow both EUR/USD markets for 30 minutes while cTrader is open, and record each
  state change and each closure. Then observe one daily break: `OPEN`, `CLOSED`, `OPEN`.
- Then run step B of the trial of Story 0267, part 3, again.

## Results of the Development (2026-12-28)

**An old price and the market state.** Each use was read:

| Use | How an old price is stopped |
|---|---|
| Entry order | `ExecutionTimeRiskRevalidationService` asks for a price of at most 30 seconds, before the broker is called |
| Close of a position | Not stopped: a close needs an open market, not a recent price |
| Simulated order | `SimulatedExecutionAdapter` needs a `FRESH` price |
| Plan prepared by Claude, risk evaluation | Price of at most five minutes, or a new one, or a refusal |
| Plan created by Market Intelligence | Needs a `FRESH` price |
| Manual plan of the site | Checks the state only. The risk evaluation that follows checks the price |
| Automatic scan | Checks the age of the market data |
| Pages of the site | Show the state. They do not decide |

No change was needed in `trading-core`.

**Three effects of a connection that stays open**, hidden before by the closure every minute:

- The heartbeats of cTrader are no longer kept in the queue of answers.
- The end of the account session (token, application or account) now ends the connection, which is then replaced.
- The two markets of one symbol, and two depths of one market, keep separate order books.

**Delays:** heartbeat every 8 seconds. A connection that receives nothing for 45 seconds is replaced.

**Known limits, unchanged:**

- After three failed reconnections, Market Data stops trying until a page or a service follows a market again.
- A market that nobody follows keeps its last state until the hourly synchronization.
- `CTraderPayloadTypes.ACCOUNT_DISCONNECT_EVENT` has the value 2142, which is the general error of cTrader. The real
  value is 2164. An error can therefore be described as a disconnection. Broker Service uses it too.

## Real Trial (2026-12-28, 22:46 to 23:16 UTC)

The CFD and Spot markets of EUR/USD were followed for 30 minutes with the new version, without an order. Both stayed
`OPEN`. cTrader closed no connection (before: about one each minute). 410 and 409 prices were recorded.

## Addition after the Trial: Incomplete Prices

The trial showed another defect, older than this Story. cTrader often sends only the side that changed, the bid or
the ask. Market Data ignored these messages: 226 of the 431 received. The longest period without a recorded price was
279 seconds, although cTrader had sent changes. The human engineer asked for the correction on 2026-12-29.

- The side that is missing keeps its last value, received on the same connection. The price takes the time of the new
  message.
- Nothing is published until both sides are known. A new connection, or a market that is followed again, starts from
  nothing.
- A bid above the ask is not published. The next message corrects it.
- A message without a bid and without an ask does not make the price more recent.

**Not done yet:** the real trial of this addition, the daily break, and step B of Story 0267.
