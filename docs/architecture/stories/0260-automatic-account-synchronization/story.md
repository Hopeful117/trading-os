# Story 0260: Synchronize cTrader Accounts Automatically

**Status:** Approved by the human engineer on 2026-12-28
**Primary modules:** `trading-core`, `broker-service`, `trading-os-web`
**Baseline:** `main` at `010aa146`

## Goal

The user no longer has to synchronize a cTrader account by hand. Account facts stay recent in
the background and are refreshed when a risk calculation or an execution needs them.

## Problem

- Synchronization happens only when the user asks for it. On 2026-12-28 a position was opened
  and closed without being observed.
- Risk evaluation and execution require account facts less than five minutes old, but a new
  synchronization is refused for 20 minutes after the previous one. A periodic synchronization
  alone would make this worse: it could block the user's own refresh for up to 20 minutes.
- Loading the dashboard also requests a new cTrader snapshot, and so uses the same slot.

## Request Budget

FTMO treats more than 2,000 server requests per day on one account as hyperactivity. Trading OS
stops all cTrader requests at 800 per day. One synchronization uses 9 requests, as measured
on 2026-12-27 and 2026-12-28.

| Use | Requests per day |
| --- | --- |
| One synchronization every 30 minutes, all day | 432 |
| Limit for automatic synchronization | 500 |
| Kept for user actions, risk and orders | 300 |

## Scope

- Synchronize every 30 minutes each connected cTrader account that was already synchronized
  successfully once.
- Synchronize shortly after cTrader accepts an order, so that its fill and position appear.
- On the plan page, refresh account facts older than five minutes before a risk evaluation the
  user requests, and before an execution the user confirms.
- Reduce the minimum delay between two synchronizations of an account from 20 to 2 minutes.
- Stop automatic synchronization at 500 requests per day. Keep the 800 limit unchanged.
- Make the dashboard read the stored snapshot instead of requesting a new one.
- Show the time of the last synchronization, and the reason when automatic synchronization is
  paused. Keep the manual button.
- Provide one setting that turns automatic synchronization off.

## Out of Scope

- Faster synchronization while a position is open. It first needs fewer requests per
  synchronization.
- Kraken accounts and PAPER accounts.
- Renewing an expired cTrader authorization.
- Any change to the five-minute limit, risk rules or execution authorization.
- Any automatic order, change or close.

## Acceptance Criteria

- [x] A connected account is synchronized every 30 minutes without user action, including after
      a restart.
- [x] Two synchronizations of the same account never run at the same time.
- [x] A refused or failed synchronization is not retried before the next scheduled one.
- [x] An expired or revoked authorization pauses the account until it is connected again, and
      the user sees why.
- [x] Automatic synchronization stops at 500 requests per day, while a user action still works.
- [x] An accepted order leads to a synchronization that records its fill, without resending it.
- [x] A risk evaluation or an execution requested with old facts refreshes them first. If the
      refresh fails, it is refused with a clear reason.
- [x] Loading the dashboard sends no request to cTrader.
- [x] Automatic synchronization acts only for the owner of the account.

## Constraints

- ADR-087 requires one coordinated refresh per account, and forbids an evaluation from forcing
  a provider refresh by itself. The refresh is therefore a separate step before the evaluation.
- Account facts that are too old still block risk and execution.

## Relevant ADRs

`ADR-074`, `ADR-084`, `ADR-087`

## Validation

Broker Service, Trading Core and frontend tests, production build, `git diff --check`, then
observation of several automatic synchronizations and their request count on the FTMO account.

## Analysis

- **Schedule.** Trading Core checks its own database every 15 seconds for accounts that are due,
  and calls the Broker Service only for those. The last attempt and its outcome are stored
  (migration `V71`), so a restart neither forgets a pause nor repeats a failure early.
- **After an order.** An order in state `ACKNOWLEDGED` that is newer than the last synchronization
  makes the account due 10 seconds later. The execution pipeline is unchanged. If the account was
  read just before the order, the synchronization waits for the two-minute delay.
- **One at a time.** The existing lease of the Broker Service coordinates automatic, manual and
  on-demand refreshes of an account.
- **500 limit.** Only automatic requests count toward it, so user actions cannot stop the automatic
  synchronization and at least 300 requests stay available to the user. A synchronization that
  would not fit entirely is not started.
- **Refresh before risk and execution.** The plan page calls a separate endpoint first. Facts older
  than four minutes are refreshed, so that they do not pass five minutes during the evaluation.
- **Pause.** An expired or refused authorization stops the account until it is connected again or a
  manual synchronization succeeds.
- **Synchronization time.** Without a web request, the time of the synchronization would not have
  been stored. The account is now loaded in the transaction that changes it.
- **Dashboard.** The stored snapshot can be up to 30 minutes old. The dashboard keeps showing its
  time and its warning about old data. Kraken accounts keep their current behavior.
- **Setting.** `TRADING_AUTOMATIC_SYNCHRONIZATION_ENABLED=false` turns the synchronization off.

## Validation Results

- Broker Service: 467 tests pass. Trading Core: 1,163. Frontend: 665, and the production build passes.
- `git diff --check` is clean.
- The criteria above are verified by automated tests only. Several real synchronizations and their
  request count still have to be observed on the FTMO account after installation.
