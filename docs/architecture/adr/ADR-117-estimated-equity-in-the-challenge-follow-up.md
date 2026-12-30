# ADR-117 - Estimated Equity in the Challenge Follow-up

## Status

Proposed - with Story 0305, waiting for the approval of the human engineer

## Date

2026-12-30

## Related ADRs

- ADR-085 - equity and its provenance; this ADR gives the explicit acceptance that it requires, for one use only
- ADR-111 - follow-up of a provider challenge
- ADR-112 - challenge checks and recorded evaluations

## Context

cTrader gives no account equity. ADR-085 refuses the sum of the balance and the net result of the positions for FTMO risk, because its
costs are not proven to match those of FTMO. The follow-up of a challenge applied the same refusal. It therefore had no margins
as soon as a position was open, and the page kept the margins from before the position. An old margin misleads more than an
estimate that is named as such.

## Decision

1. The follow-up of a LIVE challenge accepts the estimated equity when no exact equity exists. Its provenance is
   `BROKER_ESTIMATED`, different from `BROKER_DERIVED`, so that no other use accepts it by default.
2. Plans and orders keep refusing it. ADR-085 does not change for them.
3. An estimate informs. It never breaches or passes a challenge and never changes its phase. The next exact equity does.
4. The estimate requires consistent position and result facts from the same reading, and an account without a bonus.
5. The recorded evaluation keeps the provenance, the method and the reservations of the estimate. The page names it as an estimate.

## Consequences

- The margins follow the floating result at each account reading, without another request to the broker.
- A limit crossed only while a position is open does not end the follow-up. The page shows a margin of zero and asks for a check.

## Alternatives

- **Accept the estimate everywhere.** Rejected: an order could be allowed by a number that nobody has verified.
- **Show the margins as unavailable while a position is open.** Rejected: this is when the trader needs them.
- **Let an estimate end the challenge.** Rejected: that status is final, and a difference of a few dollars could cause it by mistake.
