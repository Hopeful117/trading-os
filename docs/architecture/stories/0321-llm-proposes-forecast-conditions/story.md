# Story 0321: Trading OS and Its LLM Propose Where the Four-Hour Forecast Is Wrong

**Status:** Scope and protocol approved by the human engineer on 2026-12-31, the protocol in its second version, where the LLM is called through Trading OS. **Run once on 2026-12-31: the value of the LLM with its harness is not shown.** No confirmation is due
**Modules:** `research/ml`, `market-intelligence`, `ai-engine`. No public endpoint, migration or new credential
**Relevant ADRs:** ADR-038 and ADR-101 (the human decides, section 6 for the AI Engine), ADR-097, ADR-113

## Goal

Find out if Trading OS, used as the harness of its LLM, proposes better hypotheses than chance and than obvious ideas, when
quantitative research judges them. What is tested is the pair: the model, and what Trading OS gives it and accepts from it.

**A hypothesis:** "when this condition is true, the range of the next four hours is at least 10 % wider (or narrower) than
`RANGE_4H_V1` says". The condition holds one or two facts of a closed list, all known at the start of the window.

## Why This Target

- Entry rules gave nothing: 44 attempts in the journal, and no useful direction effect (Story 0314).
- The range can be forecast (Story 0291), and announcements change it a lot (Story 0317).
- V1 only knows the hour, the ATR, and the range of the last 24 and 120 hours.

The result gives no buy or sell signal. At best it improves the distance of stops and targets.

## The Model and Its Harness

**Model:** the one configured in Trading OS, `gpt-5.6-luna` through `openai_chatgpt`. Changing it is out of scope.

**Harness,** the existing path `Market Intelligence -> AI Engine -> provider`, with a port and an internal endpoint of its own
beside `AiEnginePort`, so that no existing contract changes:

1. **Context.** Market Intelligence reads `dossier.md` (what was learned, failures included) and the list of facts. No price,
   code, table of results or obvious hypothesis.
2. **Contract.** A new mode, `CONDITION_DISCOVERY`, with its own instruction and strict output: exactly 20 items of one or two
   facts, a claim and a mechanism, plus a `wishlist`. The existing modes do not change.
3. **Checks.** The AI Engine and then Java refuse an unknown fact, a repeated hypothesis or a wrong count.
4. **Record.** Java writes `research/ml/plans/conditions-llm.json` with the provider, model, execution id, dates, contract
   version and the digest of the context.

It is started by a command of Market Intelligence, like the dataset export: no public endpoint. The LLM has no tools and
answers once. An answer refused for its form can be asked again **before** any measure, and every call is recorded. A file is
never edited by hand. For this run only, the output limit (1,500 tokens) and the time limit (20 s) of the AI Engine are
raised in the local configuration.

Eight obvious hypotheses are committed **before** the call, in `research/ml/plans/conditions-obvious.json`.

The result speaks about this pair only. It does not separate the share of the model from the share of the harness.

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

## Relation to ADR-101

The hypotheses go through the AI Engine, with a context built by Java (section 6). The discovery of Story 0237 (one market at
one time, free text, never measured) does not change. The judge stays offline, like Stories 0294 and 0314.

## Out of Scope

The direction, entry rules, a second round that learns from the results, any change of V1, `RANGE_4H_V2`, a page, a
tool, a plan or a risk rule. No price of 2027 or later is read. Another model, another provider, and tools for the LLM.

## Acceptance Criteria

- [x] On invented data without effect, at most 5 runs out of 100 give a survivor. A planted effect is found. Seen: see below.
- [x] The obvious file is committed before the LLM call, and the LLM file before the search.
- [x] The hypotheses come from `gpt-5.6-luna` through Market Intelligence and the AI Engine, with their provenance.
- [x] The search and the confirmation each run once, and are written in the journal, also when they give nothing.
- [x] No file of Story 0320 changes.

## Validation

Tests of `research/ml`, Market Intelligence and the AI Engine.

**On invented data only,** 2026-12-31. The facts are drawn at random, and the hours of one week share a part of the noise, so
these figures give an order of size, not the power on real prices.

| Case | Result |
|---|---|
| No effect, 100 runs | 0 with a survivor, 0 with "adds value" |
| One condition with ranges 15 % wider, 100 runs | found in 71 |
| One condition with ranges 25 % wider, 100 runs | found in 100 |
| 20 hypotheses of which 1 or 2 are good (25 %), 20 runs each | "adds value": 0 and 0 |
| 3 good, 5 good | "adds value": 7 of 20, and 20 of 20 |

## Result

Search run once on 2026-12-31, April 2020 to June 2026, on the same prices as Story 0317. Entry `conditions-0321` of
`research/ml/plans/journal.jsonl`.

| Criterion | Result | Needed |
|---|---|---|
| Random lots beaten by the LLM | 30 % | more than 95 % |
| Average score, LLM against obvious | 0.0078 against 0.0200 | higher |
| New surviving hypothesis | none | at least 1 |
| Survivors among all 608 measurable claims of the list | 0 | description |

**No hypothesis survived.** So there is no confirmation: the prices of 2012 to 2015 were not read, and their release times
were not collected.

- The only factor over the 10 % line in a claimed direction with a gain of at least 2 % is `US_HOLIDAY`, narrower: range 19 %
  smaller, gain 16 %. The LLM and the obvious file both had it. After Holm over 28 hypotheses its chance is 10 %, over the
  5 % limit.
- All 20 hypotheses of the LLM used one fact. None used the release facts, the day or week levels, or two facts together, and
  the wishlist was empty.
- The list itself gave nothing, even to a computer that tries everything. This run cannot tell apart an LLM that chooses badly
  from a list in which there is little to find. It says nothing about another model, another context or another kind of
  hypothesis.

**What happened during the run.** A first call failed on an expired ChatGPT sign-in and returned no answer; its record is kept
beside `conditions-llm.json`. The call was made from temporary containers built from this branch, with an output limit of
8,000 tokens and a time limit of 120 s. The running Trading OS was not changed, except for the new sign-in.
