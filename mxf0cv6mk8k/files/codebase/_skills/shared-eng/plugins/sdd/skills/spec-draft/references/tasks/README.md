# Tasks Reference

Reference for creating agent-executable task breakdowns from PRD, FRD, and EDD.

---

## Four-Stage Creation Flow

`tasks.md` is generated in 4 stages. Do not skip or merge stages.

```text
Stage 1: ANALYZE    → digest text           (Analyzer subagent reads prd/frd/edd, asks ≤2 questions)
Stage 2: GENERATE   → tasks.md.draft        (Generator subagent reads digest only, writes template)
Stage 3: VALIDATE   → pass/fail + failures  (automated gate, fix loop if needed)
Stage 4: CONFIRM    → tasks.md              (user confirms, write, cleanup)
```

Ephemeral files live in `.specs/{spec_id}/.local/draft/` — gitignored, deleted after Stage 4.
The digest is passed as text between subagents and is NOT written to disk in the happy path.

### Stage 1 — Analyze (Analyzer subagent)

Load: `prd.md`, `frd.md`, `edd.md`, `EXPLORATION.md` (if present)
Instructions: `prompts/analyzer.md`
Output: compact digest text returned to orchestrator (NOT written to disk)

If the digest contains `open_questions`, the orchestrator surfaces them to the user and
collects answers before proceeding to Stage 2.

### Stage 2 — Generate (Generator subagent)

Input: digest text + user answers (if any)
Load: `parser-contract.md`, `pitfalls.md`
**Do NOT re-read prd/frd/edd.**
Instructions: `prompts/generator.md`
Output: `.specs/{spec_id}/.local/draft/tasks.md.draft`

### Stage 3 — Validate (mandatory gate)

> **Note:** `${CLAUDE_SKILL_DIR}` is the skill's absolute directory, substituted by Claude Code or Cursor when the parent SKILL.md is loaded.

Run the validator with FRD coverage check:

```bash
python3 "${CLAUDE_SKILL_DIR}/scripts/validate_tasks.py" \
  .specs/{spec_id}/.local/draft/tasks.md.draft \
  --frd .specs/{spec_id}/frd.md \
  --json
```

**Exit 0 (all checks pass):** proceed to Stage 4.

**Exit 1 or 2 (MAJOR or CRITICAL failures):** enter fix loop.

#### Fix loop (max 2 iterations)

Load: `tasks.md.draft` + JSON failure output + digest text

Fix only the tasks/fields listed in the failures — do not regenerate the whole file. Re-run the validator after each fix. If failures remain after 2 iterations, surface the remaining issues to the user and ask how to proceed.

### Stage 4 — Confirm and write

Show the user:

- Task count and group breakdown
- Mermaid Gantt (ephemeral display — not stored in tasks.md)
- Validation result: ✅ N checks passed

Ask for confirmation (follow ask-user-question skill pattern):

```text
"tasks.md ready — {N} tasks across {G} groups, all checks passed. Write it?"
1. Write tasks.md (Recommended)
2. Let me review the draft first
3. Cancel
```

On confirmation:

1. Copy `.specs/{spec_id}/.local/draft/tasks.md.draft` → `.specs/{spec_id}/tasks.md`
2. Delete `.specs/{spec_id}/.local/draft/` directory entirely
3. Report: `✓ tasks.md written ({N} tasks)`

---

## Source of Truth: tasks.md

`tasks.md` is the **sole artifact**. Generate it through the 4-stage flow, validate it, commit it. No derived files.

## Quick validation (after editing manually)

```bash
python3 "${CLAUDE_SKILL_DIR}/scripts/validate_tasks.py" .specs/{spec_id}/tasks.md --frd .specs/{spec_id}/frd.md
```

**Front-matter quoting rules:** The YAML front-matter block uses standard YAML quoting:

- **Quote required:** values containing `{`, `[`, `:`, `*`, `&`, `!`, `|`, `>`, `#`, `?`, or values that look like booleans/numbers (`true`, `null`, `1.0`)
- **No quotes needed:** plain IDs (`20260217-payment-integration`), integers (`1`)
- **Template placeholders** like `"{SPEC_ID}"` or `"{FEATURE_NAME}"` MUST stay quoted because `{` is a special YAML character

**Why markdown?** Human-readable, LLM-friendly, directly editable, and still
machine-parseable via heading traversal + regex — enabling deterministic validation,
agent-driven implementation (spec-apply), and programmatic dependency graph computation.

---

## Hierarchical Model

```text
Phase (Optional - for phased rollouts)
└── Group (Required - by layer or domain)
    └── Task (Required - one concern)
```

**Mapping:**

- **Task = 1 concern** (one function/endpoint/component + its test, 30min-2hr)
- **Group = related tasks** (by layer: DB, BE, FE, or by domain)
- **Phase = rollout stage** (feature-flagged → cleanup → removal)

**Default grouping:** Layer-based (DB → BE → FE). Natural build order, fastest path to prod. Only switch to user-story grouping when FRD stories are fully independent and product-heavy.

---

## ID Format: `sdd.p{phase}.{group}.{n}`

```text
sdd.p1.db.1       — Phase 1, Database, task 1
sdd.p1.be.1       — Phase 1, Backend, task 1
sdd.p1.web_api.1  — Phase 1, Web API sync, task 1
sdd.p1.fe.1       — Phase 1, Frontend, task 1
sdd.p2.bg.1       — Phase 2, Background jobs, task 1
```

**Common group prefixes:** DB, BE, WEB_API, FE, BG (background/jobs), AN (analytics), QA, INFRA.

**Always include the phase prefix** (`sdd.p1.…`) even for single-phase specs. Task IDs are immutable keys in `execution-state.json` — if a phase 2 is added later, renaming existing IDs would break in-flight execution.

**Group segment:** lowercase group ID from the heading (`WEB_API` → `web_api`, `BE` → `be`).

**Why `sdd.` prefix:** avoids Linear auto-linking `TEAM-N` / hyphenated substring patterns (e.g. `SEC-1`, `sdd-p1-be-1`) that can silently close unrelated tickets when mentioned in Orca PRs. Dots break Linear's hyphen-based auto-link.

---

## Task Fields

**Structured fields** (parsed by orchestrator):

| Field             | Required | Description                                                  |
| ----------------- | -------- | ------------------------------------------------------------ |
| `id`              | ✅       | `sdd.p{phase}.{group}.{n}` — used for dep graph              |
| `title`           | ✅       | One concern, imperative phrase — display label               |
| `priority`        | ✅       | `P0`/`P1`/`P2` — must-have / high-value / nice-to-have       |
| `implements`      | ✅       | `{frd: [FR-XXX], edd: [Section]}` — task-level traceability  |
| `code_pointers`   | ✅       | `[{action, target, note?}]` — structured file/class pointers |
| `depends_on`      | ✅       | Prerequisite task IDs, `[]` if none                          |
| `deployment_unit` | ✅       | Independently deployed service owning this task (see below)  |
| `repo`            | ✅       | Git URL, e.g. `git@github.com:Faire/backend.git`             |
| `description`     | ✅       | Freeform markdown — passed as-is to agent                    |

**Freeform `description` should contain** (in order):

1. What to build (1-3 sentences, inline code encouraged)
2. Acceptance criteria (`AC{N}: GIVEN ... WHEN ... THEN ...`, 2+ required)
3. Definition of done (technical validation)
4. Scope boundaries (2 explicit exclusions)

**`deployment_unit` values:**

| Code path pattern                       | Value         | Notes                                            |
| --------------------------------------- | ------------- | ------------------------------------------------ |
| `{service}/src/…` (backend)             | `{service}`   | Top-level service directory, e.g. `catalogs`     |
| `packages/{domain}/{app}/…` (FE app)    | `{app:* tag}` | From `project.json` tag, e.g. `brand-portal`     |
| `packages/core/…` or shared libs        | `shared-lib`  | No independent deploy; never triggers merge gate |
| `infra/terraform/…` or platform-configs | `infra`       | No feature flag needed                           |

**Cross-unit dependency rule:** If task B `depends_on` task A and `B.deployment_unit ≠ A.deployment_unit`:

1. Verify A's PR is merged before opening B's PR
2. Add `⚠️ Cross-unit dependency: depends on [{A}] from [{A.deployment_unit}]` to B's description
3. If B is an app service (not `infra`/`shared-lib`) → gate B's new code behind the feature's existing `FeatureToggleSetting` (default=false)

Group-level `implements.frd` carries FR-XXX traceability for coverage validation. Task-level `implements.frd` enables per-task traceability and must be a subset of the group's FRDs.

**Faire convention:** ExperimentSetting XP IDs (e.g., `XP_XXXXXX`) are deterministic —
derived from the setting's generation timestamp, NOT dependent on Eppo experiment pre-creation.

---

## Code Pointers

Each pointer has a role tag telling the agent WHAT to do. Use structured YAML array format:

```yaml
code_pointers:
  - action: CREATE
    target: catalogs/src/main/kotlin/com/faire/catalogs/false_oos/FalseOosDetectionService.kt
  - action: MODIFY
    target: packages/brand-portal/src/views/products/ProductsPageLayout.tsx
    note: add banner slot
  - action: CALL
    target: GetBrandInventorySyncEnabled() WebAction (shop-integration service)
  - action: QUERY
    target: catalog_product_options table
    note: filter is_purchasable = false
  - action: PATTERN
    target: catalogs/.../InventoryService.kt
    note: follow for service structure
  - action: TEST
    target: catalogs/src/test/kotlin/com/faire/catalogs/false_oos/FalseOosDetectionServiceTest.kt
```

**Backend endpoint patterns:**

- **JAX-RS (`*Api.kt`)** — user-facing REST/JSON. Uses `@Path`, `@GET`/`@POST`, `@UserSession`.
- **Misk WebAction (`*Action.kt`)** — service-to-service gRPC/proto. Extends `WebAction`, uses `@Singleton`.

### Role Tags

| Tag     | Meaning                     | Agent action                           |
| ------- | --------------------------- | -------------------------------------- |
| CREATE  | New file/class/component    | Write from scratch                     |
| MODIFY  | Existing file needs changes | Read first, then edit                  |
| CALL    | External RPC/API to invoke  | Import and call, don't implement       |
| QUERY   | Database table to read from | Write query, reference schema          |
| PATTERN | Existing code to follow     | Read for style/structure, don't modify |
| TEST    | Test file to create/update  | Write tests for this task's code       |

**Note:** Intentionally minimal — 6 tags. Only add new tags when a real gap appears in generated output.

**PATTERN is critical** — prevents agents from inventing their own architecture.

**If EDD lacks detail:** flag as upstream EDD quality issue. Do NOT make up paths.

---

## Acceptance Criteria Format

Use Gherkin (`GIVEN/WHEN/THEN`) for all ACs. Prefix each with `AC{N}:`.

```text
Acceptance criteria:
- AC1: GIVEN {precondition} WHEN {action} THEN {expected outcome}
- AC2: GIVEN {precondition} WHEN {action} THEN {expected outcome}
```

Matches FRD scenario format. Directly translatable to test cases. See `examples.md` for DB/BE/FE examples.

---

## Dependency Determination

### Step 1: Code pointer graph (mechanical)

- If task B has `action: CALL, target: X` and task A has `action: CREATE, target: X` → B depends on A
- If task B has `action: QUERY, target: table_y` and task A creates that table → B depends on A

### Step 1.5: Cross-repo bridge inference

If a BE task has `CREATE`/`MODIFY` on a `.proto` file or an endpoint (`*Api.kt`, `*Action.kt`) AND a FE task would otherwise depend directly on that BE task → insert a `WEB_API` bridge task between them and rewire the FE dependency to the bridge. See **Cross-Repo Bridge Tasks (WEB_API)** section below.

### Step 2: Layer ordering (baseline)

```text
DB migrations → Backend services → WEB_API sync (if BE creates/modifies protos/endpoints) → Frontend components
```

### Step 3: FRD scenario flow

If FR-007 requires FR-004 to exist → tasks implementing FR-007 depend on FR-004 tasks.

### Step 4: Mark everything else parallel

No shared code pointers + no layer dependency + no FRD flow link → no dependency.

---

## Cross-Repo Bridge Tasks (WEB_API)

Faire's frontend consumes backend APIs through a code-gen pipeline:

```text
BE proto/endpoint → generateWebApiAll → S3 → yarn nx g web-api → TS hooks in @faire/web-api--source
```

This pipeline is an invisible sync step. Without a bridge task, an agent implementing the FE task will find that the generated hook doesn't exist yet, causing silent failures.

**When to insert a WEB_API bridge task:**

- A BE task CREATEs or MODIFYs a `.proto` file, a JAX-RS endpoint (`*Api.kt`), or a Misk WebAction (`*Action.kt`)
- AND a FE task will CALL the corresponding generated hook (e.g., `useQuery hook from @faire/web-api--source/endpoints/...`)

**When NOT to insert:**

- FE task only uses existing, already-generated hooks (no new proto/endpoint)
- Pure BE-to-BE or FE-to-FE dependencies
- BE task only modifies service internals (no proto/API surface change)

**Bridge task shape:**

```yaml
- id: "sdd.p1.web_api.1"
  title: "Run web-api codegen for {feature} endpoint"
  priority: P0
  implements:
    frd: ["FR-XXX"] # same FRD as the BE task that triggers it
    edd: ["API Spec"]
  code_pointers:
    - action: CALL
      target: "generateWebApiAll script"
      note: "triggers BE → S3 code-gen pipeline"
    - action: CALL
      target: "yarn nx g web-api"
      note: "pulls generated types + hooks into frontend repo"
    - action: PATTERN
      target: "@faire/web-api--source/endpoints/"
      note: "verify generated hook exists before FE task starts"
  depends_on: ["sdd.p1.be.1"] # the BE task that creates/modifies the proto/endpoint
  repo: "git@github.com:Faire/frontend.git"
  description: |
    Run the web-api code-gen pipeline after {feature} endpoint is live in backend.
    Ensures `@faire/web-api--source` contains the generated TS hook before FE work begins.

    Acceptance criteria:
    - AC1: GIVEN the BE endpoint is deployed WHEN generateWebApiAll runs THEN the generated hook appears in @faire/web-api--source/endpoints/{endpoint}/
    - AC2: GIVEN the generated hook exists WHEN yarn nx g web-api runs THEN the TS types are importable without errors

    Definition of done:
    - Generated hook file exists and compiles
    - No TypeScript errors in hook import

    Scope boundaries:
    - Does NOT implement UI (FE tasks handle that)
    - Does NOT modify backend (sdd.p1.be.1 handles that)
```

**Dependency chain:** `sdd.p1.be.1 → sdd.p1.web_api.1 → sdd.p1.fe.1`

WEB_API tasks use `CALL` pointers (invokes tooling) and `PATTERN` pointer (verify output). No `TEST` pointer required — the codegen output is the test.

---

## Dependency Graph

After assigning dependencies, render a Mermaid Gantt chart in `tasks.md`. Each task gets duration `1` — chart shows order/parallelism, not time estimates. **Store this chart in `tasks.md` as a durable artifact, immediately after the Summary section.**

**Gantt node ID rule:** Mermaid does not support `.` or `-` in node identifiers — `after` references silently fail with no error. **Replace `-` and `.` with `_` in all Gantt node IDs and `after` references.** Task IDs in the label text are unchanged.

````markdown
```mermaid
gantt
    title Task Dependencies
    dateFormat X
    axisFormat %s

    section Database
    sdd.p1.db.1 Create exclusion table :sdd_p1_db_1, 0, 1

    section Backend
    sdd.p1.be.1 JPA entity             :sdd_p1_be_1, after sdd_p1_db_1, 1
    sdd.p1.be.2 Feature flag           :sdd_p1_be_2, 0, 1
    sdd.p1.be.3 GET /banner            :sdd_p1_be_3, after sdd_p1_be_1, 1

    section Web API Sync
    sdd.p1.web_api.1 Run codegen       :sdd_p1_web_api_1, after sdd_p1_be_3, 1

    section Frontend
    sdd.p1.fe.1 Data hook              :sdd_p1_fe_1, after sdd_p1_web_api_1, 1
```
````

**Format:** `{label} :{sanitized_id}, {start_or_after_dep}, {duration}`

- Sanitized ID: task ID with `-` and `.` replaced by `_` (e.g. `sdd.p1.db.1` → `sdd_p1_db_1`)
- Start: `0` = no dependencies; `after {sanitized_dep_id}` = blocked on that task

Follow with: `**Critical path:** sdd.p1.db.1 → sdd.p1.be.1 → sdd.p1.web_api.1 → sdd.p1.fe.1 → ...`

---

## Phase Grouping

Use phases when the project has distinct rollout stages:

- Feature-flagged rollout (Phase 1) → cleanup (Phase 2)
- MVP → full implementation
- Migration: coexist → cutover → removal

**Single-phase projects:** still use `sdd.p1.…` IDs; omit only multi-phase rollout headings if truly single-phase (see Phase Grouping below).

---

## External Dependencies

Things that block tasks but aren't implementation work:

```text
- [EXTERNAL] S&A sign-off on metrics — blocks sdd.p1.an.1
- [EXTERNAL] Design review for banner — blocks sdd.p1.fe.1
```

Mark as `[EXTERNAL]`, not regular tasks.

---

## Reference Index

| File                   | Loaded in stage       | Purpose                                                                           |
| ---------------------- | --------------------- | --------------------------------------------------------------------------------- |
| `prompts/analyzer.md`  | Stage 1               | Analyzer subagent prompt — inference rules + digest format                        |
| `prompts/generator.md` | Stage 2               | Generator subagent prompt — bridge decision tree + task writing rules             |
| `parser-contract.md`   | Stage 2               | Exact regex patterns the parser expects                                           |
| `templates/tasks.md`   | Stage 2               | Output template to match field-by-field                                           |
| `pitfalls.md`          | Stage 2               | Common mistakes to avoid                                                          |
| `examples.md`          | Stage 2 (if needed)   | DB/BE/FE/AC examples                                                              |
| `domain/settings.md`   | Stage 1–2 (on demand) | Setting types, identifier types, code patterns — load when spec involves settings |
| `questions.md`         | Stage 1               | When and how to ask clarifying questions                                          |
