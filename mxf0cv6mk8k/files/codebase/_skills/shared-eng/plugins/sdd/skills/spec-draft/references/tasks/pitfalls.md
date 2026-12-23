# Tasks: Common Pitfalls

Load this file when reviewing generated tasks for quality issues.

---

## YAML-Specific Pitfalls

- ❌ Putting multiple FRD refs in a string: `frd: "FR-001, FR-002"` → must be an array: `frd: [FR-001, FR-002]`
- ❌ Leaving `summary.total_tasks` out of sync — validate_tasks.py catches this as MINOR
- ❌ Group-level `implements.frd: []` (empty array) — minimum 1 FR-XXX required
- ❌ Circular `depends_on` — validate_tasks.py catches this as CRITICAL
- ❌ Missing `repo` field — orchestrator needs a git URL to route the task
- ❌ `code_pointers` as a string instead of structured array — use `[{action, target, note?}]`
- ❌ `priority: 0` (integer) instead of `priority: "P0"` (string enum)
- ❌ `implements.edd: ["§Data Model"]` with `§` prefix — just use the section name: `["Data Model"]`
- ❌ Duplicating structured fields back into `description` (e.g. `Implements: FR-001` or `Priority: P0` inside the description string) — these are now top-level fields

## Avoid

- ❌ Assigning `depends_on: DB` to a task with no `QUERY` pointer to that table — setting definitions, detection/eligibility services, and RPC-calling services have no DB code pointers and are always parallel with DB tasks
- ❌ `QUERY` pointer to a table that routes through a query class defined in another task without declaring `depends_on` that task — the query class won't exist at execution time (e.g. BE.4 queries via `FalseOosExclusionQuery` from BE.1 → BE.4 must declare `depends_on: BE.1`, not just `depends_on: DB`)
- ❌ Bundling setting creation + detection service + persistence queries into one task — these have different dependency profiles and must be split: setting/service start immediately, persistence waits for DB
- ❌ Layer order baseline (DB → BE) applied as a default for all BE tasks — use it only as a fallback when code pointers are absent; dependency derives from code pointers, not layer membership
- ❌ Tasks that span multiple layers (DB + API + UI in one task)
- ❌ Vague tasks without code pointers
- ❌ Asking users for file paths (infer from EDD)
- ❌ Tasks too large (>2hr) or too small (<30min)
- ❌ Missing PATTERN pointers (agent invents architecture)
- ❌ Generic file paths not grounded in EDD
- ❌ Merged AC/DoD (functional and technical validation are different)
- ❌ >3 scope boundaries per task (2 is enough, 4 is busywork)
- ❌ Forcing user stories on infra tasks ("As a database, I want...")
- ❌ Tasks with `Implements:` pointing only to EDD sections — must include at least one FRD FR-XXX
- ❌ ACs without `AC{N}:` prefix (not cross-referenceable)
- ❌ ACs without Gherkin format (ambiguous precondition/action/outcome)
- ❌ FE task `depends_on` a BE task that CREATEs/MODIFYs a `.proto`/`*Api.kt`/`*Action.kt` without a WEB_API bridge task in between — the generated hook won't exist yet when FE runs
- ❌ Cross-repo dependency without a bridge task — any task in `frontend.git` that depends on a task in `backend.git` needs a WEB_API bridge (codegen); omitting it means the generated hook won't exist when FE runs
- ❌ BF bridge missing `Condition: backfill-complete: {task_id}` — without this, the orchestrator has no signal to wait for Backfila job completion before scheduling reads
- ❌ RPC_CONFIG bridge that only adds the configvar but skips `*ServiceClientModule.kt` creation — the service won't be injectable and the call will fail at startup
- ❌ Treating Faire XP IDs (`XP_XXXXXX`) as requiring manual input — they're derived from the setting generation timestamp
- ❌ `MODIFY` pointer to a pre-existing file without a paired `PATTERN` pointer to that same file — the executing agent needs to read the file's existing structure before editing it. Rule: every `MODIFY` to a file not `CREATE`d in this task set must be accompanied by `PATTERN — {same file path} — read existing structure before modifying`
- ❌ Bundling two named service classes (e.g. `FooDetectionService` + `FooExclusionService`) into one task — each service class is its own concern and must be a separate task; only bundle a service with its model class if the model has no other consumers
- ❌ Bundling multiple UI components or multiple hooks into one FE task — split into one task per named component; query and mutation hooks belong with the component that owns them
- ❌ Using task IDs with dots or hyphens as Mermaid Gantt node IDs (e.g. `:sdd.p1.db.1` or `:P1.DB.1`) — Mermaid silently ignores `after` references containing `.` or `-`, rendering all tasks at position 0 with no error; always sanitize to underscores (`:sdd_p1_db_1`)

## Do

- ✅ One concern per task, one layer per task
- ✅ Include code pointers with role tags (CREATE/MODIFY/CALL/QUERY/PATTERN/TEST)
- ✅ Always include a PATTERN pointer for agent guidance
- ✅ Inline code for SQL, API shapes, config when it helps
- ✅ Write ACs as `AC{N}: GIVEN ... WHEN ... THEN ...`
- ✅ Separate acceptance criteria (functional) from definition of done (technical)
- ✅ Every task traces to at least one FRD FR-XXX
- ✅ Include Mermaid Gantt dependency graph in tasks.md (stored as a durable artifact)
- ✅ Sanitize Gantt node IDs: replace `-` and `.` with `_` (e.g. `sdd.p1.db.1` → `:sdd_p1_db_1`) — Mermaid silently breaks `after` references containing dots or hyphens
- ✅ Use phase-aware IDs: `sdd.p{phase}.{group}.{n}`
- ✅ Insert WEB_API bridge tasks between BE and FE when BE creates/modifies protos or endpoints
- ✅ Insert BF bridge tasks when a new table/column is created and downstream reads depend on pre-existing data being populated
- ✅ Insert RPC_CONFIG bridge tasks when a service makes a NEW cross-service RPC call and the client module / configvar is missing
- ✅ Set `Condition: backfill-complete: {task_id}` on BF tasks only
- ✅ Split BE tasks by dependency profile before assigning depends_on — setting/service tasks parallel with DB, persistence tasks after DB
- ✅ Pair every `MODIFY` to a pre-existing file with a `PATTERN` pointer to that same file so the agent reads existing structure before editing
- ✅ Split each named service class into its own task; split each named FE component into its own task
- ✅ Infrastructure tasks (settings, codegen, flags) must have at least one behavioral AC — not just compile/build checks

---

## Sizing Guide

**Target:** 30min–2hr per task. One function/endpoint/component + its test.

**Too large (split it):** Description has >3 bullets, or spans multiple concerns.

**Too small (merge it):** Task is a single config change or trivial rename (<30min).

**Split signal:** If description says "and" or lists multiple endpoints/components, it needs splitting.

---

## AC Quality Check

Run this for every AC before finalizing:

1. Does it have an `AC{N}:` prefix? (cross-referenceable)
2. Does it follow `GIVEN / WHEN / THEN`? (unambiguous structure)
3. Is the GIVEN a real precondition (not just "the system exists")?
4. Is the THEN observable/testable?
5. Does it cover at least one error/edge case (not just happy path)?

**Red flag:** All ACs describe the happy path only. Add at least one error/auth/edge case AC.
