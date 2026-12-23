---
name: spec-fast
description: >
  Creates a fast SDD plan for scoped changes by skipping PRD and EDD and going
  from context to a validated FRD and quality tasks in one session. Use when the
  request is a bug fix, refactor, flag removal, config cleanup, small feature,
  Jira ticket, or another likely single-PR change where the full PRD/EDD flow is
  overkill. Prefer this skill when the request sounds like "fix this", "quick
  change", "small improvement", "clean up", "remove flag", or another bounded
  implementation slice.
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts/*)
  - Bash(python3 *validate_tasks.py*)
  - Read
  - Grep
  - Glob
  - Write
  - Edit
  - AskUserQuestion
  - Skill
  - Agent
metadata:
  product_area: AI_PLATFORM
  id: b3e4df83-9a46-43a7-ae00-018495864e74
  version: 1
---

# spec-fast

Fast SDD for scoped changes. Takes a bounded change from raw context to a
grounded FRD and reviewed `tasks.md` in one session, using the same explorer and
task generator quality bars as the full pipeline without the PRD/EDD handoffs.

## Checklist

Complete these steps in order:

1. **Detect or resume state** — route from `references/flow.md`.
2. **Normalize inputs** — write source material to `context/*.md`.
3. **Validate clarity** — ask at most 1-2 targeted structured questions only if
   the executing agent cannot infer the missing detail.
4. **Explore the codebase** — default to exploration unless all affected files
   and consumers are already known.
5. **Draft the FRD** — infer first, then ask complexity-calibrated questions one
   at a time with recommended answers.
6. **Self-review the FRD** — check for ambiguity, accidental scope creep,
   missing acceptance criteria, and whether this should escalate to the full
   spec flow.
7. **Generate tasks** — use the real `spec-draft` task generator rules.
8. **Self-review tasks** — verify traceability, dependency ordering, and
   runnable verification commands before showing them to the user.
9. **Confirm and finalize** — present the summary, get user confirmation, write
   `tasks.md`, and stop.

## Flow Overview

```text
Main:      collect input → spec-init --ff --yes → write context → clarity check
Subagent:  sdd-codebase-explorer → writes .local/fast/explore/ findings
Main:      grill (complexity-adaptive) → write frd.md + validated summary
Main:      self-review frd.md → write .local/fast/review.md
Subagent:  task generator (reads generator.md + FRD + exploration) → writes .local/fast/tasks.md.draft
Main:      self-review tasks draft → confirm with user → write tasks.md → done
```

## Entry Point

Check if `.specs/*/spec.json` exists, then check whether `context/` has files, whether `frd.md` exists, and whether `tasks.md` exists — then read `references/flow.md` and resume from the matching step. Full routing table is in `references/flow.md`.

## Completion Message

When both `frd.md` and `tasks.md` exist, show:

```text
All artifacts ready:  frd.md  tasks.md

Ready for implementation. Choose an execution engine:
  /spec-apply          — Samurai/JIRA flow (default)
  /spec-apply --orca   — Orca Plan flow

Either command will write `execution_engine` on spec.json so /spec-plan-update
and /spec-continue route the rest of the work to the right engine.
```

Do **not** invoke spec-continue. The spec-fast flow is self-contained.

## Core principles

- **Bounded, not specless** — even tiny changes get lightweight design, verified scope, and execution-ready tasks.
- **Infer first** — default to codebase exploration and only ask targeted questions the agent cannot answer from the repo.
- **Review before handoff** — self-review the FRD and tasks before showing them to the user.
- **Test-first planning** — prefer TDD-style vertical slices over a final standalone "write tests" task.
- **Self-contained** — spec-fast owns the quick-change path end-to-end. No delegation to `spec-draft`, `spec-continue`, or `spec-validate`.

## Hard Guardrails

- **Hard guardrails are non-negotiable rules.** Violating one means the skill is
  being run incorrectly and should stop, reroute, or revise before continuing.
- **Do not skip the spec because the change sounds easy.** Speed comes from a
  shorter workflow, not from missing requirements.
- **Do not ask a questionnaire up front.** Ask one question at a time, only for
  gaps that matter.
- **Do not write blind FRDs or tasks.** Exploration is the default unless the
  affected files and consumers are already fully known.
- **Do not treat testing as a final cleanup task.** Bake test-first thinking into
  the plan so implementation can run red-green-refactor within each task (not as
  separate red-then-green tasks across PRs).
- **Do not hand off to `spec-draft`, `spec-continue`, or `spec-validate`.**
  This skill owns the quick-change flow end-to-end.
- **Do not put spec-fast scratch output in the spec root.** Use
  `.local/fast/` for ephemeral notes and drafts.

## Gotchas

- **Gotchas are common failure modes or misunderstandings.** They explain where
  an otherwise-correct run often goes wrong in practice.
- **`spec-init --yes` doesn't mean skip everything.** It skips the confirmation dialog and downstream chaining (Slack, spec-continue), but you must still capture the spec ID from its output before proceeding.
- **`validate_tasks.py` lives in spec-draft, not spec-fast.** Locate it dynamically with a glob search — don't hardcode paths.
- **spec-fast scratch files belong in `.local/fast/`.** Don't reuse `.local/draft/` or `.local/explore/` for files owned by this skill.
- **FRD template is not spec-draft's.** Use the quick-change template defined inline in flow.md, not `references/frd/`.
- **"Write tests" is usually the wrong task shape.** Prefer tasks that add or
  update a behavior test and the minimal implementation for that behavior in the
  same vertical slice.
- **Escalate when the quick path is wrong.** If review shows the change really
  needs PRD/EDD or spans multiple independent workstreams, stop and recommend
  the full flow instead of forcing it through spec-fast.

## Error Handling

See `references/flow.md` for the full error handling table (missing input, spec-init failure, explorer finds nothing, validation failures).
