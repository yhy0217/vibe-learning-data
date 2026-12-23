---
name: choose-tests-for-changes-backend
description: >
  Analyze backend code changes and decide which tests they require.
  Use any time a backend coding task looks finished and before pushing a
  branch — including each push in a stacked series — even when nothing
  asked for tests or the change looks too small to need one.
paths:
  - "**"
metadata:
  id: 1f393131-2964-4309-9307-a7dec6f5dbd8
  version: 2
  product_area: QUALITY_TOOLING
---

# Choose Tests for Changes (Backend)

## Phase 0 — Gather the Diff

```bash
git fetch origin <base>   # if the branch was resynced onto a newer base
git diff "$(git merge-base <base> HEAD)"
git status --short
```

Fetch first so merge-base reflects the current remote state.

`green` is always a commit on `main` that has fully passed CI,
not a divergent line of history — so there's no real conflict between "the branch's fork point"
and "the PR's base." Resolve `<base>` by priority:

1. the open PR's declared base branch, from `gh pr view --json baseRefName` (commonly `main`, but
   a stacked PR's base is another feature branch, not `main`)
2. with no open PR, the branch below this one in `gh stack view --json`
3. `git merge-base HEAD origin/main` as a last resort — disclose when this fallback is used, no
   need to hard-stop and ask.

## Phase 1 — Classify each changed production file

Fully defer to [`kotlin-testing/SKILL.md`](../kotlin-testing/SKILL.md) for the unit vs component vs integration
bar — it already owns the monolith-diamond vs non-monolith-two-class distinction; this skill does
not restate it. Phase 1 here is: invoke the `kotlin-testing` skill (or read `../kotlin-testing/SKILL.md`
directly if it can't be invoked) with the diff for each changed production file, and record its
classification per file as one of:

- **Unit test required**
- **Component test required**
- **Integration test required** (MVIC — minimum viable integration coverage; usually one happy-path test per ingress point)
- **None — No Test Needed**, or a change that consists only of prod/staging settings values (value-only, not new setting code — these aren't testable at any of these levels)

## Phase 2 — Find affected test targets

```bash
# 1. Find the owning target(s) for each changed source file:
bazel query -k "rdeps(<file's package>:*, <changed_file_label>, 1)"

# 2. Find affected test targets, scoped to the changed file's own top-level module/sub-project:
bazel query -k "kind(test, rdeps(<module_scope>, <owning_target>, 2))"
```

Where:

- `<module_scope>` is the top-level project directory of the changed file — e.g. `//catalogs/...`,
  `//ads-server/ads-management/...`. For a file under the nested `backend/` monolith, scope to
  the specific `//backend/backend-<x>/...` sub-project — never `//backend/...` and never `//...`
  — derive `<x>` from the changed file's path: a file at `backend/backend-catalog/...` scopes to
  `//backend/backend-catalog/...`.
- Always run with `-k`/`--keep_going`: a broad universe otherwise aborts on the first unrelated
  build-graph failure (e.g. an OCI/image-pull package) in this monorepo.

Depth 2 is the default. It's precise for fine-grained per-directory targets, but under-reports
for coarse whole-module glob targets (a single `kt_jvm_library` covering an entire module's
`src/main/kotlin`) and for monolith cross-sub-project effects that only surface through the
shared `backend_functional_test_module` testFixtures hub — those need depth 3 to catch.

If depth 2 returns suspiciously few results (e.g. 0), or the owning target is a whole-module
glob rather than a per-directory target, re-run once at depth 3 — still scoped to the single
sub-project, never widened to the whole monolith or `//...`. If depth 3 returns more than 100
targets, that's a signal the graph is dominated by shared infra hubs rather than real feature
coupling: stop trusting the query at that point: report what the query returned (the count and
the target you queried) and ask the user how to narrow the scope, rather than running everything
it returns.

## Phase 3 — Act on the Classification

A single file can require more than one tier at once (for example, both a unit
test and a component test) — apply every row below that matches, not just the first.

- **Unit test required** → invoke [`kotlin-testing`](../kotlin-testing/SKILL.md) (it covers unit-test authoring guidance, not just level selection).
- **Component test required** → invoke [`create-component-test`](../create-component-test/SKILL.md).
- **Integration test required** → invoke [`kotlin-testing`](../kotlin-testing/SKILL.md), telling it the test needs the MVIC (minimum viable integration coverage) framing and integration-test template, whether authoring a new test or reworking an existing one.
- **None** → no dispatch, output `Next step: no new test`.

## Phase 4 — Validate

Component and integration targets share the same config, so run them together in one command;
unit targets use a different config and run separately.

If Phase 1 required a test for a file but Phase 2 found zero existing targets for it, output
`Validation (unit):` or `Validation (component/integration):` (whichever tier applies) as
`no existing target found for <path> — a new test file must be created before validation can run`
for that file and skip it in the bazel commands below.

```bash
bazel test <unit test targets> --config=remote_cache
bazel test <component test targets> <integration test targets> --config=faire_remote_executor
```

No numeric cap on test count — the bound is "affected-targets-only" from Phase 2, not a count.

If Phase 2's target-selection itself fails or can't resolve confidently (e.g. no
merge-base, `bazel query` errors), the skill does **not** silently fall back to running a broad
test set — integration tests are too expensive for that to be a safe default. Instead it reports
the blocker (what failed, what it would take to resolve), and asks rather than guesses.

## Output format

A mandatory, per-file labeled-line protocol covering backend's three test tiers
(no snapshot/E2E tier here):

```text
Classification: <path> — <tier[, tier…]> — <reason>
Next step: <kotlin-testing | create-component-test | no new test>
(repeat this `Next step:` line once per required tier if a file needs more than one)
…repeat per production file…
Validation (unit): <unit test targets> --config=remote_cache | none
Validation (component/integration): <component/integration test targets> --config=faire_remote_executor | none
```

Example, for a two-file diff:

```text
Classification: src/main/kotlin/Foo.kt — unit test — pure function, no I/O
Next step: kotlin-testing
Classification: src/main/kotlin/BarService.kt — component test — calls downstream HTTP client
Next step: create-component-test
Validation (unit): //src/test/kotlin:FooTest --config=remote_cache
Validation (component/integration): //src/test/kotlin:BarServiceTest --config=faire_remote_executor
```

Example, for a single file needing two tiers:

```text
Classification: src/main/kotlin/BazRepository.kt — unit test, component test — pure logic layer plus downstream DB client
Next step: kotlin-testing
Next step: create-component-test
```

Every complete-diff classification reply must include these labeled lines — no narrative-only
Phase 0/1 analysis in place of them. `Next step` never says "both"; split into separate
per-file lines when a file needs more than one action. When more than one tier applies to the
same file, list them comma-separated in the `Classification:` line (e.g. "unit test, component
test").

## When to Run This

Use this skill any time a backend coding task looks finished and before pushing a branch —
including each push in a stacked series — even when nothing asked
for tests or the change looks too small to need one.
