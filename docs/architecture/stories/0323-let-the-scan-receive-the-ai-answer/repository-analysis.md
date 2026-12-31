# Story 0323 — Repository Analysis

2027-01-01, from `origin/main`.

* `intelligence.active.timeout=3s` (`ActiveAnalysisStrategy`) was the limit of the AI capability, which read it from
  its parameters. Deterministic capabilities have their own limits (1 to 5 s).
* `HttpAiEngineDomainCapability` uses it as its deadline and sends it as `maximumDurationMs`. Past it, the AI Engine
  also marks the execution failed, even if the model answered.
* On its own timeout the capability returns `noOpportunity(..., DEGRADED)`. The coordinator keeps the state
  `COMPLETED` and reads no diagnostic: the warning is lost.
* `intelligenceCapabilityExecutor` / `LocalCapabilityExecutor` is one pool of 4 threads for all capabilities of all
  markets. The wait of a capability starts when it is awaited, queued or not. **Raising the limit alone would let a few
  AI calls hold the threads and make deterministic capabilities time out.**
* The AI Engine also has 4 threads.
* Scans are dispatched on virtual threads (`analysisExecutionDispatcherExecutor`), so a longer analysis blocks no
  request.
* `pipeline.process` runs after all capabilities: with option A, opportunities of a market arrive when its AI ends.
* No strategy reads AI findings. They appear in the evidence of the scan (`ActiveScanResultProjection`).
* Opportunity interpretation registers a `PASSIVE` analysis, and the passive plan holds no AI capability. Story 0322
  listed it as a third path to the engine: that was wrong.
* One message was about 154,000 characters, so each market scanned is a large call on the trader's ChatGPT sign-in.

Not checked: how the decision workspace shows AI findings.
