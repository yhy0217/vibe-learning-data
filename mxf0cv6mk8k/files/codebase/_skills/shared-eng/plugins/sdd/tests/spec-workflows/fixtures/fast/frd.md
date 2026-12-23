---
last_modified_at: "2026-01-01T00:00:00Z"
---

# Quick change: Remove fixtureLegacyFlag

**Source**: description
**Change ID**: 20260101-fast-fixture
**Date**: 2026-01-01
**Context files**: context/notes.md

## What's changing

Remove the deprecated `fixtureLegacyFlag` and update its single call site.

## Context gathered

The flag defaults to false and has one remaining call site.

## Requirements

- **FR-001**: Remove the `fixtureLegacyFlag` usage from its call site
- **FR-002**: Delete the `fixtureLegacyFlag` definition

## Acceptance criteria

- [ ] The call site no longer references the flag
- [ ] The flag definition is deleted

## Affected area

- **Files**: `fixtures/src/main/kotlin/com/faire/fixtures/FixtureCaller.kt`
- **Existing tests**: `fixtures/src/test/kotlin/com/faire/fixtures/FixtureCallerTest.kt`

## Out of scope

- Any behavior change beyond removing the flag
