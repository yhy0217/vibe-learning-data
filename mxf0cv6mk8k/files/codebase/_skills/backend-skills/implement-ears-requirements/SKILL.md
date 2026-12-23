---
name: implement-ears-requirements
description: >
  Drive code to satisfy a `.ears` requirements file — check each requirement against the
  implementation, write a failing test for each violation, fix the code, and iterate until the
  tests prove convergence. Use this whenever someone asks to make the code match the requirements,
  says "implement the .ears file", "does the code satisfy these requirements?", "converge the code
  on the spec", "the requirements changed, update the code", "make INSIDER-7 actually work", or
  hands over a `code-defect` finding from PR-comment triage. Trigger it even when the user says
  "check" rather than "fix" and even when they name a single requirement ID rather than a file.
  Do NOT use it to change requirement text — requirements are the input here, not the output (see
  `update-ears-from-pr-comments`) — and do NOT use it for a read-only audit with no code changes.
paths:
  - "**/*.ears"
  - .agents/feature-guides/ears-notation.md
metadata:
  product_area: AI_TOOLS
  id: 84262385-ddb8-4c62-9567-a9fce5d7e7d5
  version: 4
---

# Implement EARS requirements

A `.ears` file states what the system must do. This skill makes the code do it: check every
requirement against the implementation, and for each one that is violated, drive the code to
satisfy it — then prove it with a test rather than asserting it.

The requirements are the source of truth. That is the whole point of the workflow, and it is also
the danger: a requirement that is ambiguous, unfalsifiable, or self-contradictory will happily
produce bad code if you converge on it without noticing. Step 1 exists to catch that before you
touch anything.

**Read `.agents/feature-guides/ears-notation.md` first.** You cannot check a requirement you have
misparsed, and the keyword semantics decide what the requirement actually promises — a `WHILE`
clause is a state the behavior must hold throughout, a `WHEN` clause fires once at a trigger, and
confusing them changes what code satisfies the requirement.

## Core principles

- **A test is the only proof of convergence.** "The code now looks right" is not convergence. For
  each violation, write the test that fails against current code, then fix until it passes. This
  turns convergence from your judgment into a green run, and it stops the requirement from
  silently regressing later. A requirement you fixed without a test is reported as fixed-unproven,
  not fixed.
- **Never weaken a test to reach green.** Deleting an assertion, loosening a matcher, or skipping
  a case to make the suite pass is the failure mode this loop is most prone to. If an existing test
  contradicts the requirement, that is a finding to escalate — the test may encode the old intent
  and only a human knows which is right. Stop and ask.
- **Never suppress.** No `@Suppress`, no disabled checks, no baseline additions to get past a
  violation. This is a hard repo rule and it applies with full force here.
- **Requirement text is read-only in this skill.** When a requirement turns out to be wrong,
  ambiguous, or unimplementable, stop and report — do not edit it to match the code. Editing the
  spec to fit the implementation defeats the entire workflow, and it is the single most damaging
  thing this skill could do.
- **Fix the narrowest thing.** Change the code that violates the requirement, not the code
  surrounding it. Refactors, cleanups, and improvements the requirement did not ask for do not
  belong in this change — they make it impossible to see which edit satisfied which requirement.
- **One requirement at a time.** Interdependent fixes applied together make oscillation
  undiagnosable.

## Workflow

### 1. Pre-flight: validate the requirements

Run `validate-ears-file` on the file before reading any code. Do not proceed past **error**-level
findings — a requirement that misuses a keyword does not mean what it appears to mean, and
implementing it as written will produce the wrong code.

Warning-level findings do not block, but two kinds must be surfaced before you start because they
make convergence impossible or meaningless:

- **Unfalsifiable requirements** — no test can fail them, so they can never be proven converged.
  Report them as `unverifiable` up front rather than discovering it mid-loop.
- **Internally inconsistent requirements** — two requirements gating the same condition with
  different patterns, or one contradicting another. You cannot converge on both. Ask which governs.

### 2. Build the requirement ledger

Parse the file into requirements. For each, record `{id, pattern, condition, required behavior}`.
Derive from the pattern what a violation would look like:

| Pattern            | Satisfied when                                                          |
| ------------------ | ----------------------------------------------------------------------- |
| ubiquitous         | the behavior holds unconditionally                                      |
| event-driven       | the behavior occurs on every occurrence of the trigger                  |
| state-driven       | the behavior holds throughout the state, and is not required outside it |
| optional-feature   | the behavior holds in configurations including the feature              |
| unwanted-behaviour | the handling occurs whenever the undesired condition arises             |

Note the negative half explicitly. `WHILE <state> THE system SHALL X` is violated both by failing
to do X during the state _and_, usually, by doing X outside it — check the spec's other
requirements to see whether the outside case is governed before assuming either.

### 3. Locate and assess

For each requirement, find the implementing code. Use the governing module as the boundary —
the `.ears` file's directory, and the `paths:` globs of the feature-guide `SKILL.md` beside it.

Assign a status:

- `proven-by-test` — a test cites the requirement with `@Requirement("<id>")` and asserts it. Find
  these by search first (`grep -rn '<id>' --include='*.kt'`) rather than by reading test bodies; the
  annotation exists so this is a lookup instead of a judgment. Cite the assertion's `file:line`. If
  a test clearly covers the requirement but carries no annotation, add the annotation — that is part
  of closing the gap, not a separate cleanup.
- `supported-by-code` — code honors it, but nothing tests it. **This is a gap to close**, not a
  pass: add the missing test even though no code change is needed.
- `violated` — code contradicts it. Cite the offending `file:line`.
- `unverifiable` — the requirement cannot be checked against anything concrete. Say why.

### 4. Plan, then get approval once

Present the ledger and the intended change per violated requirement — what code changes, what test
proves it, which test target runs. Get approval for the batch, then run the loop without stopping
for each individual fix.

Stop mid-loop only for: a product decision, a requirement that turns out to be wrong, or an
existing test that contradicts a requirement. Those need a human and cannot be resolved by
iterating harder.

### 5. The convergence loop

For each violated requirement, in ledger order:

1. **Write the failing test**, annotated `@Requirement("<id>")` (from
   `com.faire.test.Requirement`) so the next run finds it by search. Place it per `kotlin-testing` — prefer unit, then component;
   integration only for an ingress point. Run it and confirm it fails for the right reason. A test
   that passes before the fix is testing the wrong thing.
2. **Fix the code.** Narrowest change that satisfies the requirement.
3. **Run the target.** The new test plus all unit tests for that module.
4. **Re-check the ledger.** Did this fix violate a requirement that previously passed?

Then, after each requirement converges, re-run the full ledger check. Track iterations.

**Stopping conditions — stop at whichever comes first:**

- All requirements are `proven-by-test`, or `unverifiable` and reported as such. This is
  convergence.
- **Oscillation:** a requirement flips from satisfied to violated and back across two iterations.
  This means two requirements are in tension and no amount of iterating resolves it — stop
  immediately, report both requirement IDs and the code that cannot satisfy both, and ask which
  governs. Do not keep looping; the loop cannot fix a contradiction in its own input.
- **Iteration cap: 5 full ledger passes.** Hitting it means the requirements or the code are
  fighting you. Report where it stalled rather than continuing.
- Any escalation from step 4.

### 6. Validate

Per repo workflow, and not optional:

- Targeted tests via `run-bazel` for the modules you touched.
- **Detekt separately** — `bazel test` does not run it. Build the per-source-set detekt targets for
  every package you edited, or you will hand over work that fails CI on lint.
- `/simplify` on the generated code, per the repo's post-generation rule.

### 7. Report

State per requirement what happened and what proves it. Report honestly: a requirement you could
not converge, a test you could not write, or a fix you made without a test are all more useful
stated than smoothed over.

## Report structure

```markdown
# EARS convergence: <path to .ears file>

**Requirements:** <n> · **Converged:** <n> · **Escalated:** <n> · **Unverifiable:** <n>
**Ledger passes:** <n> · **Stopped because:** <converged | oscillation | cap | escalation>

| Req        | Status before | Status after   | Proof                                 |
| ---------- | ------------- | -------------- | ------------------------------------- |
| INSIDER-7  | violated      | proven-by-test | `AdminInsiderApiTest.kt:417`          |
| INSIDER-15 | unverifiable  | unverifiable   | complexity claim, no measurable bound |

## Changes

### INSIDER-7 — <one line on the requirement>

- **Was:** <what the code did, `file:line`>
- **Now:** <what it does, `file:line`>
- **Proof:** <test `file:line`> — failed before the fix, passes after
- **Validation:** <test target result> · detekt <result>

## Escalations

### INSIDER-2 vs INSIDER-4 — cannot converge on both

<The tension, the code that cannot satisfy both, and the decision needed.>
```

## What good looks like

- Every "converged" row points at a test that demonstrably failed before the fix. If you cannot
  say that, the row is `fixed-unproven` and says so.
- No requirement text changed. Check `git diff` on the `.ears` file before reporting — it must be
  empty.
- No test weakened. `git diff` on existing test files shows additions, not loosened assertions.
- Oscillation was reported, not iterated through. A loop that runs to the cap without noticing two
  requirements in tension has wasted five passes to produce the answer it had after two.
- `supported-by-code` requirements ended the run with tests, so the next run finds them
  `proven-by-test` and the spec is progressively locked down rather than re-derived every time.
- Every requirement is cited by at least one `@Requirement` annotation, or is reported as
  `unverifiable` with a reason. A requirement no test names is untested — say so plainly rather than
  inferring coverage from a test that happens to touch the same code.
