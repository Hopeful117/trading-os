# Story 0269: Close a cTrader Position From Trading OS

**Status:** Approved by the human engineer on 2026-12-29. Developed, waiting for the review and the real trial
**Primary modules:** `broker-service`, `trading-core`, `trading-os-web`
**Also changed:** `ctrader-openapi-technical`
**Baseline:** `main` at `6ffe8fdc`

## Goal

The trader closes a cTrader position on the Positions page, and Trading OS never says that a close failed when it
may have succeeded.

## Context

Story 0256 shows cTrader positions but hides the close button, because the check after a lost answer is not
reliable. The trader must therefore leave Trading OS to close a position, as in both orders of 2026-12-28.

## Problem

Found by reading the code. No close has been sent to cTrader from Trading OS.

1. **A conclusion that comes too early.** If the position is still open, the check immediately answers "not
   executed". The close may only be late.
2. **No protection against two closes.** The protection compares a text that contains the time of the reading, so it
   is different each time for cTrader. A partial close sent twice would close twice the quantity.
3. **No record after a crash.** The request is saved in the same transaction as the call to the broker. If Trading
   Core stops during the call, nothing remains.
4. **A request that never ends.** After "not executed", the request stays "unknown". Once point 2 is corrected, it
   would block the position forever.
5. **A close in several parts is not recognised.** The check looks for one deal with the whole quantity.
6. **Refusals shown as unknown.** cTrader sends its general errors with the message type 2142. Trading OS reads this
   type as a disconnection, whose real type is 2164. This also affects orders.

## Scope

- Allow one active close for each position, whatever the time of the reading.
- Save the request before the broker is called, and keep it if Trading Core stops.
- Answer "not executed" only with a complete reading, no closing deal since the request, and at least 60 seconds
  since the attempt. Otherwise, the result stays unknown.
- End the request after a confirmed "not executed", so that the trader can close again.
- Add up the closing deals of the position since the request.
- Correct the message type, and keep every unclear answer after sending as unknown.
- Show the button for cTrader positions, with a confirmation of the account, market, side, quantity and result known
  at the last synchronization.
- Synchronize the account shortly after an accepted close, as for an order.

## Out of Scope

- Partial close on the site. The service must still be safe for it.
- Closing from Claude, or any automatic close.
- Changing a stop loss or a take profit.
- Closing while execution is disabled. The page says so and sends the trader to cTrader.
- Any change to Kraken or PAPER closes, apart from the shared record of the request.

## Acceptance Criteria

- [ ] A second close of the same position is refused while the first has no final result.
- [ ] After a lost answer, a position that is still open gives "unknown" during the first 60 seconds.
- [ ] After a restart of either service, an unfinished close is still visible and can be checked.
- [ ] A confirmed "not executed" ends the request, and a new close is possible.
- [ ] A close made of several deals is recognised.
- [ ] An explicit refusal by cTrader is shown as a refusal, for a close and for an order. An unclear error or a
      disconnection stays unknown.
- [ ] The trader confirms every close. Nothing is sent again automatically.
- [ ] With execution disabled, nothing is sent and the page says where to close the position.
- [ ] Kraken and PAPER closes behave as before.

## Constraints

- cTrader messages stay inside the cTrader adapter (`ADR-077`).
- An unclear answer after sending is never a refusal.
- The request limits of Story 0260 are respected.

## Relevant ADRs

`ADR-073`, `ADR-077`, `ADR-078`, `ADR-087`, `ADR-108`. No new ADR is expected.

## Repository Analysis

- **Check after a lost answer:** `CTraderPositionManagementCapability.reconcile` and `hasCorrelatedClosingDeal`.
  Story 0249 already applies the 60-second rule to orders in `CTraderExecutionCapability`.
- **Time of the attempt:** Broker Service keeps it in memory for orders. For a close, Trading Core should send the
  time it stored, so that it survives a restart.
- **Protection:** `PositionCloseService.close` compares `resolvedMutationScope`, and so does the index
  `uq_active_command_per_scope`. The broker account and the position reference should be used instead. This needs one
  migration, which must first handle requests that are already active.
- **Record:** `PositionCloseService.close` has one transaction around the call to the broker.
- **Owner:** the search by idempotency key does not check who owns the request. It must.
- **Message type:** `CTraderPayloadTypes.ACCOUNT_DISCONNECT_EVENT`. Several tests of `CTraderExecutionProtocolTest`
  use 2142 as a disconnection and must change to 2164.
- **Page:** `positions.html` and `positions.ts`. The state of a close is kept in the page only, so it is lost when the
  page is reloaded. The page must read unfinished closes from Trading Core.

## Validation

- Tests of Broker Service with the local fake cTrader server, Trading Core with PostgreSQL, and the frontend.
- `git diff --check` and the production build.
- Real trial, with the agreement of the trader: open one position of 1,000 units on EUR/USD, close it from the site,
  then compare with cTrader.

## Development Results

- **Wrong account identifier.** Found during development: Trading Core sent the identifier of the Trading OS account
  to Broker Service, which expects the one of the broker account. When the two differ, the close cannot find the
  connection. It now sends the linked broker account, for Kraken too.
- **Check.** "Not executed" needs a complete reading, no closing deal since the request, and 60 seconds since the
  attempt. Closing deals are added up. Trading Core stores the time of the attempt and sends it.
- **End of a request.** cTrader says when "not executed" is final. Kraken can give this answer while its order is
  still open, so a Kraken request stays active, as before.
- **Record.** The request is committed before the call. A request without an answer can be checked after two minutes.
- **One active close.** `V79` adds a unique index on the broker account and the position. If several requests are
  already active for one position, the newest stays active and the others become `SUPERSEDED`. The former index
  stays, because one Kraken close covers several positions.
- **Message type.** 2142 with an error code is a refusal, for closes and orders. Without a code, or with an ambiguous
  code, the result stays unknown. `market-data` uses the same constant and now names the real error.
- **Owner.** The account is checked before the search by idempotency key. A key used for another close is refused.
- **Automated tests.** Broker Service uses the local fake cTrader server. Trading Core uses PostgreSQL for the saved
  request, the interruption, two closes at the same time and the migration.
- **Not done.** No close was sent to cTrader. The real trial remains.

## First Real Trial (2026-12-29): Failed

The position stayed open and the page showed an uncertain result. The trader closed it in cTrader.

The close request used message number 2110, which is `PROTO_OA_AMEND_POSITION_SLTP_REQ`. The official number of
`PROTO_OA_CLOSE_POSITION_REQ` is 2111. The request had no stop loss and no take profit, so it probably removed the
protection of the position. This was not checked in cTrader.

The number is corrected, and a test now compares every message number with the official file. The trial must be done
again.
