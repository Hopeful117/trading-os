# Trading OS V1 — Trader Definition of Done

## Status

Reference document — governs when Trading OS V1 is considered closed from the
trader-user perspective.

## Date

2026-08-23. Checklists (§7, §8, §17) re-audited 2026-12-27 against `ac34bc1`.
Updated the same day for Stories 0249 and 0250.
Updated 2026-12-29 at `6ffe8fd` with the two orders executed on 2026-12-28
([report](validation/ctrader-demo-execution-2026-12-28.md)) and the
[known limits](V1_KNOWN_LIMITS_AND_OPERATIONS.md). Updated again the same day at
`5a960afc`, after Stories 0269 to 0272. Updated 2026-12-29 at `7d883b6d`: the
human engineer put the analysis tools of Stories 0274 to 0282 in V1 (§7 H, §15).

Sections 3 to 5 keep the August baseline as history. Where they differ from
§7, §8 or §17, the re-audited sections apply. The re-audit read code and stored
reports; it did not run the product or call any provider.

V1 external execution is proven on a cTrader demo or FTMO account. Kraken
execution is out of V1 closure scope (decision of 2026-12-27).

---

## 1. Purpose

This document defines when **Trading OS V1 is finished as a product**, not as
a codebase.

> **Trading OS V1 is not closed when the backend is technically complete.
> V1 is closed when a trader can perform the primary trading journey through
> the product, without developer tooling, and with acceptable operational
> reliability.**

Developer tooling — curl, Postman, direct access to internal service ports,
database inspection, code modification — must NOT be required to use the main
V1 workflow.

This document formalizes a priority shift:

```text
Former question: "What is the next architectural gap?"
New question:    "What is the next obstacle in the real trader journey?"
```

From now on, every V1 story is evaluated by its impact on actual product use.

## 2. V1 product definition

```text
Trading OS V1 = Trader Runtime

Market → Intelligence → Opportunity → Risk → Human Trader
```

The trader opens Trading OS, discovers what the market offers, understands why,
decides, and acts — through the product.

```text
Trading OS V2 = Quant Researcher (ResearchQuestion → Hypothesis → Experiment
→ Finding → Evidence → possible Strategy)

Developer OS   = Developer workflow (external tooling)
```

V2 concepts must NOT leak into the V1 closure scope (see §15 and §16).

The analysis tools support the first step, "Market → Intelligence". The trader
uses them in a discussion with Claude, before a plan exists. Claude is a product
surface for these tools only. The primary journey must still work on the site
alone, without Claude.

## 3. Current usability baseline

Established by the cross-audit (`TRADING_OS_CAPABILITY_CONTEXT_REPORT`,
`TRADING_OS_RUNTIME_CAPABILITY_AUDIT`) against repository HEAD:

- Current classification: **ENGINEERING PROTOTYPE**.
- Backend chain largely present end-to-end:
  Kraken market data → active scan → deterministic capabilities →
  Observation/Evidence → strategy evaluation → StrategyMatch →
  TradingOpportunity → TradePlan → Risk → Execution intent → Broker.
- Hard user-facing ruptures:
  - no UI to trigger a scan;
  - no Market Intelligence UI at all (opportunities, strategies, plans);
  - Gateway routing broken for `/opportunities` and MI `/trade-plans`
    (no matching route, no StripPrefix);
  - broker execution never validated E2E against Kraken;
  - automatic reconciliation absent (timeout recovery is manual);
  - zero normal strategies VALIDATED + ENABLED; only LEGACY_OHLC_TREND runs
    under BOOTSTRAP_CONTROLLED_RUN (explicitly UNVALIDATED fixture);
  - passive scanner absent; AI absent.

## 4. Trader journey (target V1 workflow)

Primary scenario:

> The user opens Trading OS and wants to identify — then possibly act on — a
> trading opportunity.

| # | Step | User goal | Backend today | Frontend today | Real state |
|---|------|-----------|---------------|----------------|------------|
| 1 | Authentication | Identify myself | JWT complete | Login/Register pages | DONE |
| 2 | Account / broker context | Connect my trading context | Accounts + encrypted credentials + validation | Accounts/Broker pages | DONE |
| 3 | Market discovery | See what markets exist and how they behave | Catalogue + REST + WebSocket live data | Markets pages + live stream | DONE |
| 4 | Trigger market analysis | Ask "is there something now?" | Active scan API (`POST /api/v1/intelligence/scans`), multi-instrument, full pipeline wired | NOTHING | GAP |
| 5 | View active opportunities | See actionable candidates | Persisted, versioned, expiration driver active | NOTHING — and endpoint unreachable via Gateway | DOUBLE GAP |
| 6 | Understand why an opportunity exists | Trust before acting | Observation/evidence refs, condition results, explanation persisted | NOTHING | GAP |
| 7 | Build/view TradePlan | Prepare an actionable plan | Generation from analysis context, versioned plans | NOTHING (and MI `/trade-plans` unreachable via Gateway) | DOUBLE GAP |
| 8 | View deterministic risk decision | Know if the trade is authorized for me | Risk Domain blocking decision + explainer | Dashboard shows risk usage only; decision view absent | PARTIAL |
| 9 | Human decision | Approve or reject explicitly | Risk acknowledgment + explicit validation flow exists backend-side | NOTHING | GAP |
| 10 | Execute or explicitly cancel | Act on my decision | Execution intent → broker (idempotent client order id) | NOTHING | GAP |
| 11 | Observe resulting state | Know what happened | Execution results, trades (close/partial-close) | NOTHING beyond dashboard positions | GAP |

## 5. Trader journey gap analysis (ordered by journey, not by layer)

1. **Step 4 broken** — analysis cannot be triggered from the product.
2. **Steps 5–7 doubly broken** — features invisible in UI AND unreachable
   through the public Gateway (`/opportunities`, MI `/trade-plans` have no
   route). A complete backend feature invisible to the trader remains
   incomplete for V1.
3. **Steps 8–9 partially broken** — risk decision exists but is not presented
   as part of a plan-decision flow.
4. **Steps 10–11 broken** — execution flow has no product surface and has
   never been proven against Kraken.
5. Cross-cutting: the only live strategy is an unvalidated fixture, so even a
   perfectly surfaced opportunity would carry no demonstrated value (§13).

## 6. V1 closure principles

- Backend completeness does not close V1.
- A story is DONE when the trader can use it through the product.
- Integration/product stories require demonstrated runtime behavior, not unit
  tests alone.
- No silent fallbacks, no hidden automation of human decisions.
- Honest strategy legitimacy: technical correctness is never presented as
  empirical validation (ADR-038).

## 7. V1 Definition of Done

### A — Product accessibility

- [x] Authentication through the product (login/register/guards).
- [x] Account & broker-account management through the product.
- [x] Market discovery with live data through the product.
- [x] All MI endpoints used by the journey reachable through the public
      Gateway (`/opportunities`, MI trade-plan endpoints) — no internal port
      access required.
- [x] Agent-requested plan approvals reachable through the Gateway
      (`/api/v1/trade-plan-approvals/**`, Story 0250).
- [x] UI: launch a market scan (select instruments/scope) without Postman
      (Story 0048 PAPER run).
- [x] UI: list active opportunities with status and validity window.
- [ ] UI: open one opportunity and see its evidence/explanation. Implemented in
      the Decision Workspace; to confirm in the closing walk-through.
- [x] UI: build/view a TradePlan from an opportunity (Story 0048).
- [x] UI: view the deterministic risk decision (approved/refused + reason).
- [x] UI: explicit human approve/reject action on the plan (Story 0048).
- [x] UI: observe execution result/state after the decision (Stories 0048,
      0061). Seen on cTrader on 2026-12-28.

### B — Market intelligence usability

- [x] Analysis pipeline works on real Kraken market data without developer
      intervention (scan POST → capabilities → observation → evaluation).
- [x] Multi-instrument scans supported (scope resolution implemented).
- [x] Expired opportunities are transitioned out of ACTIVE by the expiration
      driver (STORY-0018).
- [x] Active opportunities consultable in the product, expired ones never
      presented as active (expiry runs every 30 s by default, so an expired
      opportunity can remain listed for that long).
- [ ] At least one cTrader opportunity passes the Market Thesis gate and
      becomes a TradePlan. The only recorded attempt was `NO_TRADE`
      (2026-11-13). Manual plans do reach the risk decision and the order on
      cTrader. The defects that blocked every cTrader opportunity are corrected
      by [Story 0270](architecture/stories/0270-ctrader-opportunity-to-plan/story.md).
      It still needs a real scan after installation, in a favourable market.
- [ ] Minimum explanation available per opportunity in the product (why it
      exists: observation, conditions, strategy metadata). The Decision Workspace
      shows the thesis, its evidence, its conditions and the strategy with its
      validation state (Story 0271). To confirm in the closing walk-through.

### C — Strategy legitimacy

Honest current state:

- [x] Documented: **0 empirically VALIDATED + ENABLED strategies.**
- [x] Only LEGACY_OHLC_TREND runs, under BOOTSTRAP_CONTROLLED_RUN
      (UNVALIDATED fixture) — explicit temporary human-approved exception.
- [x] **Human decision recorded** on 2026-12-29: option (a). The human engineer
      accepts to close V1 with a strategy whose value is not proven, provided
      that this limit is displayed. The display is
      [Story 0271](architecture/stories/0271-show-unvalidated-strategy/story.md),
      developed, to be confirmed in the closing walk-through. The options were:
      - (a) close V1 with the legacy exception explicitly accepted and
        time-boxed for the trader journey (documented limitation: produced
        opportunities carry no demonstrated empirical value), OR
      - (b) block V1 closure until at least one strategy reaches
        VALIDATED + ENABLED via accepted empirical evidence (deferred to the
        future validation capability — ADR-038 boundary).
- Technical correctness (tests, proofs, parity) must NEVER be presented as
  empirical validation.

### D — Risk

- [x] Every TradePlan passes through the Risk Domain before execution.
- [x] A risk refusal actually blocks execution.
- [x] The trader sees the refusal/approval reason in the product.
- [x] Risk evaluation (T0) and execution-time revalidation (T1) both complete
      on a cTrader account. Seen on 2026-12-28 for both orders.
- [x] No silent bypass path (execution requires validated plan state).

### E — Broker execution

Adapter defects corrected by Story 0249 and covered by tests against a local
fake cTrader server. The real provider confirmed the first and the last:

- [x] An accepted order is recognised by its cTrader order id.
- [x] An unclear answer after sending is `Unknown`, never a rejection.
- [x] Reconciliation finds filled orders in the order history.
- [x] A demo account without deals can submit its first order.

Known limit: cTrader accepts MARKET orders only. LIMIT and STOP are refused
before anything is sent, although the manual ticket offers LIMIT.

Proof on a cTrader demo or FTMO account:

- [x] Controlled E2E external execution PROVEN on a cTrader demo or FTMO
      account, clearly identified in the
      [run report](validation/ctrader-demo-execution-2026-12-28.md).
- [ ] Success/failure behavior documented from that real run. Success and
      refusals by Trading OS are documented. A refusal by cTrader itself has not
      been seen.
- [ ] Idempotency verified under retry (same idempotency key → same outcome).
      Automated tests only.
- [x] Unknown-outcome handling exercised (timeout → reconciliation path) on a
      demo account on 2026-12-29
      ([report](validation/v1-closing-run.md#exercices-ctrader)).
- [ ] Closing a cTrader position from Trading OS (Story 0269). It failed on
      2026-12-29: the position stayed open, because the message number is wrong.
      To do again after the correction. Until then, positions are closed in
      cTrader.
- [x] Reconciliation reachable automatically or via an explicit operational
      procedure documented as acceptable for V1. The manual
      [procedure](V1_KNOWN_LIMITS_AND_OPERATIONS.md#an-order-without-a-clear-result)
      is written and was accepted by the human engineer on 2026-12-29. No automatic
      job exists.
- [x] Execution enabled deliberately for the run. `docker-compose.yml` sets
      `CTRADER_SAFETY_EXECUTION_ENABLED` to `"false"`.

Mocks and unit tests do NOT satisfy this section.

### F — Human authority

- [x] No automatic order placement: execution requires an explicit validated
      plan and human trigger.
- [x] AI cannot bypass risk or human approval (AI not implemented; governance
      ADRs forbid it).
- [x] Confirmed after UI work: every order in the journey traces back to an
      explicit human decision in the product (PAPER, then cTrader on 2026-12-28).

### G — Runtime reliability

- [x] Opportunity expiration effective (driver active, restart-safe,
      idempotent).
- [x] No hidden fallback to in-memory strategy catalogue (persistent source
      of truth; bootstrap failures visible).
- [ ] External failures visible to the trader (analysis failure states
      surfaced, not swallowed). Scan failure states exist in the UI; to
      confirm in the closing walk-through. Story 0267 made refusals and failures
      readable on the site and in Claude.
- [x] Post-restart behavior acceptable and documented (catch-up semantics).
      [Documented](V1_KNOWN_LIMITS_AND_OPERATIONS.md#after-a-restart) and
      accepted by the human engineer on 2026-12-29.
- [x] Mono-instance limitations documented as known V1 constraints
      ([list](V1_KNOWN_LIMITS_AND_OPERATIONS.md#one-instance-only)).

### H — Analysis tools

They help the trader to choose a market, read it and check an idea. They give
facts calculated by Trading OS, never a signal. Those of Stories 0274
to 0282 are merged. None has been tried with real prices.

A tool is finished when all these points are true:

1. It is installed, and Claude uses it with real cTrader prices, market open. A
   tool that reads positions uses a real demo position.
2. The trader compares its facts with the cTrader chart, or with the official
   source for an announcement. No difference stays unexplained.
3. When something is old or missing, the answer says so.
4. It creates no plan and no order, and changes no risk decision.
5. The result is written in the closing report.

A wrong fact blocks the closure. A slow answer or an unclear sentence does not:
it is written down and corrected later.

- [ ] `read_market`: trend, levels and size of a normal move (Story 0274).
- [ ] `check_trade_idea`: stop loss and targets against the market (Story 0275).
- [ ] `compare_markets`: markets worth a look, and why (Story 0276).
- [ ] Day and week references in these three tools (Story 0277).
- [ ] `read_economic_calendar`: American, euro area and British announcements
      (Story 0278).
- [ ] Ten cTrader markets (Story 0279). Each one is readable, or left off by a
      written choice of the trader. Only EUR/USD must be able to receive a plan.
- [ ] `read_market_watch`: new situations over one day of trading (Story 0280).
- [ ] `read_market_links`: strong currencies and linked markets (Story 0281).
- [ ] `check_idea_overlap`: idea against the open positions (Story 0282).
- [ ] `follow_positions`: open positions against the market (Story 0283). Approved
      on 2026-12-29.
- [ ] The analysis on the site: "Lecture du marché" on a market page and "Suivi de
      la position" on a position (Story 0284). Approved on 2026-12-29. The site,
      Claude and the cTrader chart give the same facts.
- [ ] "Comparer les marchés" on the site (Story 0285). Approved on 2026-12-29. The
      situations, the currencies and the links are the same as in Claude.
- [ ] `compare_plan_sizes`: one to five stops before a plan, with the quantity, the
      risk, the gain at each target and the limit of the account (Story 0287).
      Approved on 2026-12-29.

A tool added later under the rule of §15 gets its own line here.

## 8. Closure blockers (journey order)

The [closing walkthrough](validation/v1-closing-walkthrough.md) gives the steps
for each point. All of them need the installed version.

1. **Display of the unvalidated strategy** (§C). The decision is made and the
   display is developed (Story 0271). It remains to be seen once installed.
2. **Three broker drills** (§E): repeated request, refusal by cTrader, lost
   answer. The first uses a
   [script](../scripts/repeat-last-order-request.js) in the browser. The [relay](../scripts/ctrader-drill-relay/README.md) of
   Story 0272 is ready for the other two.
3. **One cTrader opportunity that becomes a plan** (§B). Story 0270 is
   developed; it needs a favourable market. Manual plans already work.
4. **Closing walk-through** (§A, §B, §G): evidence view, strategy status and
   failure states.
5. **Finding an order again on the plan page.** Developed in
   [Story 0273](architecture/stories/0273-find-order-again-on-plan-page/story.md);
   to be seen once installed.
6. **Trial of the analysis tools** (§H) with real prices. The names and the types
   of the six new markets must first be confirmed on the account. The watch needs
   one day with the computer on.

## 9. Important but non-blocking gaps

- Passive scanner (automatic periodic analysis that creates opportunities). The
  watch of Story 0280 is different: it only keeps facts.
- Configurable/versioned risk profiles.
- Historical OHLC persistence (also a V2 dependency).
- Accurate market-open determination ("open when executable").
- Background broker reconciliation scheduler.
- Euro area announcements on the site and in the rules of the opportunities. In
  Claude, the calendar tool already gives them.

## 10. Nice-to-have / post-V1

Multi-instance scheduling, observability platform, position monitoring
automation, domain events for opportunities, advanced passive intelligence.

## 11. Story-level Definition of Done rules

For any V1 story touching the trader journey:

```text
Gateway routing story:
DONE = endpoint reachable through the public gateway (verified request).

Opportunity UI story:
DONE = trader sees real persisted opportunities in Angular.

Scan UI story:
DONE = trader launches a real market scan without Postman.

TradePlan/Risk UI story:
DONE = opportunity → plan → risk decision usable from the UI.

Broker E2E story:
DONE = controlled external execution proven on a cTrader demo or FTMO
account, including at least one unknown-outcome reconciliation drill.
```

Unit tests alone never close integration/product stories.

## 12. External-validation requirements

Any capability involving an external system (cTrader Open API) is DONE only
when exercised against that system in a clearly identified environment
(sandbox/demo), with outcomes recorded. Mock-based verification is engineering
progress, never product closure.

## 13. Strategy-validation constraint

Per ADR-038, `VALIDATED` means accepted deterministic/empirical evidence bound
to the exact StrategyId + version. That capability does not exist yet; normal
strategies therefore legitimately stay UNVALIDATED. V1 closure cannot quietly
redefine VALIDATED as "technically reviewed". The §C human decision is
mandatory before closure, and option (a) must be explicit, documented and
time-boxed — it is an accepted limitation, not a validation.

## 14. Human-authority requirements

Every executed order must trace back to an explicit human decision made
through the product. No future AI capability may bypass Risk Domain or human
approval (ADR-003/021/034).

## 15. V1/V2 boundary

```text
V1 (Trader Runtime):  Market → Intelligence → Opportunity → Risk → Human
V2 (Quant Researcher): ResearchQuestion → Hypothesis → Experiment → Finding
                       → Evidence → possible Strategy
Developer OS:          developer workflow (external)
```

Out of scope for V1 closure unless a direct dependency is proven: Quant
Research Workspace, full backtesting engine, historical dataset platform,
feature engineering, portfolio research, Quant Research Agent, full AI Engine,
financial news, advanced passive intelligence, multi-instance scheduling,
large-scale observability.

### Which new analysis tools enter V1

The line with V2 is the question that the tool answers:

- **V1:** "What is the market doing, and how does my idea fit in?"
- **V2:** "Does this situation win?" Measured results, scores, rankings by past
  gains, probabilities, backtests and new strategies belong here.

A new tool enters V1 only when the five answers are yes:

1. **Normal use.** Does it answer a question that the trader asks before or during
   a trade?
2. **Facts only.** Does it describe the market or the account, without a score, a
   probability or advice?
3. **Read only.** Does it leave orders, risk rules, refusals and financial
   contracts unchanged?
4. **Nothing new to accept.** Does it work without a new paid service, and without
   sending account data to an outside service?
5. **Short trial.** Can the trader check it on the cTrader chart in one session?

**No end date for now.** On 2026-12-29, the human engineer decided to keep the list
open. Each new tool that follows the rule adds a line to §7 H and a trial to the
closing walkthrough. V1 cannot close while a line is open, so its end is not known.
The human engineer can close the list at any time. A tool that fails its trial is
corrected, or taken out of V1 by a written decision of the trader.

The rule applied to the ideas already written in the Stories:

| Idea | Place | Reason |
|---|---|---|
| Show the tools on the site | V1 (Stories 0284 and 0285) | Five yes |
| Euro announcements that block an opportunity | After V1 | Changes which plans are refused |
| Plans on indices | After V1 | Needs a new financial contract |
| Message on the phone | After V1 | Uses a new outside service, to be accepted first |
| Limit on linked positions | After V1 | Changes a risk decision |
| Measure if a situation wins | V2 | Quantitative research |

## 16. Explicit non-goals

Nothing in this document designs V2 aggregates, decides the evidence-producer
ownership, or schedules roadmap items. It only prevents V2 features from
polluting V1 closure and prevents "backend complete" from being mistaken for
"V1 complete".

## 17. Final V1 closure checklist

A journey is usable only when ALL of the following hold:

- [x] Trader logs in and sees accounts/dashboard (already true).
- [x] Trader launches a scan from the product.
- [x] Scan runs on real market data and persists opportunities.
- [x] Trader sees active opportunities (not expired ones) in the product.
- [ ] Trader can explain why each opportunity exists (evidence view).
- [x] Trader builds/views a TradePlan from an opportunity in the product.
- [x] Trader views the deterministic risk decision with its reason.
- [x] Trader approves or rejects explicitly.
- [ ] Approved orders execute on a cTrader demo or FTMO account with
      proven success/failure/idempotency/unknown-outcome behavior.
- [x] Trader observes the resulting state (positions/trade records). PAPER,
      then cTrader on 2026-12-28.
- [ ] Trader has tried each analysis tool with real prices, and its facts match
      cTrader (§H).
- [x] Strategy-legitimacy human decision recorded (§C) on 2026-12-29.
- [x] Known limitations documented (mono-instance, legacy exception if kept,
      reconciliation procedure if manual).

Until every box is checked, Trading OS V1 remains an ENGINEERING PROTOTYPE —
regardless of backend completeness.
