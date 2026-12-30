# Story 0300: From the Plan Link to the Order Without a Detour

**Status:** Approved on 2026-12-30, developed, waiting for the review
**Primary modules:** `trading-os-web`, `mcp-adapter`, `trading-core`
**Baseline:** `main` at `b78b2a4b`

## Goal

When Claude sends a plan, the trader opens the link on any of their computers, sees at once what matters, and sends
or refuses the order with two clicks. The risk check, the readback and the click of the trader stay as they are.

## Context: the trade of 2026-12-30 (Paris time)

| Time | Event | Since the plan |
|---|---|---|
| 14:22:29 | Plan created and link sent | 0:00 |
| 14:25:39 | Plan accepted, risk evaluation blocked by a defect | 3:10 |
| 14:30:14 | Order accepted by cTrader | 7:45 |

The last 4 min 35 s come from the defect fixed by PR 384. It is installed, but not yet confirmed in Firefox on the
Mac. The first 3 min 10 s contain the reading, the opening of the page and the decision. Their split was not measured.

## Problem

Found by reading the code, except where stated.

1. **The link only works on the computer that runs Trading OS.** `web_url()` in `mcp-adapter/app/client.py` uses
   `localhost:17085` and refuses an `http` address elsewhere. The trader works from a Mac.
2. **The plan is lost at sign-in.** `auth.guard.ts` sends a signed-out trader to `/login` without the page they
   wanted. After the sign-in, the site opens the home page.
3. **An ended session is found late.** The page opens, then the first request fails and an error page asks to sign in
   again. The site already warns 30 minutes before the end (`session-end-notice`).
4. **The live price is missing where the order is sent.** The proposal shows it. The screen with "Execute Trade" does
   not: it says "At market".
5. **The buttons are at the end of a long page,** after the projection, the chart, the thesis and the conditions. The
   account is shown as a technical identifier.

## Scope

- **Link.** The adapter accepts a configured `http` address when its host is a private-network address, Tailscale
  included. It still refuses `http` on a public address. The link holds no secret. The Gateway address rule is unchanged.
- **Sign-in.** A signed-out trader who opens a plan returns to this plan after the sign-in. Only a path of the site is
  accepted as the return address.
- **Session.** Opening a page after the end of the session goes straight to the sign-in, then back to the page. The
  existing warning and the duration of the session do not change.
- **Top of the page.** Direction, quantity, live price and its age, stop, target, planned loss and account name
  come first. The buttons stay at the bottom of the screen. The rest stays available below.
- **Warnings.** On the send screen, the reasons and warnings of the risk come before the order, because the button is
  now visible without scrolling.
- **Send screen.** The same live price and its age are shown next to "Execute Trade", with the distance to the
  reference price of the plan when it is known. An old or interrupted price is marked as such.
- **Measure.** After an order, the page shows the time between the plan prepared by the agent and the order. The time of
  the acceptance is not stored for a decision taken on the site, so it is not shown.

## Out of Scope

- Any change to the risk check, the readback, or who sends the order.
- One button that accepts the plan and sends the order.
- The entry price limit (Story 0301) and pending orders.
- Opening the decision form in a project thread: the Claude application cancels it there (Story 0261).

## Acceptance Criteria

- [ ] With the address of the private network configured, the link from Claude opens the plan from the Mac.
- [x] An `http` address on a public host is still refused.
- [x] Opening a plan while signed out leads back to that plan after the sign-in. An external return address is ignored.
- [x] The send screen shows the live price, and says when it is old or interrupted.
- [x] The buttons and the main values are visible without scrolling at 1440 x 900 and on a phone.
- [x] Opening, reloading or signing in sends no order.
- [x] From the link to the order, a signed-in trader needs two clicks: "Accept and Evaluate Risk", "Execute Trade".
- [x] The relevant tests pass.

## Relevant ADRs

- ADR-041, ADR-098: the trader sends each order.
- ADR-104, ADR-105: decision and preparation in Claude.
- ADR-109: market state and price age are separate.

## Validation

Frontend and MCP Adapter tests, production build, then a real trial on the Mac in Firefox with a plan the trader wants.

## Implementation Notes

- `TradePlanAgentPreparation` now carries the reference price already stored with the preparation. No migration.
- The distance to the plan uses the bid for a sale and the ask for a purchase. It only informs: the limit is Story 0301.
- On a phone, the window scrolls instead of `main`, so that the buttons can stay at the bottom of the screen.
- After installation, `TRADING_OS_WEB_URL` must be set for the MCP Adapter.

## Validation Results

- Frontend: 839 tests and the production build pass. MCP Adapter: all tests pass.
- Trading Core: the 54 tests of the plan preparation and of the client decision pass. The full suite runs in the CI.
- Chromium with simulated services, at 1440 x 900 and 390 x 844: sign-in, return to the plan, two clicks, one order.
- **Not done:** Firefox on the Mac with the real installation.
