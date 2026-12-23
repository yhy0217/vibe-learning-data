## Contents

- Routing
- spec-fast flow
- Core principle — minimum viable context
- Anti-pattern: "Quick change means no review"
- Anti-pattern: "Tests come later"
- Step 1 — Collect input
- Step 2 — Initialize the spec
- Step 3 — Write context files
- Step 4 — Validate clarity
- Step 5 — Codebase exploration
- Step 6 — Write `frd.md`
- Step 7 — Generate tasks
- Step 8 — Completion
- Error Handling

## Routing

Check state before starting. Determine state by: `Glob(".specs/*/spec.json")` → get `{id}`; then check `context/` files, `frd.md`, `tasks.md`.

| Input state                                          | Action                             |
| ---------------------------------------------------- | ---------------------------------- |
| No `.specs` dir, or spec exists but no context files | Start from step 1                  |
| Context files exist, no `frd.md`                     | Resume from step 4 (validation)    |
| `frd.md` exists, no `tasks.md`                       | Resume from step 7 (task gen)      |
| `tasks.md` exists                                    | Show completion message (SKILL.md) |

---

## spec-fast flow

Full SDD pipeline in a single session. Collects context, explores the codebase, writes a validated FRD, self-reviews it, then generates and reviews quality tasks using the same generator prompt as the full pipeline.

### Core principle — minimum viable context

Every step exists to answer one question: **what is the minimum the executing agent needs to build the right thing?**

- If the agent can figure it out from the codebase → don't ask the user.
- If the FRD + exploration already say it → don't add an extra analysis step.
- If the input is clear → don't validate.
- If a question won't change what gets built → don't ask it.

Speed comes from doing only what's necessary — not from cutting corners on the tasks themselves. The goal is building enough harness that the executing agent can complete each task accurately: the right files, the right scope boundaries, the right verification commands, and the right test-first implementation order. That's what "quality tasks" means.

### Anti-pattern: "Quick change means no review"

Do not treat `/spec-fast` as a bypass around design. Even a tiny fix can fail if the
scope is wrong, requirements are ambiguous, or deletion order is unsafe. Keep the
workflow short, but still do the FRD/task self-review passes before handoff.

### Anti-pattern: "Tests come later"

Do not plan implementation as "code first, tests later" or as a separate "write
tests" cleanup task at the end. For scoped changes, prefer TDD-style vertical
slices: pick one observable behavior, write the failing test, make it pass with
minimal code, then move to the next behavior. The task plan should reflect that
execution model.

### Step 1 — Collect input

Accept any combination of:

- Jira URL or ticket key
- Notion link
- Slack thread or permalink
- Cursor plan
- Pasted problem statement or bug description

Hold all sources in memory. Do **not** write files yet — the spec directory does not exist.

If the user provides only a short description, that is sufficient. Hold it as the notes source.

### Step 2 — Initialize the spec

Generate a 2–4 word kebab-case name from the user's description (e.g., `remove-spec-review-tool`).

Invoke:

```text
Skill("spec-init", args="--ff --yes --name \"{kebab-name}\" \"{description}\"")
```

The `--yes` flag skips spec-init's confirmation dialog and prevents it from launching downstream steps (Slack linking, spec-continue). This creates the `.specs/{id}/` directory with `spec.json` (`type = quick_change`) and returns control to spec-fast.

**Important:** After spec-init reports the directory was created (its Step 7 output), take back control immediately. Do **not** follow spec-init's Steps 8 (Slack linking) or 9 (spec-continue launch). The spec-fast flow handles continuation differently.

Read spec-init's output to capture the `{id}` (directory name, e.g., `20260326-remove-spec-review-tool`).

### Step 3 — Write context files

Write one file per source under `.specs/{id}/context/`:

| Source type               | Filename    |
| ------------------------- | ----------- |
| Jira                      | `jira.md`   |
| Notion                    | `notion.md` |
| Slack                     | `slack.md`  |
| Cursor plan               | `plan.md`   |
| Description / pasted text | `notes.md`  |

Preserve original wording. Add a short heading naming the source.

If the user provides only a description, write it to `context/notes.md`.

### Step 4 — Validate clarity

Read all files under `.specs/{id}/context/`.

Evaluate the collected context against three clarity criteria:

1. **Scope is bounded**: the input names specific files, components, settings, or a clearly identifiable area of the codebase.
2. **Desired outcome is stated**: what should be true after the change (a behavior removed, a bug fixed, a feature added).
3. **No ambiguous terms**: no words that could mean two different things in context (e.g., "improve" without a measurable target).

| Clarity check result    | Example                                                    | Action                                                       |
| ----------------------- | ---------------------------------------------------------- | ------------------------------------------------------------ |
| **All 3 pass**          | "Remove FE_FOO setting", "Fix false OOS nudge on PDP"      | Proceed to Step 5. Zero questions.                           |
| **Any criterion fails** | "Improve checkout", "Make search better", "Fix onboarding" | Ask 1–2 targeted questions to resolve the failing criterion. |

Targeted questions address only what the executing agent cannot infer from the codebase:

- If scope is unbounded: "Which specific component or page should change?"
- If outcome is missing: "What should be true after this change ships?"

Use structured options (never raw text). Ask one question per turn. Max 2 questions.

Deeper grilling happens in Step 6b after exploration reveals the true complexity of the change.

### Step 5 — Codebase exploration (sdd-codebase-explorer)

**Decision rule:** Can you list every file that needs to change _right now_, with confidence? If yes, skip. If there's any doubt — any symbol to trace, any consumer to find, any import chain to follow — run exploration.

Most changes need exploration. The cost of skipping is high (incomplete FRD, broken tasks). The cost of running it is low (subagent isolates the search from your context).

Determine the repo type from the working directory or context:

- `frontend` if under a `packages/` structure or has `project.json` with app tags
- `backend` if under a Gradle/Maven structure or has Kotlin/Java source
- `platform_configs` if under `infra/terraform/` or similar

Extract search terms from the validated context: symbol names, file paths mentioned, feature names, setting names.

```text
Agent(subagent_type="sdd:sdd-codebase-explorer", prompt="
  repo_path: {absolute path to repo root}
  repo_type: {frontend|backend|platform_configs}
  spec_name: {spec name from spec.json}
  spec_description: {one-line description from context}
  search_terms: {comma-separated terms extracted from validated context}
  output_path: {spec_dir}/.local/fast/explore/repo-{repo_type}.findings.md
")
```

After the subagent returns, read the findings file at `.local/fast/explore/repo-{repo_type}.findings.md`.

Also write `.local/fast/exploration-summary.md` that extracts the key information downstream steps need:

- **Files to change**: from RELEVANT_CODE section
- **Patterns and conventions**: from PATTERNS section
- **Test files**: from test conventions discovered
- **Gaps**: from GAPS section
- **Deployment unit**: inferred from repo structure or project.json
- **File map**: a compact list of likely files to create/modify and each file's responsibility

Use the findings to populate:

- Step 6: FRD "Affected area" section (verified files, test paths, dependencies)
- Step 7: Analyzer gets richer input for digest extraction

#### 5b. Classify change complexity

Silently classify the change into a complexity tier based on exploration findings. Do not surface the tier to the user — it controls grilling depth in Step 6b.

| Tier        | Signals                                                                                        | Grilling depth |
| ----------- | ---------------------------------------------------------------------------------------------- | -------------- |
| **Simple**  | 1–3 files to change, no cross-module consumers, single behavior change                         | 0 questions    |
| **Medium**  | 4–8 files or 2–3 consumers of the changed symbol, moderate surface area                        | 1–2 questions  |
| **Complex** | >5 consumers, DB migration needed, cross-module dependencies, multiple FRD requirements likely | 3–5 questions  |

Bias toward Simple. Most quick changes are simple — only escalate when exploration evidence demands it.

#### 5c. Identify the test seam

Before drafting the FRD, identify the best public behavior seam for verification:

- existing integration test entry point
- existing unit test entry point around a public API
- UI or request-level path that proves the behavior without coupling to internals

Prefer public-interface behavior checks over implementation-detail tests. Record the
best seam in `.local/fast/exploration-summary.md` so task generation can produce
test-first vertical slices instead of a separate testing phase.

### Step 6 — Write frd.md (infer + ask)

Build the FRD by inferring everything you can from context + exploration, then asking about what you can't.

#### 6a. Infer first

Auto-populate all FRD fields from:

- Validated context (from Step 4)
- Exploration findings (from Step 5, if it was run)
- User answers to validation questions

**If exploration ran**, populate the "Affected area" section from the findings:

- **Files**: all affected file paths (verified to exist)
- **Existing tests**: test file paths discovered during exploration
- **Dependencies found**: import chains, shared modules
- **Components**: inferred from directory structure

#### 6b. Grill — complexity-adaptive questioning

Grilling depth is set by the complexity tier from Step 5b.

**Simple → skip.** Exploration answered everything. Write the FRD directly.

**Medium / Complex → grill one question at a time:**

For each unresolved gap, form a question following these rules:

1. **Codebase-first**: before forming any question, check whether exploration findings already answer it. If yes, use the answer — don't ask.
2. **Recommended answer**: include a recommended answer grounded in exploration with every question — this reduces cognitive load and lets the user confirm rather than answer from scratch. Example: "Exploration found `useOosNudge` is used by PDP, Cart, and Search. I'd apply the change to all three since they share the same hook — but should Search stay as-is?"
3. **One at a time, depth-first**: ask one question, wait for the answer, then decide if the next question is still needed given the new information.
4. **Structured options**: use structured choices via `Skill("sdd:ask-user-question")`, not open-ended text.
5. **Stop early**: if remaining gaps can be inferred from answers already given + exploration, stop asking.

**Question categories** (only ask categories where exploration left gaps):

| Category               | When to ask                                                       | Example                                                                              |
| ---------------------- | ----------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| **Scope**              | Changed symbol has multiple consumers, unclear which are in scope | "Found 5 consumers of X. Apply to all, or just Y? I'd apply to all."                 |
| **Dependencies**       | Exploration found shared modules or cross-team ownership          | "This touches shared auth middleware. Scope to session path only? I'd say yes."      |
| **Migration / compat** | Existing data, APIs, or state could break                         | "Old API callers exist. Deprecate-then-remove, or break immediately? I'd deprecate." |
| **Rollback**           | Change is hard to reverse (DB schema, deleted code)               | "Rollback means re-adding deleted code. Acceptable? I'd add a feature flag."         |
| **Testing confidence** | No existing tests found for the changed area                      | "No tests cover this path. Unit tests enough, or need E2E? I'd say unit for now."    |

Medium changes: ask from Scope + Dependencies only (max 2).
Complex changes: all categories eligible (max 5).

Use this template structure:

```markdown
# Quick change: {title}

**Source**: {source URLs or "description"}
**Change ID**: {id}
**Date**: {YYYY-MM-DD}
**Context files**: {list of files under context/}

## What's changing

{One paragraph. What is wrong or what needs to improve.}

## Context gathered

{Key decisions, constraints, and context from source material.}

## Requirements

- FR-001: {plain language requirement}
- FR-002: {plain language requirement}

## Acceptance criteria

- [ ] {testable criterion}
- [ ] {testable criterion}

## Open questions (resolved)

- Q: {question} → A: {answer}

## Assumptions

- {assumption and why}

## Affected area

- **Files**: `path/to/file.ts`
- **Components**: {names}
- **Existing tests**: `path/to/test.ts`
- **Dependencies found**: {shared hooks, modules, APIs}

## Direction

{Key approach or constraint guiding implementation.}

## Scope signals

- **UI changes**: {yes/no}
- **API changes**: {yes/no}
- **DB changes**: {yes/no}
- **Suggested review**: {none | design-review | edd | full-spec}
```

Do **not** invoke `/spec-draft frd` — spec-fast owns FRD generation.

Also write `context/validated-summary.md` with the validated requirements and acceptance criteria for traceability.

#### 6c. Self-review the FRD before task generation

Immediately review the FRD with fresh eyes and write the result to
`.local/fast/review.md`.

Check only for issues that would create a bad implementation plan:

1. **Ambiguity** — could an engineer build the wrong thing from this wording?
2. **Consistency** — do requirements, acceptance criteria, and affected area agree?
3. **Scope fit** — is this still one bounded quick change, or has it expanded into
   multiple independent workstreams?
4. **Coverage** — does every meaningful requirement have a testable acceptance
   criterion?
5. **Escalation signals** — would PRD, EDD, or the full flow materially improve the
   outcome (cross-team API redesign, major migration, multi-surface rollout)?
6. **Test seam quality** — is there a clear public behavior to verify, or is the plan
   drifting toward implementation-detail testing?
7. **Buildability** — could an engineer with little repo context follow the FRD and
   task draft without getting stuck on missing file targets or vague responsibilities?

Append a concise review block:

```markdown
## FRD review

- Status: approved | revise | escalate
- Issues:
  - {issue that would cause a bad task plan}
- Recommendations:
  - {non-blocking improvements}
```

If the review finds blocking issues, revise `frd.md` before proceeding.

If the review concludes the work should **escalate**, stop and tell the user this
change no longer fits `/spec-fast`; recommend the full spec flow instead of forcing
task generation.

### Step 7 — Generate tasks

Generate tasks using a subagent that reads the **real generator.md prompt** from spec-draft — the same rules the full pipeline uses for task splitting, dependency assignment, AC quality, and scope boundaries.

#### 7a. Locate required files

Locate the following files by searching the skill directories (needed for the subagent prompt):

- Generator prompt: `**/spec-draft/references/tasks/prompts/generator.md`
- Parser contract: `**/spec-draft/references/tasks/parser-contract.md`
- Task anatomy examples: `**/spec-draft/references/tasks/examples/task-anatomy.md`
- Validate script: `**/spec-draft/scripts/validate_tasks.py`

#### 7b. Launch task generation subagent

```text
Agent(subagent_type="general-purpose", prompt="
  You are a task generator. Read these files FIRST:
  - Generator prompt: {generator_md_path}
  - Parser contract: {parser_contract_path}
  - Task anatomy examples: {task_anatomy_path}
  - FRD: {spec_dir}/frd.md
  - Exploration summary: {spec_dir}/.local/fast/exploration-summary.md (if present)

  Follow generator.md for format rules (heading hierarchy, code pointers, AC quality).
  Read the FRD for requirements (FR-XXX) and the exploration for verified file paths.

  spec_id: {id}
  draft_dir: {spec_dir}/.local/fast/

  CONSTRAINTS (spec-fast):
  - 1 phase, max 5 tasks, max 2 groups
  - No bridge tasks (WEB_API/BF/RPC_CONFIG) — single-repo scoped changes only
  - Prefer TDD vertical slices: for each behavior, encode "failing test/verification first,
    then minimal implementation, then refactor if needed" — red and green happen in execution
    order within the same task (one PR), not as separate tasks linked by depends_on
  - Do NOT create a standalone "write tests" task at the end unless the change truly
    requires test harness setup that blocks all implementation
  - Tests should verify behavior through public interfaces, not internal implementation details
  - Before finalizing tasks, derive a compact file map from the FRD + exploration:
    which files change, whether each is CREATE/MODIFY/DELETE, and why each file exists
  - Do NOT emit vague placeholder tasks like "implement feature", "add validation",
    "handle edge cases", or "write tests" without the concrete file targets and scope

  CRITICAL — DEPENDENCY ORDERING FOR REMOVALS/DELETIONS:
  If the FRD describes removing, deleting, or cleaning up code:
  1. Tasks that MODIFY files to remove imports/usages → go FIRST (no deps)
  2. Tasks that DELETE definition files → DEPEND ON the modify tasks
  Never delete a file before all its consumers are updated.
  Example: remove hook usages from pages (no deps) → delete the hook file (depends on usage removal)

  After writing tasks.md.draft, validate:
  python3 {validate_script} {draft_path} --frd {spec_dir}/frd.md
  Fix and re-validate (max 2 tries).

  The validation script checks: heading hierarchy (each task needs ##), acyclic dependency
  graph (no circular deps), acceptance criteria present per task, and verification commands
  present per task.

  If the validation script is not found, verify manually:
  1. Each task starts with a ## heading
  2. Dependencies form a directed acyclic graph (no cycles)
  3. Every task has at least one acceptance criterion
  4. Every task has at least one runnable verification command
  5. Every task traces to at least one FRD requirement

  RETURN only a compact summary — do NOT return the full draft:
  - Task count, group count, phase count
  - Critical path (task IDs in order)
  - File map: path → responsibility
  - Per task: ID, title, depends on, FR references, test-first plan, verification commands
")
```

#### 7c. Read subagent summary

The subagent returns a compact summary. The draft is on disk at `.specs/{id}/.local/fast/tasks.md.draft`.

#### 7d. Self-review the tasks draft

Review `.local/fast/tasks.md.draft` before showing it to the user. Append to
`.local/fast/review.md`.

Check only for issues that would mislead execution:

1. **Traceability** — every task maps to one or more FR requirements.
2. **Dependency ordering** — consumers updated before deleted definitions; no task
   depends on future cleanup it needs in order to run.
3. **TDD shape** — tasks describe vertical slices with failing test/verification first,
   then minimal code, instead of a final "write tests" bucket.
4. **Verification quality** — commands are runnable, behavior-focused, and specific to the changed area.
5. **Scope control** — no speculative cleanup or unrelated refactor slipped in.
6. **Task shape** — max 5 tasks, minimal grouping, and each task is independently
   actionable.
7. **No placeholders / buildability** — no vague tasks ("implement feature", "handle edge
   cases", "add validation") and enough file/responsibility detail that an implementer
   can execute the plan without guessing.

Append:

```markdown
## Tasks review

- Status: approved | revise
- Issues:
  - {blocking task issue}
- Recommendations:
  - {optional cleanup}
```

If blocking issues exist, revise the draft before user confirmation.

#### 7e. Confirm with user

Show the subagent's summary (task count, groups, critical path, file map, FR references,
test-first plan, verification commands per task), plus any notable self-review fixes
that were made.

Confirm using `Skill("sdd:ask-user-question")` with options "Write tasks.md" and "Revise".

#### 7f. Write tasks.md

On confirmation, copy `.local/fast/tasks.md.draft` → `.specs/{id}/tasks.md`.

### Step 8 — Completion

Show:

```text
All artifacts ready:  frd.md  tasks.md

Ready for implementation: /spec-apply
```

Do **not** invoke spec-continue. The spec-fast flow is complete.

---

## Error Handling

| Condition                                    | Message                                                                   | Recovery                                                                                                                                                                                                  |
| -------------------------------------------- | ------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| No user input provided                       | "What change do you need? Describe it or paste a Jira/Notion/Slack link." | Re-prompt: "Describe the change you need, or paste a Jira URL, Notion link, or Slack thread."                                                                                                             |
| spec-init fails                              | "Failed to create spec directory: {error}"                                | 1. Verify `.specs/` exists and is writable. 2. Check spec-init is loaded. 3. Retry with a simpler kebab-case name.                                                                                        |
| Explorer finds no relevant code              | "Could not find code related to: {search terms}"                          | 1. Broaden search terms to parent module names. 2. Ask user for an entry-point file path. 3. If still empty, proceed using the user-provided file list in the FRD "Affected area" section.                |
| FRD self-review says "escalate"              | "This change no longer fits `/spec-fast`."                                | Explain which signal triggered escalation (e.g. migration, multi-surface rollout, API redesign) and recommend switching to the full PRD/FRD/EDD flow.                                                     |
| validate_tasks.py fails after 2 fix attempts | "Task validation failed after 2 attempts: {errors}"                       | Show validation errors verbatim. Common fixes: add missing AC, fix heading level (each task needs `##`), break circular dependency chains. After 2 failed attempts, let user decide to proceed or revise. |
| Tasks self-review finds blocking issues      | "The generated tasks need revision before confirmation."                  | Revise the draft to fix traceability, TDD shape, ordering, or verification command quality, then re-review before showing it to the user.                                                                 |
| frd.md already exists on re-entry            | Route to step 7 (task generation)                                         | Resume from routing table above.                                                                                                                                                                          |
