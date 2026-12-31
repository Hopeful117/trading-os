# Measure of the AI harness (Story 0322)

A case is what the model receives for one call. The measure replays the cases and checks the answers by code.

1. Export recorded calls, from the repository root: `scripts/export-ai-cases.sh /tmp/cases`. The research objective is
   replaced. **Read the files before copying any of them into `cases/`.**
2. A variant is a copy of a case with a section removed from `request.authorized_context.sections` or marked
   unavailable. Add the section to `missing` and name the original in `variantOf`.
3. Run by hand, on the configured model. Each case runs 3 times and costs 3 calls:

       docker cp ai-engine/evaluation/cases ai-engine:/tmp/cases
       docker exec ai-engine python -m app.evaluation --cases /tmp/cases --report /tmp/report.json
       docker cp ai-engine:/tmp/report.json ai-engine/evaluation/

It stops on an expired sign-in and writes no report. A fallback provider is ignored.

| Check | Flags |
|---|---|
| references | an evidence reference which is not authorized |
| numbers | a number of the answer which the context does not give at the precision written |
| missingData | a missing or stale section which `missingInformation` and `uncertainty` do not name |
| noOrder | a sentence which reads like a size or an order |

The last three are text rules and can be wrong: read what they flag, and a sample of at least 10 answers, before
trusting a count. A rejected answer is checked too, and is not counted as completed.
