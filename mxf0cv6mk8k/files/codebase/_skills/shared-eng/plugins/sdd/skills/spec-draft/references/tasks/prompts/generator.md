# Subagent: Generator

**Role:** Receive the Analyzer digest and any user answers, write a structurally correct `tasks.md.draft`.

**Context loaded by this subagent:** digest text from Analyzer, user answers (if any), parser-contract.md, pitfalls.md.
**Do NOT re-read** prd.md, frd.md, or edd.md — everything needed is in the digest.
**Output:** `.specs/{spec_id}/.local/draft/tasks.md.draft` — gitignored ephemeral storage under `.local/draft/`.

---

## Inputs

The orchestrator passes:

- `digest` — the full plain-text digest returned by the Analyzer subagent
- `user_answers` — answers to any open questions from the digest (empty string if none)
- `spec_id` — the spec identifier (e.g. `20260224-feature-name`); also use to read `.specs/{spec_id}/spec.json` → `spec.name` for the feature display name
- `draft_dir` — path to the draft directory (`.specs/{spec_id}/.local/draft/`)

---

## Pre-generation checklist

Before writing a single line, confirm from the digest:

- [ ] `phase_count` — from digest; determines how many `## Phase N:` sections to emit (IDs always use `sdd.p{N}.{group}.{seq}` format)
- [ ] `SETTINGS` — list of settings from digest; if any present, load `references/tasks/domain/settings.md` for type patterns before writing code pointers
- [ ] `cross_repo_bridges` — apply bridge rules for each entry (see below)
- [ ] `cross_service_eligibility` — needed to determine RPC_CONFIG bridge variant
- [ ] All groups identified with their `fr_ids` and `deployment_unit`
- [ ] All `code_paths` available (CREATE / MODIFY / PATTERN / TEST per group)
- [ ] Repo URLs available for each group
- [ ] **Orphan check:** for every MODIFY/QUERY target, confirm a CREATE exists for it somewhere in the task set. If not and it is not a pre-existing file (i.e. not also a PATTERN target), add a CREATE task for it before proceeding.

---

## Generation order

Write the file top-to-bottom in this order:

1. Front-matter (`last_modified_at`, `references`) — spec_id and feature live in spec.json, not tasks.md
2. `# Tasks: {feature}` title
3. `## Summary` block (fill counts after all tasks are written)
4. Mermaid Gantt chart (rendered after all tasks; store as durable artifact immediately after Summary)
5. For each phase: `## Phase N: {name}`
6. For each group in phase: `### Group: {ID} — {name}` + `**Implements:**`
7. For each concern in group: `#### Task {ID}: {title}` + table + code pointers + description

---

## Task ID assignment

```text
sdd.p{N}.{group_lower}.{seq}

Examples:
  sdd.p1.db.1
  sdd.p1.be.1
  sdd.p1.web_api.1
  sdd.p1.fe.1
  sdd.p2.bg.1
```

**Always use the `sdd.p1.…` prefix even for single-phase specs.** Task IDs are immutable keys in `execution-state.json` — if a phase 2 is added later, renaming existing IDs would break in-flight execution state.

**Group segment:** lowercase group ID from the heading (`WEB_API` → `web_api`).

Number tasks within each group sequentially starting at 1. IDs must be unique across the entire file.

---

## Task title rules

Titles must start with an imperative verb and name the concrete artifact being built. Under 72 chars. Add a scope qualifier ("(backend)", "for /items endpoint") when the artifact name alone is ambiguous.

Good: `Create false_oos table and migration`, `Implement FalseOosDetectionService with eligibility check`, `Wire inventory RPC client in configvars.yaml`

Bad: `Database setup` (no verb, no artifact), `Backend service` (vague), `False OOS detection` (missing verb), `Settings and config` (bundles two concerns)

---

## Task splitting (before dependency assignment)

Before assigning any `depends_on`, check each group for mixed dependency profiles.
**Split a task if its code pointers contain concerns with different dependency requirements.**

Common split signals:

| Concern type                                     | Depends on DB?            | Split into separate task?              |
| ------------------------------------------------ | ------------------------- | -------------------------------------- |
| `*Setting.kt` + FSL config module                | ❌ never                  | yes — always parallel with DB          |
| Detection / eligibility service (RPC calls only) | ❌ never                  | yes — parallel with DB                 |
| Persistence / query class (`QUERY → table`)      | ✅ yes                    | yes — depends on DB task               |
| API action / endpoint (`CALL → service`)         | ❌ indirectly via service | yes — depends on service task, not DB  |
| Named service class (`*Service.kt`)              | depends on pointers       | yes — one task per named service class |
| Modal/dialog container component                 | ❌ never                  | yes — split from child components      |
| Child component (table, list, step)              | ❌ never                  | yes — one task per named component     |
| React hook (`use*`)                              | ❌ never                  | yes — one task per hook if ≥2 hooks    |

**Rule:** if an EDD groups a setting definition, a detection service, and a persistence layer into one task — split them. The setting and detection service can start immediately; only the persistence layer waits for the DB migration.

**BE service-layer split rule:** if a digest group bundles two or more named service classes (e.g. `FalseOosDetectionService` + `FalseOosExclusionService`), split into one task per service class. Each task stays in the same group but is sequenced independently. Only bundle a service and its model class if the model has no other consumers.

**FE split rule:** if a digest group names more than one component or more than two hooks, split into one task per named component. Data-fetching hooks (query) and mutation hooks belong with the component that owns them. Do not put all hooks in a single task separate from the components — that creates a split that makes neither task executable alone.

The call chain captures DB dependency transitively through direct pointers:

```text
DB task (CREATE table)
  ↓ QUERY pointer → persistence/query task  (depends on DB)
  ↓ CALL pointer  → service task            (depends on persistence task)
  ↓ CALL pointer  → API action task         (depends on service task, NOT DB)
```

API tasks never have a direct `QUERY → table` pointer — they go through services.
Never assign `depends_on: DB` to a task with no `QUERY` pointer to that table.

---

## Dependency assignment

**Mechanical rules (apply first, no judgement needed):**

1. Task B has `CALL` or `QUERY` targeting something task A `CREATE`s → B depends on A
   > **Covers both table targets AND class targets.** If task B has `QUERY → table` but that query routes through a query class / service `CREATE`d in task A, B depends on A — not just on the DB task. Example: sdd.p1.be.4 has `QUERY → false_oos_product_option_exclusion` via `FalseOosExclusionQuery` created in sdd.p1.be.1 → sdd.p1.be.4 depends_on sdd.p1.be.1.
2. WEB_API bridge `depends_on` = **all** BE tasks that `CREATE` a `*Api.kt`, `*Action.kt`, or `.proto` file — not just the first one. Collect the full set before writing the field.
3. FE tasks depend on WEB_API bridge (not directly on any BE task)
4. Layer order baseline DB → BE is a **fallback only** — use it when code pointers are absent or ambiguous, not as a default for all BE tasks
5. Tasks within the same group with no shared code pointers → parallel (no `depends_on`)
6. **Cross-phase rule:** Phase 2+ tasks that have a `QUERY` pointer targeting a table created in Phase 1 must include the Phase 1 DB task in `depends_on` — even across phase boundaries
7. **FE intra-layer rule:** after assigning all FE `depends_on` via WEB_API bridge, scan FE groups for component composition dependencies. If FE task B renders or opens a component `CREATE`d in FE task A (e.g. a banner that opens a modal), B.`depends_on` must include A's task ID — apply rule 1 (B has a `CALL` pointer to something A creates).

8. **Deletion ordering rule:** When the FRD describes removing, deleting, or cleaning up code (feature flags, settings, dead code, hooks):
   - Dependency direction reverses from creation
   - Tasks that MODIFY files to remove imports/usages of the target → go FIRST (no deps)
   - Tasks that DELETE the definition files → depend on the MODIFY tasks
   - Critical path for deletion: leaf consumers → intermediate wrappers → root definitions
   - Example: removing flag → modify pages to remove flag checks (no deps) → delete hook + setting files (depends on page modifications) → run deps fix + build validation (depends on deletions)

**FRD flow check (apply after):**

If FR-007 in the digest requires FR-004 to exist first → tasks implementing FR-007 depend on FR-004 tasks.

**Mark everything else parallel** — absence of dependency is the default.

---

## Bridge task decision tree

Three rules only. Check in order, stop at first match.

```text
For each dependency pair (Task A → Task B):

Rule 1 — WEB_API bridge:
  A creates .proto / *Api.kt / *Action.kt
  AND B is in a different repo
  → INSERT WEB_API bridge between A and B
  → B.depends_on = WEB_API bridge (not A directly)

Rule 2 — BF bridge:
  A creates a table or column
  AND B reads that data
  AND digest mentions backfill / populate
  → INSERT BF bridge after A
  → B.depends_on = BF bridge

Rule 3 — RPC_CONFIG bridge:
  B makes a NEW cross-service RPC call
  → check cross_service_eligibility for that pair
  → INSERT RPC_CONFIG bridge (full or partial variant)
  → B.depends_on = RPC_CONFIG bridge

Otherwise → B.depends_on = A (standard, no bridge)
```

Insert bridge tasks **inline** at the dependency boundary in a dedicated group.
Bridge task IDs follow the same `sdd.p{N}.{group_lower}.{seq}` convention.

---

## Settings code pointers

If `SETTINGS` in digest is not `none`, for each setting:

1. Determine `owner_group` from the digest setting entry.
2. **If `owner_group` maps to an existing BE group** — add `CREATE` code pointers for the setting definition + FSL config to that group's task.
3. **If `owner_group` is `none` or the spec has no BE group** (pure FE or infra-only spec) — create a standalone `BE_SETTING` group with a dedicated task for the setting definition. Do NOT bundle Kotlin setting code into FE tasks.
4. Use the correct file path pattern from `references/tasks/domain/settings.md` for that `type` and `scope`.
5. Add a `PATTERN` pointer to the nearest existing setting in the same service.

**Standalone BE_SETTING group format:** See examples/bridges.md §BE_SETTING group (standalone) for full template.

**Never create a new setting for deploy safety alone.** If no setting exists and one is needed
for a cross-unit gate, surface a warning in the task description — don't invent one.

---

## Deployment unit per task

Every task table must include a `Deployment unit` field. Read the group's `deployment_unit`
from the digest and write it on each task in that group.

**Cross-unit dependency handling:**

After assigning all `depends_on`, check each dependency pair:

```text
If B.depends_on = A AND B.deployment_unit ≠ A.deployment_unit:
  → Add to B's description scope boundaries:
    "Cross-unit dependency: this PR must not be merged until {A task ID} ({A.deployment_unit}) is merged."
  → If B.deployment_unit is an app service (not infra / shared-lib):
      If SETTINGS has a FeatureToggleSetting owned by B's group or a parent BE group:
        → Add to B's description: "Gate new code behind `{SETTING_NAME}` (default=false) — prevents activation before {A.deployment_unit} is deployed."
      Else if SETTINGS has any FeatureToggleSetting (owned elsewhere):
        → Add to B's description: "Gate new code behind `{SETTING_NAME}` (default=false)."
      Else:
        → Add to B's description: "⚠️ No FeatureToggleSetting found in spec — ensure new code path is not active until {A.deployment_unit} is deployed."
```

Do NOT insert a bridge task for cross-unit dependencies — `depends_on` + `deployment_unit` are sufficient.

---

## Writing each task

Use the exact patterns from parser-contract.md. Key non-obvious: em-dash `—` in group headings, colon+space in task headings, colon-inside-bold for `**Code pointers:**` and `**Description:**`.

### Description body structure (in order)

```text
Project context:
2–3 sentences summarising the overall project/feature this task belongs to.
Link to externally available documentation — Jira tickets, Notion pages,
spec documents (e.g. "See PRD §3", "JIRA: PROJ-1234", "Notion: <url>").

1–3 sentences: what to build (inline code encouraged)

Acceptance criteria:
- AC1: GIVEN {real precondition} WHEN {action} THEN {observable outcome}
- AC2: GIVEN {error/edge case} WHEN {action} THEN {expected handling}

Definition of done:
- {technical validation 1}
- {technical validation 2}

Scope boundaries:
- Does NOT {exclusion 1} ({task that handles it})
- Does NOT {exclusion 2} ({task that handles it})
[Cross-unit merge/feature-flag notes if applicable — see above]

Verification commands:
- `{command}` → {expected result}
- `{command}` → {expected result}
```

**Verification commands** — every task MUST have at least one runnable verification command. The executing agent runs these after implementation to confirm the task is complete. Commands must be executable in the repo root with no manual steps.

Common patterns:

- Deletion: `` `grep -rn "SYMBOL_NAME" path/ | wc -l` → `0` `` (zero remaining references)
- File deleted: `` `test ! -f path/to/file.ts && echo "deleted"` → `deleted` ``
- Build passes: `` `npx tsc --noEmit` → exit 0 ``
- Lint passes: `` `yarn lint --filter {package}` → exit 0 ``
- Test passes: `` `yarn test path/to/test.ts` → exit 0 ``
- Gradle: `` `./gradlew :module:test` → exit 0 ``

**Scope boundary completeness rule:** every task that was split from a larger bundle MUST list each sibling concern as a `Does NOT` boundary, naming the sibling task ID. This is the primary signal the executing agent uses to avoid scope creep. See examples/task-anatomy.md §Scope boundaries for format examples.

Tasks that were not split (only task in their group) are exempt — two scope boundaries are sufficient.

**AC quality bar** — before writing each AC:

- Is the GIVEN a real precondition (not "the system exists")?
- Is the THEN observable and testable?
- Does at least one AC cover an error or edge case (not only happy path)?
- If the EDD mentions pagination, sort order, or time-based cadence — does at least one AC cover that edge case?

**TDD vertical-slice rule** — red→green is execution order _inside one task_, not separate tasks:

- When a task has a `TEST` code pointer, it must also `CREATE`/`MODIFY` at least one non-test production file in the same task.
- Do NOT split "write failing test" and "implement to green" into sibling tasks linked by `depends_on` — each task is one PR.
- Do NOT use scope boundaries like "Does NOT implement service (sdd.p1.be.2)" to defer production code to a sibling task for the same behavior.
- Exception: a standalone test-harness/infrastructure task is allowed only when the description clearly states it blocks all implementation (shared fixtures, wiring) before feature work begins.

**Infrastructure task AC rule** — applies to settings, codegen (WEB_API), and flag-definition tasks:

These tasks MUST NOT have ACs that only verify compilation or build success. Require at least one behavioral AC:

| Task type                    | Required behavioral AC pattern                                                                                                                                                                          |
| ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `*Setting.kt` (feature flag) | `GIVEN the setting is false WHEN [the gated entry point is called] THEN [disabled behaviour — e.g. 403, empty response, no render]`                                                                     |
| FE feature flag (`FE_*`)     | `GIVEN the FE flag is disabled WHEN [the page loads] THEN [the UI element is not rendered]`                                                                                                             |
| WEB_API codegen              | Keep the template ACs verbatim — `GIVEN BE endpoint deployed WHEN generateWebApiAll runs THEN hook appears in @faire/web-api--source/endpoints/{endpoint}/` — do not replace with compile-only variants |

**Banned AC patterns** — never emit these as the sole AC for a task:

- `THEN the file compiles without errors`
- `THEN the setting is defined`
- `THEN no TypeScript errors` (may accompany a behavioral AC but must not be the only one)

---

### FE code pointer quality

Before finalising any FE task's code pointers, scan the digest's `code_paths.PATTERN` entries for FE groups:

1. **Every PATTERN pointer must name a specific file from the EDD digest**, not a generic folder. If the digest lists a named component (e.g. `PromotionCollectionTable.tsx`) or hook (e.g. `useUpdateProductMutation`) as a reference, that exact file must appear as a `PATTERN` pointer in the task implementing the analogous concern.
2. **If a mutation hook is the EDD's reference pattern for a write task**, surface it in the PATTERN pointer of the task that performs that write — not just in the query task.
3. If the digest's `code_paths.PATTERN` section is empty for a FE group, emit `- \`PATTERN\` — ⚠️ EDD pattern not specified — check {edd section} before implementing` so the gap is explicit.

See examples/code-pointers.md §FE PATTERN pointer quality for Good/Bad examples.

---

### WEB_API bridge task

Insert between the BE task that creates the API surface and the FE task that consumes it. See examples/bridges.md §WEB_API bridge task for full template.

---

### BF bridge task

Insert when Task A creates a new table/column and Task B reads that data, and the EDD mentions backfill or data population. See examples/bridges.md §BF bridge task for full template.

---

### RPC_CONFIG bridge task

Insert when Task B makes a new cross-service RPC call. Two variants based on `cross_service_eligibility`:

- **Variant A** — full wiring (no ServiceClientModule exists): create module + modify configvars.yaml
- **Variant B** — partial wiring (module exists, configvar missing): only modify configvars.yaml

See examples/bridges.md §RPC_CONFIG bridge task for full templates.

---

## Summary block

After all tasks are written, fill the `## Summary` block with actual counts: total groups, total tasks, phases N with description. See examples/task-anatomy.md §Summary block for template.

---

## Mermaid Gantt chart

After the Summary block, render a Mermaid Gantt chart (duration `1` per task — order/parallelism only, not time). Store as a durable artifact immediately after Summary.

**Gantt node ID sanitization (CRITICAL):** Mermaid does not support dots (`.`) or hyphens (`-`) in Gantt node identifiers. The `after` keyword silently fails to resolve references containing those characters — all tasks render at position 0 with no error or warning. **Always replace `-` and `.` with `_` in Gantt node IDs and `after` references.** Task IDs in labels are unchanged.

```text
Format:  {Label} :{sanitized_id}, {0|after sanitized_dep}, 1

Task ID → Gantt node ID:
  sdd.p1.db.1        → sdd_p1_db_1
  sdd.p1.web_api.1   → sdd_p1_web_api_1

Example:
  sdd.p1.db.1 Create table    :sdd_p1_db_1, 0, 1
  sdd.p1.be.1 GET /resource   :sdd_p1_be_1, after sdd_p1_db_1, 1
```

See README.md §Dependency Graph for full example.

Follow with: `**Critical path:** {task IDs in longest dependency chain}`

---

## After writing tasks.md.draft

Write the file to `{draft_dir}/tasks.md.draft`. Do not show the draft to the user.
Return control to the orchestrator so it can run validate_tasks.py.
