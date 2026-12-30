# Story 0305: Challenge Margins While a Position Is Open

**Status:** Implemented, waiting for human review with ADR-117. Requested by the human engineer on 2026-12-30.
**Primary modules:** `trading-core`, `trading-os-web`
**Baseline:** `main` at `cea7fd39`
**Depends on:** Stories 0288 and 0289

## Goal

While a position is open on the FTMO account, the Challenges page shows how much can still be lost, with the floating result included.

## Problem

Found on the installed version on 2026-12-30.

1. **The margins stop when a position opens.** cTrader gives no equity. Broker Service gives an exact one only without an open
   position (the balance). Otherwise it calculates balance plus net result, marked `UNVERIFIED`. The follow-up refused that value, so
   every evaluation failed with "Account Risk facts are incomplete", and none was recorded during the two sales of the day.
2. **The page does not say so.** It kept the margins from before the position, with a recent account reading next to them.

The first acceptance test of Story 0288 with open positions replaced the reading by one with an equity, so it did not see this.

## Scope

- The follow-up of a LIVE challenge uses the estimated equity when the broker gives no exact one (ADR-117).
- The page gives the estimated equity and says what it leaves out. At zero, it asks the trader to check with the provider.
- When the account was read again but the margins could not be calculated, the page says so and gives their date.

## Out of Scope

- Plans and orders. They still refuse an estimated equity (ADR-085).
- The frequency of the account readings. The margins follow each reading, not each price.
- An alert, or an automatic close near a limit.

## Acceptance Criteria

- [x] With an open position and no equity from the broker, both margins are calculated from the estimate.
- [x] The same facts are still refused for a plan.
- [x] An estimate is refused when its facts are not consistent, or when the account has a bonus.
- [x] An estimate never ends a challenge and never changes its phase.
- [x] The page tells an estimated equity from an exact one, and marks margins older than the last reading.
- [ ] With a real open position, the estimate is close to the equity shown by cTrader at the same time.

## Known Limits

- The cTrader documentation says that the net result leaves out the possible closing commission. The real margin can be lower by
  that amount. It does not say how the commission already charged and the swap enter this result.
- A limit crossed and recovered while the position is open is shown at the reading, but does not end the follow-up.

## Installation

Migration `V83` adds one empty column to `challenge_monitoring_state`. Only Trading Core and the site change.
