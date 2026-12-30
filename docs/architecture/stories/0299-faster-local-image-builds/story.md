# Story 0299: Faster Builds of the Local Images

**Status:** Approved by Ludo on 2026-12-30, developed, waiting for the review
**Modules:** Dockerfiles of the seven Java services, `trading-os-web` (build context only)
**Relevant ADRs:** None

## Goal

Wait less for `docker compose up --build` after a change of code.

## Problem

Six of the seven Java images downloaded all their Maven dependencies again at each change of code, 700 to 950 files each.
`market-intelligence` did it again at each change of its `pom.xml`. The build of the site also received the local `node_modules`.

## Scope

1. Each Java service keeps its Maven repository between two builds, in a Docker build cache of its own.
2. The local modules (`risk-domain`, `secret-crypto`, `ctrader-openapi-technical`) are installed in the same step as the service. So a build
   still works when Docker has cleaned the kept repository.
3. The build of the site ignores `node_modules`, `dist`, `coverage` and `.angular`.

## Out of Scope

- The content of the final images, the Compose file, the ports and the data.
- The tests. They run in the CI, and these builds already skipped them.

## Acceptance Criteria

- [x] The eight images are built.
- [x] A build after a change of code downloads nothing from Maven Central.
- [x] The final images still contain the local modules, and Eureka starts from its image.
- [ ] The complete stack starts on the installation of Ludo.

## Measurements

One changed line in each of the seven Java services, three builds at a time, in a cloud container with 4 processors:

| Build | Total |
| --- | --- |
| Before | 166 s |
| After | 88 s |

The gain for `market-intelligence` is overestimated, because the test had not kept its previous dependency layer. The first build after this
change still downloads everything once.
