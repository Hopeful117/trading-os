# Story 0312: SonarQube Judges the Code Added From Today

**Status:** Requested by Ludo on 2026-12-30, developed, waiting for the review
**Modules:** all the Java modules and `trading-os-web` (analysis configuration only)
**Relevant ADRs:** None

## Goal

SonarQube is red only when new code brings a defect or has too few tests.

## Problem

SonarQube counts as new all the code since the previous version. The version of the modules never changes, so "new" meant everything since
September. The result was always red, and a real new defect did not show.

## What Changes

Each module announces the version `2026-12-30` to SonarQube with `sonar.projectVersion`. SonarQube then starts "new code" at the last
analysis of the old version. The version of the Maven modules and the quality thresholds do not change. The old alerts stay visible.

## Limits

- Defects that arrive on `main` before this change is merged count as old.
- The next time, a new date in the nine files moves the start again. It should stay rare: each move takes the open alerts out of the gate.

## Acceptance Criteria

- [x] Checked on a temporary SonarQube 26.7, the same version as the local server, with a Java module and a small TypeScript project: an old
  defect no longer fails the gate, and the start does not move at the next analysis.
- [x] In the Java project, a defect added after the change fails the gate again.
- [ ] Confirmed on the local server by the first analysis of `main` after the merge.
