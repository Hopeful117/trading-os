# Story 0321: An LLM Proposes Where the Four-Hour Forecast Is Wrong

**Status:** Scope approved by the human engineer on 2026-12-31. The protocol below waits for approval. No hypothesis was asked to an LLM and no real price was measured
**Module:** `research/ml`, offline. No service, migration or API key
**Relevant ADRs:** ADR-038 and ADR-101 (the human decides), ADR-097, ADR-113. See "Difference with ADR-101"

## Goal

Find out if an LLM proposes better hypotheses than chance and than obvious ideas, when quantitative research judges them.

**A hypothesis:** "when this condition is true, the range of the next four hours is at least 10 % wider (or narrower) than
`RANGE_4H_V1` says". The condition holds one or two facts of a closed list, all known at the start of the window.

## Why This Target

- Entry rules gave nothing: 44 attempts in the journal, and no useful direction effect (Story 0314).
- The range can be forecast (Story 0291), and announcements change it a lot (Story 0317).
- V1 only knows the hour, the ATR, and the range of the last 24 and 120 hours.

The result gives no buy or sell signal. At best it improves the distance of stops and targets.

## Role of the LLM

One new session, without tools, in an empty folder, receives only `dossier.md`: what was learned, failures included, and the list
of facts. No price, code or table of results. It answers once with 20 hypotheses in `research/ml/plans/conditions-llm.json`.
The model, the date and the dossier are recorded. A file with a form error can be asked again **before** any measure; its
content is never edited by hand. Ideas outside the list go to `wishlist` and are not tested. The LLM judges nothing.

Eight obvious hypotheses are committed **before** the call, in `research/ml/plans/conditions-obvious.json`.

## Facts

Defined in `research/ml/src/plan_bench/conditions.py`, which is the reference. Windows that hold a release of the pair are
removed first: they belong to Story 0320.

## Search, Once

EUR/USD and GBP/USD, cTrader, both pairs together.

- **Forecasts.** The V1 replay of Story 0317, May 2020 to June 2026. All these prices were already used: **this step proves nothing.**
- **Factor.** Median of real range / V1 median where the condition is true, divided by the same median over all windows.
  Learned before 2024, then applied to the four V1 values from 2024.
- **Measurable:** at least 200 windows before 2024, 100 from 2024, over at least 26 weeks.
- **Score:** the share by which the pinball loss gets lower from 2024, on the windows of the condition. It is 0 if the learned
  factor does not reach 1.10 (wider) or 0.90 (narrower), or if the condition is not measurable.
- **Survivor:** the factor holds, gain of at least 2 %, gain on each pair, and chance under 5 % after Holm over all the
  hypotheses of both files. One week counts as one.

## Does the LLM Add Value?

All three are needed:

1. The average score of its 20 hypotheses is above 95 % of 10,000 random lots. A random condition has the same number of facts,
   the same frequency class (under 5 %, 15 %, 30 %, or more) and the same direction, and is measurable.
2. The average score is above the one of the obvious hypotheses.
3. At least one survivor does not contain a **surviving** obvious hypothesis of the same direction.

The bar is high on purpose: one good idea out of 20 is not enough, because chance often finds one too.

The list is small: about 500 conditions. The run also writes how many of **all** of them survive with Holm over all of them. This
is what a computer finds alone. It is a description and selects nothing.

So this increment measures whether the LLM **chooses** well in a space that we gave it, not whether it can invent new facts.

## Confirmation, Once

- At most the 3 survivors with the highest gain, with their frozen factors.
- EUR/USD and GBP/USD, 2012 to 2015, hourly bid candles of FXCM. The project never read them. On 2026-12-31, only the existence
  of 24 sample files was checked, without downloading.
- Before reading any price: collect the official release times of 2012 to 2015, only if a hypothesis survived.
- **Passed:** gain of at least 2 %, on each pair, chance under 5 % after Holm over the hypotheses checked.

The LLM probably knows the history of these markets. Only future prices are fully unseen. A confirmed hypothesis is a
candidate for a later Story with a check on future prices. Nothing changes in the forecast.

## Difference with ADR-101

Section 6.1 asks that the first AI hypothesis workflow goes through the AI Engine, with a context built by Java. Story 0237 built
it: one market at one time, and no measure of the result. This Story is an offline study, like Stories 0294 and 0314. Nothing
of 0237 changes. Integration is decided after the result, with an ADR change if needed.

## Out of Scope

The direction, entry rules, a second round that learns from the results, the AI Engine, any change of V1, `RANGE_4H_V2`, a page, a
tool, a plan or a risk rule. No price of 2027 or later is read.

## Acceptance Criteria

- [x] On invented data without effect, at most 5 runs out of 100 give a survivor. A planted effect is found. Seen: see below.
- [ ] The obvious file is committed before the LLM call, and the LLM file before the search.
- [ ] The search and the confirmation each run once, and are written in the journal, also when they give nothing.
- [ ] No file of Story 0320 changes.

## Validation

Tests of `research/ml`.

**On invented data only,** 2026-12-31. The facts are drawn at random, and the hours of one week share a part of the noise, so
these figures give an order of size, not the power on real prices.

| Case | Result |
|---|---|
| No effect, 100 runs | 0 with a survivor, 0 with "adds value" |
| One condition with ranges 15 % wider, 100 runs | found in 71 |
| One condition with ranges 25 % wider, 100 runs | found in 100 |
| 20 hypotheses of which 1 or 2 are good (25 %), 20 runs each | "adds value": 0 and 0 |
| 3 good, 5 good | "adds value": 7 of 20, and 20 of 20 |
