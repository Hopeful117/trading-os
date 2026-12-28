# Story 0266: Readable Agents Page

**Status:** Approved by the human engineer on 2026-12-28, with the mockups. Developed, waiting for review
**Primary module:** `trading-os-web`
**Baseline:** `main` at `c60d1462`

## Goal

The trader opens the Agents page and sees what each agent may do on each account, and changes it in one
step, without reading technical codes.

## Problem

- Permissions are shown as codes (`trade-plan-risk:evaluate`), once in a sentence and again in a list.
- The list mixes all accounts, and nothing shows which permissions are missing.
- Permissions are added one at a time, with three lists to fill in each time.
- The creation form takes the top of the page, although it is rarely used. It also lacks two permissions
  that can be added later.
- A synchronization request expires after five minutes by default, but it sits in the middle of the page and
  names the agent by its UUID.
- "Suspendre" and "Révoquer l'agent" act immediately. The page does not say that suspending also cancels
  the agent's key.

## Scope

- One panel per agent: name, state in words and type, then one block per account the agent can access.
- Each block shows the ten permissions of the current page, in four groups, granted or not.
- "Modifier les permissions" opens checkboxes inside the block. The page lists the additions and removals,
  then saves them together.
- "Donner accès à un autre compte" opens the same checkboxes. It is shown when another account exists.
- A request waiting for a decision appears at the top, with the agent, the account and the time limit.
  Past requests are in a closed section, with the status filter.
- A closed section, "Connexion et détails techniques", holds the access key actions, "Suspendre",
  "Révoquer", the identifiers and the permission codes.
- The creation form opens with "Créer un agent", or by itself when there is no agent. It offers the ten
  permissions, with the same two selected by default as today.
- Revoked agents are in a closed section.
- French text on the whole page, and a layout that works on a phone.

## Out of Scope

- Any change to the services, the API, the permission model or the bridge to OpenCode.
- New permissions, and expiry dates for permissions.
- Translating the menu and the other pages.

## Acceptance Criteria

- [ ] For each agent and account, the page shows which of the ten permissions are granted.
- [ ] Outside the technical section, no UUID, permission code or internal status is visible.
- [ ] A granted permission that the page does not know, or whose account is not found, stays visible as such
      and can be removed.
- [ ] If permissions cannot be loaded, the page says so. It never shows them as not granted.
- [ ] Nothing is sent before "Enregistrer". Only the listed changes are sent.
- [ ] If only part of the changes is saved, the page says which ones failed and shows the real state.
- [ ] Permissions of a suspended agent can be removed but not added, as the service requires.
- [ ] "Suspendre" and "Révoquer" ask for confirmation and state their effect. The key actions keep theirs.
- [ ] Every action of the current page still exists, with the same conditions.
- [ ] The page can be used at a width of 390 px without horizontal scrolling, and with the keyboard.

## Relevant ADRs

`ADR-090` (agent permissions), `ADR-099` (reconnect, rotate and recover stay three distinct actions),
`ADR-104`. No responsibility changes, so no new ADR is needed.

## Repository Analysis

- The page is `features/agents/pages/agents`. It reuses the styles of Story 0265.
- The service creates or revokes one permission per call. Saving several changes sends several calls, so a
  partial result is possible.
- `research:export` is granted on a research scope, not on the account. The page keeps finding or creating
  the scope linked to the account, and shows the permission under that account.
- Suspending an agent revokes its key (`AgentLifecycleService.suspend`). After "Réactiver", an OpenCode agent
  needs "Remplacer la clé d'accès".
- The page does not know whether OpenCode is connected, so it shows "Actif", never "Connecté".
- Existing behavior, unchanged: an agent of type "Autre" is also connected to OpenCode when it is created,
  and the page offers no key action for it afterwards. This may deserve its own Story.

## Mockups

Fictional data. `page-actuelle.png` shows the current page with the same data.

- `maquette-agents.png`: the page
- `maquette-modifier-permissions.png`: permissions being changed and technical section open
- `maquette-creer-agent.png`: creation form
- `maquette-telephone.png`: the page on a phone

## Validation

- Frontend tests, production build and `git diff --check`.
- Screenshots of the real page with fictional data, on a computer and on a phone.
- The trader checks the page with their real agents before the merge.
