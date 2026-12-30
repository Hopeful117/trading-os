# Repository Quality Tooling

Trading OS keeps every Maven service independent. There is no root Maven
aggregator, so verification and SonarQube analysis run once per Java module.
The Angular application is also verified and analyzed as its own project.

## Local verification and coverage

Run all eight Maven `verify` lifecycles, generate JaCoCo XML reports, run the
Angular tests with LCOV, and build the production frontend:

```bash
./scripts/quality-verify.sh
```

The script fails on the first failed test, missing coverage report, dependency
installation failure, or frontend build failure. Reports are generated at:

- `<module>/target/site/jacoco/jacoco.xml` for each Java module;
- `trading-os-web/coverage/trading-os-web/lcov.info` for Angular.

Generated reports and scanner work directories are ignored by Git.

## Local SonarQube infrastructure

The intended analysis target is the developer's existing local SonarQube
(Community Build 26.7) already running persistently at
<http://localhost:9000> under `dev-tools/sonarqube-26.7.0.124771`. The pinned
Docker Compose stack below exists as an isolated alternative and must never be
run as a second parallel instance:

SonarQube Community Build and its dedicated PostgreSQL database are isolated
from the application Compose stack, network, databases, and startup lifecycle:

```bash
docker compose -f docker-compose.sonar.yml up -d
docker compose -f docker-compose.sonar.yml down
```

The pinned local stack exposes SonarQube at <http://localhost:9000>. The default
database password is for local development only. Override it before first
startup when needed:

```bash
SONAR_DB_PASSWORD='<local-password>' docker compose -f docker-compose.sonar.yml up -d
```

Create analysis projects and a token in SonarQube. Do not store the token or
database password in repository files.

## Authenticated scans

Only run scans against an explicitly approved server and token:

```bash
export SONAR_HOST_URL=http://localhost:9000
export SONAR_TOKEN='<analysis-token>'
./scripts/quality-scan.sh
```

The script refuses to start without both environment variables. It first runs
the complete local verification, then scans each Maven module and the frontend
independently. Every scanner waits for its Quality Gate and returns a failure
when analysis, upload, or the gate fails. The Maven scanner is pinned in the
script; the frontend scanner is pinned in `package-lock.json`.

## New-code Quality Gate

Configure the initial Clean-as-You-Code gate on the SonarQube server for every
`trading-os:*` project:

- no new high-severity bugs;
- no new high-severity vulnerabilities;
- all new Security Hotspots reviewed;
- new-code coverage at least 80%;
- new-code duplication at most 3%.

The server owns gate configuration and the new-code definition. Repository
scripts enforce its result but do not attempt to mutate server policy.

The server counts as new the code since the previous version. Every project
announces its version with `sonar.projectVersion` (in the `pom.xml` of each Java
module and in `trading-os-web/sonar-project.properties`). Changing this value
moves the start of new code to the last analysis of the old value, and takes the
open alerts out of the gate. Change it rarely, in all nine files, and only with
the agreement of the human engineer.

SonarQube supplements tests, ADR validation, architecture review, migration
review, and human Code Review. It does not replace any of them.

## Continuous Integration

`.github/workflows/quality.yml` enforces quality on every pull request and
on push to `main`:

### PR runs (GitHub-hosted)

1. **Backend Quality** (matrix): JDK 21 `clean verify` per Maven module with
   Surefire, JaCoCo, and compiled-classes artifacts uploaded per module.
   Each module has its own Maven cache. `scripts/ci-verify-module.sh` retries
   download failures only; a failing test is reported after one run.
2. **Frontend Quality**: Node 22, `npm ci`, Prettier check (blocking),
   Vitest coverage (LINE >=80%), production build, coverage artifact.
3. **Coverage Summary**: per-module INSTRUCTION/LINE/BRANCH/COMPLEXITY/METHOD/
   CLASS metrics from JaCoCo XML plus the frontend Vitest summary.
4. **Trading OS Quality Gate**: aggregate required check; fails unless the
   backend and frontend quality jobs succeeded.

### Push/dispatch runs (self-hosted, Sonar analysis)

5. **SonarQube Availability**: one quick check that the local server answers.
   When it does not, the run fails here and the analyses are not started.
6. **SonarQube Quality** (matrix): Self-hosted runner scans 9 projects in
   parallel. Downloads artifacts from GitHub-hosted jobs. Each scanner waits
   for its Quality Gate (`-Dsonar.qualitygate.wait=true`). All failure modes
   are fail-closed.

### Security boundary

PRs run only on GitHub-hosted runners (deterministic quality checks).
Self-hosted Sonar analysis only runs on push to `main` or manual dispatch.
This prevents untrusted fork/workflow-modification code from executing on the
local machine.

### Blocking semantics

All failure modes block CI:
- Quality Gate failure
- Scanner failure
- Auth failure
- Sonar unavailable
- Missing artifact

No `continue-on-error` is used. See ADR-039 for architecture details.

## Reproduce locally

```bash
./scripts/quality-scan.sh   # verify + coverage + all Sonar scans + gates
```

## Pull Request Quality Policy

- persistent changes must be proposed through pull requests;
- `Trading OS Quality Gate` is a required merge check;
- `SonarQube Quality` is a required merge check (main only);
- direct pushes to `main` are not part of the normal engineering workflow.

## Deterministic Market Facts Testing

Market Facts and other deterministic decision-support foundations require both
structural coverage and semantic coverage. JaCoCo/Sonar line coverage remains a
quality gate, but a high line percentage does not prove temporal or provider
contract correctness.

Market Facts tests must use deterministic clocks and provider-shaped OHLC
evidence where the completed/open state is explicit. Focused tests must cover
temporal boundaries, normalized-versus-provider evidence, duplicates and
conflicts, freshness, status/diagnostic consistency, and negative scenarios
that attempt to falsify `AVAILABLE`.

Every correctness defect found during runtime validation must first become a
minimal deterministic regression test that reproduces the failure, then the
production correction, followed by the relevant regression and module suite.
Provider adapter and service integration tests should preserve the real
provider-shaped boundary rather than mocking away the behavior that failed.

Lightweight parameterized or generated tests are preferred for repeated
temporal invariants when the existing test stack expresses them clearly. A new
property-testing dependency is not justified for Story 0069; deterministic
parameterized fixtures provide sufficient value without adding framework cost.
