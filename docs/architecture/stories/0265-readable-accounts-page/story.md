# Story 0265: Readable Accounts Page

**Status:** Approved by the human engineer on 2026-12-28, with the mockups. Developed, waiting for review
**Primary module:** `trading-os-web`
**Baseline:** `main` at `98667aa1`

## Goal

The trader opens the Accounts page and sees, for each account, whether it works, how much it holds and
which risk limits apply, without reading technical codes.

## Problem

- Each account appears twice: once under "Connexions broker" and once under "Comptes de trading
  synchronisés". The trader has to match them by name.
- The connection form takes the top of the page, although it is rarely used.
- The page shows internal values: the provider identifier (a UUID), `RISK_EVIDENCE_INCOMPLETE`,
  `AVAILABLE_EMPTY`, `UNAVAILABLE_OR_ABSENT`.
- "Révoquer" and "Déconnecter" are as visible as the everyday actions.
- The risk policy and the synchronization state are outside the card, far below the balance.
- French and English are mixed, and amounts are not formatted.

## Scope

- One panel per account, which joins the broker connection and the trading account: name, connection state
  in words, broker name, execution mode, balance, activity, risk limits and last synchronization.
- One main action per panel: "Synchroniser", or "Rétablir la connexion" when the connection is lost, with
  the reason when it is known.
- "Changer la politique" opens inside the panel, with the same comparison, reason, confirmation and history.
- A closed section, "Connexion et détails techniques", holds the authorization, the diagnostics,
  "Déconnecter", "Révoquer" and the technical values.
- The form to add an account opens with "Ajouter un compte". It opens by itself when there is no account,
  when a connection is being restored or when a cTrader authorization is in progress.
- French text and formatted amounts on the whole page, and a layout that works on a phone.

## Out of Scope

- Any change to the services, the API, the risk rules, the synchronization or the execution.
- Translating the menu and the other pages.

## Acceptance Criteria

- [ ] An account linked to a broker connection appears once. A connection without a trading account and a
      trading account without a connection both stay visible.
- [ ] Outside the technical section, no UUID or internal code is visible, except the name of the risk policy
      and `LIVE` / `PAPER`.
- [ ] Missing information is shown as missing, never as zero or as "none". An unknown value from the service
      is shown as unknown in the panel and as received in the technical section.
- [ ] An estimated equity that is not validated is never shown as the equity.
- [ ] Every action of the current page still exists, with the same conditions and confirmations.
- [ ] The page can be used at a width of 390 px without horizontal scrolling, and with the keyboard.

## Relevant ADRs

`ADR-107`. No responsibility changes, so no new ADR is needed.

## Repository Analysis

- The page is `features/accounts/pages/accounts`, with the components `account-card` and
  `account-risk-policy`. It already loads the connections and the accounts together, linked by
  `brokerAccountId`.
- `tradingReadinessStatus` is always `TRADING_NOT_AUTHORIZED` in `AccountMapper`, so it does not describe the
  account. It goes to the technical section.
- `equity` is null when the snapshot is incomplete, which is the case to show as "non fournis".
- "Synchroniser Kraken" calls an older, global operation. It stays when there is a Kraken account, an
  account without a connection, or no account at all.

## Validation

- Frontend tests, production build and `git diff --check`.
- Screenshots of the real page with fictional data, on a computer and on a phone.
- The trader checks the page with their real accounts before the merge.
