# Story 0251: Risk Policy Selection When Connecting a cTrader Account

**Status:** Implemented, awaiting pull request review
**Primary modules:** `trading-os-web`, `trading-core`
**Baseline:** `main` at `3e76a2d`

## Goal

A trader can connect a new cTrader account from the Accounts page and obtain a
usable trading account, with a risk policy they chose.

## Problem

Trading Core refuses to create the trading account of a broker account that has
no risk policy (`BrokerAccountProvisioningService`: "Broker account has no risk
profile reference").

The Accounts page asks for a policy for PAPER accounts only. For cTrader it sends
no policy (`BrokerAccountService.createCTrader`). A new cTrader account can thus
be authorized and linked, but the last step fails with "Le binding cTrader ou le
provisionnement Trading Core a échoué". Without a trading account there is no
synchronization, risk evaluation or order.

Two more defects then block the same step in Trading Core. The human engineer
approved extending the Story to account creation on 2026-12-27:

- Provisioning requires a `COMPLETE` snapshot, which includes account-wide used
  and free margin. The November FTMO validation recorded that cTrader did not
  supply them, and ADR-084 does not make them universally mandatory.
- Provisioning reads the broker twice. An incomplete snapshot is never reused, so
  the second read is refused by the 20-minute cTrader cooldown and everything is
  rolled back.

These defects were found by reading the code; they have not been reproduced in a
running product. They block step 3 of the V1 closure plan.

## Scope

- Ask for a risk policy when the selected broker is cTrader, with the existing
  selector, its summary, and its loading, error and empty states.
- Send the chosen policy when the cTrader broker account is created.
- Keep the connect button disabled until a policy is selected.
- Create the trading account from a fresh snapshot with a reliable equity, even
  when account-wide margins are missing.
- Read the broker once during account creation.

## Out of Scope

- Any change to T0, T1 or their required facts. The required margin of an order is
  still mandatory.
- A default or automatic policy. The trader chooses.
- Changing the policy of an existing account, or repairing one created without a
  policy. Such an account must be created again.
- Kraken LIVE accounts, which have the same gap. Kraken is out of V1 closure scope.
- Execution, which stays disabled.

## Acceptance Criteria

- [x] Selecting cTrader shows the eligible risk policies.
- [x] cTrader cannot be connected without a selected policy.
- [x] The creation request contains the selected policy id and version.
- [x] If the policies cannot be loaded or none exists, the page says so and no
      account is created.
- [x] PAPER and Kraken flows are unchanged.
- [x] A fresh snapshot without account margins but with a reliable equity creates
      the account, with a single broker read.
- [x] A stale snapshot or an unreliable equity still blocks account creation.
- [x] A Trading Core test proves that a LIVE broker account keeps the submitted
      policy and that provisioning assigns it to the trading account.

## Repository Analysis

- Web: `accounts.html`, `accounts.ts` (`connectCTrader`) and
  `broker-account.service.ts` (`createCTrader`), with their tests.
- Trading Core: `BrokerAccountProvisioningService` and
  `BrokerSynchronizationService`. `BrokerAccountProvisioningServiceTest` covered
  only an account that already exists, so it did not reveal the gaps.
- ADR: none needed. The rule that a policy is mandatory already exists.

## Validation

- Angular tests, formatting and production build; Trading Core broker-account
  tests; CI on the pull request.
- Real confirmation: connecting the new cTrader demo account.
