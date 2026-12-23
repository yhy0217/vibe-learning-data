---
name: test-coverage-check
description: >
  Grades whether this diff's test coverage is actually good, not just
  present, across three levels (unit, visual, E2E) — calls out what's
  insufficient or not needed, per level, with a reason. Called by
  test-coverage-check-frontend/android/ios; use when one of those runs.
include_summary: true
hidden: true
metadata:
  product_area: AI_TOOLS
  id: d6e284f1-d3d5-42f5-aaad-f3cbe50fa052
  version: 4
---

# Test Coverage Check

Grade whether a test would pass sign-off, not whether a test file
exists. This is a qualitative verdict, not a quantitative one: never
report a coverage percentage, a test count, or lines/branches touched —
only whether the tests that exist, or could be added, actually validate
the changed behavior. A test existing is not enough: check whether it
pins the new/changed behavior, or is theater — asserts nothing
meaningful, mocks the exact thing that changed, or snapshots the wrong
view. Every repo has a pre-push rule, `choose-tests-for-changes-<repo>`,
that decides which levels a diff needs; this skill does not re-run that
decision — it checks whether the resulting test actually holds up.

Grade all three levels independently, on one shared scale. A
visual-only diff still gets its own E2E check, which may correctly land
on `n_a`.

All three levels, and every skill they delegate to, share the diff and
changed-files context the caller already established. Don't re-fetch or
re-confirm it via `git diff`, `git log`, `gh pr diff`, or similar — reuse
it.

## Vocabulary

Every level grades to exactly one of:

- `sufficient` — a test exists (or an existing one still applies) and
  actually pins the changed behavior.
- `insufficient` — no such test right now, for any reason: one is
  writable but missing, an existing one is stale (still exercises the
  old contract), or the only way to cover this needs a third-party/live
  dependency no mock or test environment can stand in for. All three
  reasons collapse to this one status — say which one it was in
  `reason`; a sentence, not a fourth enum value.
- `n_a` — not needed: no logic/visual/CUJ change of this kind is in the
  diff at all.

## 1. Unit / component → `unit`

Find this repo's unit-testing convention skill (commonly
`writing-unit-tests-<repo>`) and read it — no such skill → `n_a`. Applies
when `choose-tests-for-changes-<repo>` would call for a unit/component
test on added or changed logic, not a purely visual change (level 2).
Don't take an existing test at face value: it's `sufficient` only if it
pins the new/changed behavior (a specific input/output pair, a new
branch); it's `insufficient` if it only proves "doesn't throw," mocks out
the very dependency under test, or the changed logic needs a third-party/
live call no mock can stand in for.

## 2. Visual → `visual`

Find this repo's screenshot/snapshot convention skill (commonly
`screenshot-testing-frontend`, `screenshot-testing-android`, or
`snapshot-testing-ios`) — no such skill → `n_a`. Applies when the diff
changes a rendered view's visual state. `sufficient` requires a
screenshot/snapshot test covering the changed view **in the state that
changed** — a headless-DOM/RTL test never satisfies this. Otherwise
`insufficient`, whether because no such test exists yet or because no
static capture can represent the result (e.g. motion/timing in a running
animation).

## 3. E2E, including staleness → `e2e`

Find whichever skill(s) cover brand-new-surface detection, staleness
detection, and this repo's E2E authoring idiom (commonly
`cuj-impact-check-<repo>`, `e2e-impact-check-<repo>`, a Playwright/Maestro
convention skill) — often split across several, not one; a missing
detector only skips its own half, not the whole level. Applies when
`choose-tests-for-changes-<repo>` would call for an E2E spec — a
CUJ-level journey, not a page-internal change. A spec merely existing
isn't the bar: challenge whether it still asserts the contract this diff
changed.

- A covered CUJ whose assertions this diff doesn't touch → `sufficient`.
- An existing spec still depending on the changed contract, unmodified →
  `insufficient` (stale) — the same mock-theater challenge as level 1
  applies (a stub whose return value wasn't updated to the new contract
  is stale, not sufficient).
- Brand-new surface, zero spec → `insufficient`, whether because one is
  writable or because it needs a third-party/live endpoint no test
  environment can reach.
- An existing CUJ page or flow whose behavior this diff changes, with no
  spec asserting that behavior → `insufficient`. A missing new route is
  not a reason for `n_a`: the absence of a spec on a changed CUJ is the
  gap. `n_a` only when the diff sits off every CUJ or changes nothing a
  user can do, per the CUJ detectors above.

## Output

```json
{
  "levels": {
    "unit": {
      "score": "sufficient|insufficient|n_a",
      "reason": "<up to 50 words, no parentheses>"
    },
    "visual": {
      "score": "sufficient|insufficient|n_a",
      "reason": "<up to 50 words, no parentheses>"
    },
    "e2e": {
      "score": "sufficient|insufficient|n_a",
      "reason": "<up to 50 words, no parentheses>"
    }
  },
  "summary": "test-coverage-quality v<version> unit=<score>: <reason>\ntest-coverage-quality v<version> visual=<score>: <reason>\ntest-coverage-quality v<version> e2e=<score>: <reason>"
}
```

`summary` is plain text, not JSON — three lines, one per tier, so a bot
can regex each independently without parsing a blob. This skill is
`hidden: true`, so Faire Review hides the lines on the PR; do not wrap
them yourself. `<version>` is this skill's own `metadata.version`.

Example: `test-coverage-quality v4 unit=insufficient: no test pins the new discount branch`.

When Faire Review triggers this skill directly, never emit a finding —
always `"findings": []`. `summary` (hidden) is the only PR-facing output.

When `agentic-testing-check` reads this file as a nested step instead,
only `levels` is for it — never emit findings or `summary` there, or it
duplicates this skill's own direct run.

## Output artifact for the agentic-testing pipeline

On a direct run only (never on a nested read), also write `levels` to
`test_coverage.json` in the same artifact directory as `pr.diff`/
`changed_lines.json`, conforming to
`references/coverage-output.schema.json` (worked example:
`references/output-example.json`). This is the hand-off artifact both
`agentic-testing-check`'s own nested step and the later agentic-testing
pipeline (test-plan generation) read instead of re-deriving `levels`
from scratch. Stamp `schema_version`, `commit_sha`, and `generated_at`
so a downstream reader — possibly running later, against a different
working directory — can tell whether the artifact still applies.
