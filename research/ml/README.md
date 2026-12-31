# Research Dataset Consumer

This package validates Market Intelligence research dataset bundles without
network access or a Java runtime.

## Validate

```text
PYTHONPATH=src python3 -m research_dataset validate <bundle-directory>
PYTHONPATH=src python3 -m research_dataset diagnose <bundle-directory>
```

Validation is fail-closed. It checks the bundle schema, sample-file checksum,
dataset fingerprint material, sample fingerprints, feature missingness, strict
evidence policy, and outcome completeness.

The `diagnose` command also returns a deterministic `summary.quality` report.
It includes observed sample and cutoff coverage, outcome and feature
completeness, duplicate diagnostics, provenance violations, fingerprints and
approximate non-overlapping windows by horizon. Physical evidence cadence is
reported as `NOT_DETERMINABLE` when the bundle only declares
`ONE_PER_FEATURE_SNAPSHOT`; observed cutoff gaps must not be interpreted as
proof of missing provider candles. Approximate windows are not statistically
independent sample counts.

## Java Export

The Market Intelligence service exposes a controlled export runner. Provide a
population specification JSON and an output directory:

```text
java -jar market-intelligence.jar \
  --research.dataset.export.enabled=true \
  --research.dataset.export.spec=/path/population.json \
  --research.dataset.export.output=/path/export
```

The population specification contains `populationPolicyVersion`, `marketIds`,
`startCutoffInclusive`, `endCutoffExclusive`, `featureProjectionVersion`,
`featureEvidencePolicy`, `outcomeDefinitionVersion`, `horizons` as ISO-8601
durations, `samplingCadence`, `acceptedFeatureMissingness`, and
`selectedOutcomeFingerprints` entries with `marketId`, `evaluationCutoff`,
`horizon`, and `outcomeFingerprint`.

## Baseline Experiment

Story 0109B reuses the validated bundle and runs an offline chronological
BTC/USD `PT4H` forward-return experiment:

```text
PYTHONPATH=src python3 -m research_dataset experiment \
  --manifest=/path/export/dataset-manifest.json \
  --samples=/path/export/samples.jsonl \
  --market=BTC/USD \
  --market-id=<validated-market-uuid> \
  --horizon=PT4H \
  --output-dir=/path/research-output
```

The command validates the bundle before loading rows. It uses a chronological
70/30 split, purges training rows whose four-hour outcome window overlaps the
test start, fits preprocessing on train only, and compares ZERO and TRAIN_MEAN
baselines with Ridge `alpha=1.0`.

The 0109A bundle contains market UUIDs but no market symbols, so the BTC/USD
label requires an explicit validated `--market-id`; the experiment never guesses
from a single arbitrary market in the bundle.

The V1 readiness gate requires 90 days of strict observed coverage, 5,000
eligible samples, 500 approximate non-overlapping four-hour windows, 100
non-overlapping test windows, and no gap larger than the canonical 15-minute
capture cadence. A failed gate returns exit code `2` and the
conclusion `BLOCKED_BY_DATA_READINESS`; no model metrics or predictions are
claimed as research evidence. Synthetic fixtures are test-only and must never
be reported as runtime data.

When ready, the output contains `experiment-manifest.json`, `metrics.json`, and
test-only `predictions.jsonl`. Predictive improvement is not a tradable edge
or a profitability claim.

## Historical AI Benchmark

The approved exploratory benchmark scores an externally produced AI prediction
file against the same validated BTC/USD samples used by the deterministic
baseline. It never calls a provider and never executes a trade:

```text
PYTHONPATH=src python3 -m research_dataset benchmark \
  --manifest=/path/export/dataset-manifest.json \
  --samples=/path/export/samples.jsonl \
  --ai-predictions=/path/ai-predictions.jsonl \
  --market-id=<validated-btc-usd-market-uuid> \
  --output-dir=/path/benchmark-output
```

Each prediction line must contain `sampleId`, `direction` (`LONG`, `SHORT`, or
`NONE`), `contextCutoff`, and `evidenceCutoffs`. The supported exported horizons
are `PT1H`, `PT4H`, and `PT24H`. Every declared cutoff must be
at or before that sample's `evaluationCutoff`; duplicate, missing, unknown, or
post-cutoff predictions are rejected. The output compares the deterministic
trend-direction rule with the AI directions using directional accuracy,
non-neutral coverage, and a gross directional-return proxy. The proxy excludes
fees, funding, slippage, execution and tradeability, and must not be reported
as profitability.

## Interactive Research Workflow

Story 0110 establishes the research-layer boundary:

```text
Java = canonical deterministic market/research truth
Python = validated, reusable, tested research logic
Jupyter = interactive exploration and hypothesis discovery
```

Jupyter does not replace the Java truth boundary or the validated Python
package. When exploratory code becomes reusable or important to correctness,
extract it into the structured Python package and test it there. Notebook 01
does not train a model; the 0109B structured experiment remains the location
for formal baselines and reproducible metrics.

### Start JupyterLab

From the repository root:

```text
python3 -m venv research/ml/.venv
research/ml/.venv/bin/pip install -e research/ml
research/ml/.venv/bin/jupyter lab
```

Open `research/notebooks/01_dataset_exploration.ipynb`. The notebook defaults
to the repository fixture for a deterministic smoke run. Set `DATASET_DIR` in
the first code cell to a Java export directory containing exactly
`dataset-manifest.json` and `samples.jsonl` before exploring runtime data.
The bundle is always loaded through `load_validated_bundle`; direct pandas
JSONL loading is intentionally not supported.

Use **Kernel -> Restart Kernel and Run All Cells** for a clean execution. The
notebook supports an empty eligible population and reports data readiness
without attempting plots that require observations.

Notebook outputs are exploratory and should be cleared before commit. Do not
commit large tables, plots, machine-specific paths, or sensitive runtime data.

## Plan Test Bench

`plan_bench` says if a rule for an entry, a stop and a target would have made money after costs, or if it was luck
(Story 0294). It reads the CSV files of `scripts/export-price-history.py`:

```text
PYTHONPATH=src python3 -m plan_bench run \
  --rules plans/first-rules.json --prices <folder> --journal plans/journal.jsonl
PYTHONPATH=src python3 -m plan_bench filter \
  --rules plans/first-filter.json --prices <folder> --journal plans/journal.jsonl
PYTHONPATH=src python3 -m plan_bench judge --rule <identifier> \
  --rules plans/first-rules.json --prices <folder> --journal plans/journal.jsonl
```

The folder holds `eurusd*.csv` or `eurusd/*.csv`, and the same for each market of the rules file. Candles of one minute
to one hour work.

With `--spreads <folder>`, the usual spread of each hour replaces the fixed cost, and `otherCostPips` covers the rest
(Story 0295). The folder holds one answer of Market Data for each market:

```text
curl -fsS http://127.0.0.1:17083/api/v1/markets/<uuid>/usual-spreads -o <folder>/eurusd.json
```

The spreads are those of today, also for older prices, because candles do not contain them.

- **Rules first.** The rules file is written before the results are known. An idea that changes gets a new name.
- **Final part.** `run` removes every price from `finalFrom` on. Only `judge` reads them, once for each rule, and only for
  a rule that passed `run`.
- **Filter.** `filter` trains one simple model for all the ideas with the same stop and target, and keeps the trades with
  an expected gain (Story 0296). It learns from closed trades only, and must also beat a model that learned from mixed-up
  facts. Each filter counts as one more attempt.
- **Journal.** Every attempt is kept, also a failed one. The more rules are tried, the stricter the verdict. Never delete a
  line, and never start a new journal to get a better verdict.
- **Verdict.** `WORTH_A_FINAL_CHECK` then `PROVEN`; `NO_ADVANTAGE` when even the best case is under 0.1 R; and
  `NOT_ENOUGH_DATA` for everything else.

A verdict is exploratory. It is not the validation evidence of ADR-038 and ADR-101, it enables no strategy, and only the
human engineer decides. Swaps, announcements and fills worse than the stop inside one candle are not included.

## Hypotheses of an LLM

`plan_bench.conditions` judges claims "when these facts are true, the next four hours move more (or less) than
`RANGE_4H_V1` says" (Story 0321). `plans/conditions-dossier.md` is all that the LLM receives, and
`plans/conditions-obvious.json` holds the obvious ideas that it must beat. The search and the confirmation run once each.

The LLM is asked through Trading OS, once, by a command of Market Intelligence. It sends the dossier and the facts of
`plans/conditions-facts.json` to the AI Engine (`POST /internal/v1/condition-discovery`) and writes the answer:

```text
--research.conditions.discovery.enabled=true
--research.conditions.discovery.dossier=plans/conditions-dossier.md
--research.conditions.discovery.facts=plans/conditions-facts.json
--research.conditions.discovery.model=gpt-5.6-luna
--research.conditions.discovery.output=plans/conditions-llm.json
```

## Economic Announcements

`plan_bench.announcements` measures what surrounds a release and whether its time improves the four-hour forecast
(Story 0317, results in its `report.md`). `plans/announcements.csv` holds the past release times, built by
`plan_bench.announcement_dates` from the pages of the publishers.

`plan_bench.widening` learns the frozen table of `RANGE_4H_V2` and checks it on older prices (Story 0320). The table is
`market-intelligence/src/main/resources/forecast/range-4h-v2.csv`; it is never calculated again.
