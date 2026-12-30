# Story 0288: Follow an FTMO Challenge of 100,000 USD

**Status:** Approved on 2026-12-30 and implemented (PR 373), installed on 2026-12-30, corrected after the first real start, waiting for the comparison with FTMO
**Primary modules:** `trading-core`, `risk-domain`, `trading-os-web`
**Baseline:** `main` at `0c24d14`, the merge of PR 370

## Goal

On the account "FTMO Free Trial 100K", the trader sees on the Challenges page how much they can still lose today and in total,
how far the target is, how many trading days count and how many days remain. The same page is ready for a paid FTMO 2-Step of
100,000 USD.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **No definition fits.** The catalogue has two challenges, both of 50,000 USD. `StartChallengeService` refuses another capital.
2. **A definition alone would show nothing.** `ActiveChallengeMonitoringService` skips every account that is not PAPER. The FTMO
   account is LIVE, so both loss margins would stay "Indisponible".
3. **The risk calculation of a challenge refuses cTrader facts.** It asks for a `COMPLETE` snapshot less than five minutes old and
   for a market value on each position. cTrader does not always supply the account margins, the mapping of LIVE positions leaves
   this value empty, and the automatic synchronization runs every 30 minutes.
4. **Trading days are counted for PAPER only.** One LIVE trade makes the evidence contradictory.
5. **Starting a challenge would block new plans.** `ChallengeReadinessService` requires the exact policy of the challenge, and
   starting a challenge does not assign it. The policy then cannot be changed while the challenge is active (ADR-107).
6. **A challenge cannot be ended.** It is active until it is passed or breached. The 14 days of a Free Trial, or a wrong choice, have
   no way out.

## FTMO Rules

Official pages read on 2026-12-29.

| Rule | Free Trial 2-Step | 2-Step, Challenge then Verification |
|---|---|---|
| Profit target | 5% | 10%, then 5% |
| Daily loss | 5% | 5% |
| Total loss | 10%, fixed | 10%, fixed |
| Minimum trading days | 2 | 4 in each phase |
| Duration | 14 days | No limit |
| Also ends | Without a trade in the first 7 days | - |

- The daily limit is the balance at 00:00 CE(S)T minus 5% of the **initial** capital. It is compared with the equity, which includes
  open positions, swaps and commissions.
- A trading day is a day, in CE(S)T, on which at least one position is opened.
- A Free Trial can also be 1-Step or Instant. Their daily loss is 3% and their total loss limit follows the balance upwards.
- For Swing accounts bought from 2026-12-17 in some countries, the 2-Step has a daily loss of 3% and a Verification target of 6%.

## Assumption to Confirm

The Free Trial is a **2-Step**. Trading OS does not know it, and only the FTMO client area shows it. If it is a 1-Step or an Instant,
this Story must change before the development, because a limit that follows the balance does not exist in Trading OS.

## Scope

- **Two definitions of 100,000 USD:** Free Trial 2-Step and 2-Step Standard. The two existing definitions do not change.
- **The start date.** The trader enters the start date shown by FTMO, so that earlier trading days and the end date are right.
- **Follow a LIVE account.** After each successful synchronization, Trading OS calculates again the two loss margins, the target and
  the trading days, from the facts already read. It sends no additional request to cTrader.
- **The daily loss as FTMO defines it:** 5% of the initial capital, from the balance at midnight. When the first reading of the day
  comes later, the results of the trades closed since midnight are removed from the balance. If they are not known, the margin
  is unavailable.
- **The Challenges page:** the two margins in USD, the equity level not to cross, the target, the trading days, the days that remain,
  and the time of the account reading. Facts older than 35 minutes are marked as old.
- **End the follow-up.** It ends by itself after 14 days, or when the trader stops it with a reason. The history is kept.

## Decisions Included in This Story

- **The stricter policy stays on the account.** "FTMO Free Trial 100K" was moved on 2026-12-28 to a policy that blocks at 3% of daily
  loss. The challenge measures the 5% of FTMO, and the orders keep the 3%. A new ADR changes point 4 of ADR-107: the policy
  of the account must be at least as strict as the challenge for each rule, instead of identical. Starting a challenge with a
  less strict policy is refused.
- **FTMO decides, Trading OS informs.** The page says that the result comes from Trading OS and that the FTMO client area is the
  reference. Between two readings, a limit can be crossed without being seen.
- **A missing fact is never a zero.** The margin is then unavailable, with its reason (ADR-075).
- **The limit on the value of positions is 200%,** as in ADR-107. The 3% of the 50,000 USD definition makes forex trades almost impossible.

## Out of Scope

- 1-Step and Instant, other capitals and currencies, and the Swing variant.
- An alert, a more frequent synchronization, or an automatic close near a limit.
- Reading the FTMO client area. FTMO confirms the passage to Verification there, and Trading OS cannot see it.
- Any change to the size of orders, their risk evaluation or their approval.

## Acceptance Criteria

- [x] The catalogue shows both 100,000 USD definitions, and the 50,000 USD ones are unchanged.
- [x] A challenge starts on a LIVE cTrader account of 100,000 USD with the FTMO start date. A future date is refused.
- [x] After a balance of 102,000 USD at midnight, the daily limit is 97,000 USD, as in the FTMO example.
- [x] With open positions and no account margins from cTrader, both loss margins are shown.
- [x] A day with a closed trade before the first reading has the right balance at midnight, or an unavailable margin.
- [x] Two positions opened the same day count for one trading day, in Paris time, also around midnight and the change of hour.
- [x] An equity exactly on the limit is not a breach. Below it, the challenge is breached.
- [x] After the start, a plan is still prepared and evaluated with the stricter policy of the account.
- [x] A policy less strict than the challenge is refused at the start, with the next step.
- [x] After 14 days the follow-up ends, and another challenge can start. The trader can also stop it.
- [x] PAPER challenges keep the same results.
- [ ] On the real account, the amounts match those of the FTMO client area at the same time.

## Constraints

- The calculations stay deterministic, in Risk Domain and Trading Core. The page calculates nothing.
- The request budget of Story 0260 does not change.
- One migration, which adds definitions, columns and a status. The database is saved before the installation.

## Relevant ADRs

`ADR-028`, `ADR-074`, `ADR-075`, `ADR-084`, `ADR-087`, `ADR-107`, `ADR-108`, and `ADR-111` for the policy of an account in a challenge

## Repository Analysis

- **Definitions.** They are rows added by a migration, as in `V37`. The next free number is `V80`. The Free Trial has one phase. The
  duration needs a new column, and the end of a challenge a new status in `challenge_instance`.
- **Calculation.** `AccountRiskMonitoringService` calls `RiskFactsProvider.load` without requirements. The variant with
  `RiskFactRequirements` already accepts missing margins, and the evaluation of a plan uses it.
- **Daily loss.** `DerivedMetricsCalculator` divides by the balance of the day, and `RiskHeadroomProjection` multiplies by it. Risk Domain
  needs the initial capital as an explicit basis for a challenge. The existing policies keep their basis, so their results do not
  change.
- **Balance at midnight.** `RiskPersistence.baseline` keeps the first balance evaluated in the day, whatever the time. It is shared with
  the evaluation of plans, so the correction must not change a stored balance.
- **Trading days.** `ExecutedTradingEvidenceReader` needs an execution provenance that only `PaperSettlementService` writes. For LIVE,
  the opening times must come from the facts read from cTrader, including positions opened outside Trading OS.
- **Existing account.** According to Story 0264, its starting balance is 100,000 USD and its day restarts at 00:00 Europe/Paris, which the
  start of a challenge requires.

## Validation

- Tests of Risk Domain, Trading Core and the site, the migration on PostgreSQL, the production build and `git diff --check`.
- With the trader, on the real account: start the challenge, then compare each amount with the FTMO client area.

## Implementation Notes

- **Migration `V80`.** Two definitions, one policy `FTMO_2STEP_100K_RISK`, the columns for the duration, the daily basis and the
  dates, and the status `ENDED`. No existing row changes.
- **Balance at midnight.** Broker Service now passes on the account balance that cTrader gives after each closed trade. No request is
  added. The rule and its limits are in ADR-111.
- **Opening time.** The synchronization recorded the time of its reading as the opening time of an open position. It now records the time
  given by cTrader, and corrects the positions that are still open. Trading days depend on it.
- **End of the follow-up.** `POST /api/v1/accounts/{accountId}/challenge/end` with a reason, for the authenticated owner only.
- **Page.** The equity levels, the trading days, the days that remain and the time of the reading come from Trading Core. The page
  calculates nothing. After an end, the trader can start another follow-up on the same page.
- **First real start, 2026-12-30.** Two faults were found on the installed version. The follow-up runs without a signed-in user and did
  not tell Broker Service who owns the account, so the reading was refused. The tests replaced this call and did not see it. The
  search for the latest evaluation scanned about 2.5 million rows, and the page asked again before the answer. `V81` adds an index,
  and the page now waits for the answer.
- **Not verified.** Nothing was compared with a real FTMO account. This is the last criterion, to do with the trader.

## Sources

- https://ftmo.com/en/ftmo-free-trial/
- https://ftmo.com/en/trading-objectives/
- https://ftmo.com/en/2-step-challenge/
