# Story 0272: Relay for the Two Remaining cTrader Drills

**Status:** Proposed, waiting for the approval of the human engineer
**Primary module:** new tool in `scripts/ctrader-drill-relay`
**Baseline:** `main` at `ab143d89`

## Goal

Run two drills with the real cTrader, on demand and once each: cTrader refuses an order, and the answer to an accepted
order is lost.

## Context

§E of the V1 Definition of Done requires both drills. Automated tests cover them only with a local fake server.
Trading OS checks most causes of refusal before sending, and cTrader answers too quickly to cut the network by hand.

## Method

A small program runs on the trader's computer between Broker Service and cTrader. It passes every message on unchanged,
except one.

| Mode | What the relay does | Expected in Trading OS | Risk |
|---|---|---|---|
| Refusal | Lowers the volume of the next order below the minimum of the market, then passes on the answer of cTrader | Order refused, with the reason given by cTrader. No position. No second sending | No position expected |
| Lost answer | Passes on the next order unchanged, waits for the answer of cTrader, does not pass it on and cuts the connection | Result unknown, never refused. After five minutes, the check finds the executed order | One real position of 1,000 EUR/USD on the simulated account, with its stop loss |

The refusal is a real answer from cTrader, but to a request changed by the relay. The report must say so.

## Scope

- The relay, its tests with a local server, and its instructions in French.
- The instructions cover the start, both drills, the checks, the return to normal and the emergency stop, which is to
  close the position directly in cTrader.

## Out of Scope

- Any change to the code of Trading OS services, or to the default configuration.
- Running the drills. Each one needs the agreement of the trader at that time.

## Acceptance Criteria

- [ ] The mode is required at the start. It applies to one order, then the relay passes everything on unchanged.
- [ ] In refusal mode, if the minimum volume is not known, the order is not passed on.
- [ ] In lost-answer mode, the order is sent once and is identical.
- [ ] The relay connects only to the official cTrader addresses, with an encrypted connection.
- [ ] It listens only on the local computer or on the private network of the containers.
- [ ] It never writes tokens, secrets or account numbers, on screen or in a file.
- [ ] Removing one configuration line and restarting Broker Service restores the direct connection.
- [ ] Tests cover both modes, the messages passed on unchanged and an early disconnection.

## Constraints

- Execution stays disabled outside the drills, and is disabled again after each one.
- The relay is never started by the normal start of Trading OS.
- The relay cannot create an order. It can only pass one on, change its volume downwards, or hold back an answer.

## Relevant ADRs

- Broker rules of `AGENTS.md`: an ambiguous answer is unknown, and an order is never sent again automatically.

## Repository Analysis

- `CTRADER_WEBSOCKET_ENDPOINT` already sets the address used by Broker Service. Market Data has its own address, so
  prices do not go through the relay.
- `validateEnvironment` checks that the address contains the official name. `FakeCTraderServer` already satisfies it by
  placing that name in the path of a local address, so no service has to change.
- `mutate` recognises an explicit refusal, and treats a lost connection after sending as an unknown result.
- The time of sending is kept in memory. Broker Service must not be restarted between the lost answer and the check.
  This matters only if cTrader did not receive the order.

## Validation

- Tests of the relay and `git diff --check`.
- Drills with an open market, on the simulated account, with the trader present. Each result goes in a run report.
