# Story 0304: One Owner per Historical Reconstruction

**Status:** Requested by Ludo on 2026-12-30, developed, waiting for the review
**Modules:** `market-intelligence`
**Relevant ADRs:** None

## Goal

Two starts of the same historical reconstruction at the same time give one owner, always. The CI no longer fails at random because of this.

## Problem

`saveIfAbsent` saved the entity, which first reads the row. When the row of the other start was just committed, the save became an update: it
replaced the lease of the first owner and answered "inserted". Both starts then believed that they owned the work.

The test `concurrentLifecycleInsertHasOneWinnerAndOneDuplicate` showed this at random. The CI hid it, because it ran a failed module again.

## Scope

- Insert the row in one statement that changes nothing when the row exists.
- A new test inserts twice, one after the other. It failed every time before the correction.

## Out of Scope

- Orders, risk, live analyses and the database schema. Only the offline historical research uses this code.

## Acceptance Criteria

- [x] The second insert answers "not inserted" and the lease of the first owner does not change.
- [x] All the tests and the coverage check of `market-intelligence` pass.
