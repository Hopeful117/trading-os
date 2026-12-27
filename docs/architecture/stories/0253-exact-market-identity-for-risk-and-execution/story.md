# Story 0253: Exact Market Identity for Risk and cTrader Execution

**Status:** Approved on 2026-12-27, implemented, awaiting pull request review
**Primary modules:** `trading-core`, `trading-os-web`
**Baseline:** `main` at `ef52ef7`

## Goal

A plan on cTrader EUR/USD is evaluated and executed with the cTrader CFD market it
was created for, even when other markets share the symbol.

## Problem

The local Market Data database holds four EUR/USD markets (read on 2026-12-27):

| Provider | Product type | State |
| --- | --- | --- |
| cTrader | CFD | current, closed for the weekend |
| cTrader | SPOT | obsolete since 10 November, still "open" |
| Kraken | SPOT | current, open |
| Kraken | LINEAR_PERPETUAL | current, open |

Removing the obsolete row would not be enough: Kraken lists the symbol too.

Found by reading the code, not reproduced in a running product:

1. T0 and T1 look up the CFD contract by symbol only
   (`InstrumentFinancialContractResolver.resolve`) and fail when several markets match.
   Every risk evaluation of a cTrader EUR/USD plan is thus refused as unavailable.
2. `BrokerSubmissionStep` takes the first cTrader market with the symbol as proof
   that the market is open. It can take the obsolete record and refuse a valid order.
3. The manual page offers the obsolete record under the same name.

## Scope

- Resolve the contract in T0 and T1 with the provider and product type that the plan
  already carries.
- Use only the cTrader CFD market as tradability evidence. Refuse the submission
  when more than one matches.
- Offer only cTrader CFD markets for a cTrader account on the manual page.

## Out of Scope

- Deleting or merging the obsolete record. No data is changed.
- Closing markets that a provider no longer returns (`MarketSynchronizationImpl`),
  which is why the obsolete record still says "open".
- `PaperRequiredMarginClient`, which has the same lookup for PAPER accounts.
- Risk rules, freshness limits, reconciliation and execution enablement.
- `ChallengeExecutionAdmissionService`, which has the same symbol-only lookup and
  affects accounts attached to a challenge only.

## Acceptance Criteria

- [ ] T0 and T1 resolve the cTrader CFD contract when a SPOT record or a Kraken
      market shares the symbol.
- [ ] A plan without a product identity keeps the current fail-closed behavior.
- [ ] The obsolete record is never used as tradability evidence.
- [ ] Two matching cTrader CFD markets stop the submission before the broker call.
- [ ] The manual page offers one EUR/USD for a cTrader account.

## Relevant ADRs

`ADR-081`, `ADR-082`, `ADR-086`

## Validation

Trading Core and frontend tests, Prettier, production build, `git diff --check`,
then the first plan on the FTMO Free Trial with the human engineer.
