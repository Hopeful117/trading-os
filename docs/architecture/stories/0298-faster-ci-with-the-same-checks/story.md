# Story 0298: A Faster CI With the Same Checks

**Status:** Developed at the request of Ludo, waiting for the review
**Modules:** CI workflow, `gateway` (test configuration only)
**Relevant ADRs:** ADR-039 (SonarQube on the self-hosted runner, fail-closed)

## Goal

Wait less for the CI, without removing a test, a coverage threshold or a security rule.

## Problem

Measured on 2026-12-30:

- A pull request takes 3 to 4 minutes. `trading-core` and `market-intelligence` set this time, with about 2 min 45 each.
- All modules shared one Maven cache, saved by the job that finished first. It held 19 MB, so each job downloaded 600 to 750 files again.
- A failing test ran the whole module three times. One failure of `market-intelligence` took 9 min 22 to be reported.
- The Gateway routing tests spent 38 of their 46 seconds waiting for the shutdown of a server without connections.
- On `main`, the last 100 runs have no success. The SonarQube server did not answer, and three modules could not find their local
  libraries. Nine jobs failed one after the other, for 9 minutes.

## Scope

1. One Maven cache per module.
2. Retry a build only after a download failure, with `scripts/ci-verify-module.sh`.
3. No idle wait at the shutdown of the Gateway in its tests. Production does not change.
4. Check once that SonarQube answers before the nine analyses. If not, the run still fails, but at once.
5. Give the Sonar analysis the local libraries of `trading-core`, `broker-service` and `market-data`.

## Out of Scope

- The names of the required checks, the coverage thresholds and the rules of the `main` branch.
- The build of the images on the computer of Ludo.

## Tried and Rejected

- **Two test processes per module.** `market-intelligence` has a test on a fixed port, which failed, and the machine was overloaded.
- **Reduced JIT compilation.** Slower on `trading-core` (4 min 23 against 3 min 38 side by side), and 6 tests failed.
- **Skipping the tests for documentation.** Only 1 of the last 20 pull requests changed documentation alone.

## Acceptance Criteria

- [x] The Gateway still runs its 62 tests.
- [x] A test, coverage or compilation failure is reported after one run. A download failure is still retried.
- [x] The number of tests of each module is the same as before, in the CI, and every coverage threshold passes.
- [x] A second run uses the new caches.
- [ ] The Sonar analysis passes on `main` with the server started. This cannot be checked from a pull request.

## Measurements in the CI

Run 52768072078 (before) and run 52772229819 (first run after, all caches still empty):

- `gateway`: Maven build from 1 min 09 to 35 s. 62 tests both times.
- `trading-core` 1385 tests, `market-intelligence` 1353, `market-data` 534, `broker-service` 524: same numbers both times.
- The first run fills the new caches, so its total time shows no gain yet.

Second run, 52774043555, with the caches filled: no module downloads anything from Maven Central.

- The nine jobs use 688 s of machine time, against 800 s before.
- The wait for a green pull request does not change: 3 min 19, against 3 min 16. It depends on the tests of `market-intelligence` and
  `trading-core`, whose duration varies from one runner to another.
- The clear gain is on a failure, which is reported after one run of the tests and not three.
