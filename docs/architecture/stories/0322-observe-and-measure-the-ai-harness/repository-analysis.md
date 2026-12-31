# Story 0322 — Repository Analysis

2026-12-31, branch `claude/story-0322-ai-harness-observability` from `origin/main`.

## Call paths

All interpretation calls cross one port, `AiEnginePort`, implemented by `HttpAiEngineAdapter` when
`ai.engine.enabled=true`.

| Path | Caller |
|---|---|
| Research (interpretation, final synthesis, discovery) | `ResearchApplicationService` → `HttpAiAnalysisCapability` |
| Analysis execution | `HttpAiEngineDomainCapability` |
| Opportunity interpretation | `OpportunityInterpretationOrchestrationService`, through an analysis execution |

So one point is enough to record. Condition discovery (Story 0321) uses another port and stays outside.

## How a call ends

Both capabilities call `submit`, then poll `result` and `progress`, and `cancel` after 30 s.

* `result` returns a value only for `COMPLETED` and `PARTIAL`.
* A failure is seen through `progress`, which gives an error type and no message.
* After a timeout the engine may still be running and its late answer is never read.
* A refused submit throws.

## What the model receives

* The two providers, `chatgpt.py` and `openai.py`, each build their own instruction, and they differ. The ChatGPT one
  also sends an output schema.
* The user message is the `InterpretationRequest` as JSON. The OpenAI provider excludes `policy` and `trace`, as the
  ChatGPT one does.
* Market Intelligence sends only `publicSections()` of the context.
* When the answer is not valid JSON, does not fit the schema or cites an unknown reference, the raw text is lost.

So Market Intelligence cannot rebuild what was sent: the AI Engine has to report it.

## Persistence

* Market Intelligence uses PostgreSQL with Flyway; the last migration is `V43`. Hibernate validates the schema. Recent
  stores use JDBC (`JdbcRangeForecastStore`).
* The AI Engine keeps executions in memory and persists only its OAuth data. ADR-101 keeps persistence out of it.

## ADRs

* ADR-101: bounded context through `AiEnginePort`, no persistence in the AI Engine, model and prompt versions on research
  that uses AI. The plan follows it.
* ADR-038 (strategy validation) and ADR-097 (ML-01 partitioning) do not govern this harness.
* DevLog established no governing decision.

No new ADR is needed: no responsibility moves.

## Risks

* The research objective is free text of the user and is stored in the record. Accepted on 2026-12-31.
* A record can be large: the context limit is 256,000 bytes.
* A change of the accepted response is a change of an internal contract between two services that deploy separately:
  the new field must be optional.
* A call may be repeated with the same `executionId`; the record needs its own key.
