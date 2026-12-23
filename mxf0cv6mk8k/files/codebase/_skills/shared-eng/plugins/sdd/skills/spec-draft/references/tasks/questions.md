# Tasks: Clarifying Questions

Questions to ask during task breakdown creation. Bias toward strong opinions — infer, don't ask. Only surface questions when genuinely ambiguous.

---

## Question 1: Phase Structure

**Infer first.** Scan FRD + EDD for:

- Feature flag (`FeatureToggleSetting`, "flag cleanup") → Phase 1 flagged + Phase 2 cleanup
- "V1"/"V2", "MVP then" → multi-phase matching described stages
- Migration language ("migrate", "backfill", "cutover") → coexist → cutover → removal
- No signals → single release, flat IDs

**Only ask if signals are ambiguous or conflicting:**

> "Based on {signal}, I'll structure this as {inferred structure}. Is that right, or do you want something different?"

If no signal at all:

> "Is this a phased rollout or single release?
>
> 1. **Single release** — all tasks ship together, no feature flags
> 2. **Phased rollout** — Phase 1 behind feature flag, Phase 2 cleanup
> 3. **Migration** — old and new coexist, then cutover, then removal"

**Default:** Single release if no clear signal.

---

## Question 2: Task Granularity

Ask when a block of work has 3+ concerns that could be split:

> "For {Group X}, I see this work: {description}. It has {N} concerns. Should I:
>
> 1. **Split into {N} tasks** (~30min-1hr each, one concern per task) — recommended
> 2. **Keep as 2-3 tasks** (~1-2hr each, grouped concerns)
> 3. \*\*Your preference"

**Default:** Split. One concern per task is standard.

---

## Question 3: Agent Executability Check

Before finalizing, show the user a sample task and ask if it's self-contained:

> "Here's a sample task:
>
> ```yaml
> id: sdd.p1.be.2
> title: { title }
> priority: P0
> implements:
>   frd: [FR-002]
>   edd: [API Spec]
> code_pointers:
>   - action: CREATE
>     target: { path }
>   - action: PATTERN
>     target: { path }
>   - action: TEST
>     target: { path }
> depends_on: [sdd.p1.db.1]
> ```
>
> Can an agent implement this without asking questions? What's missing?"

**Why:** Core quality check. If a task requires clarification, it needs more detail.

---

## Coverage Verification (built-in, not a question)

After generating all tasks, run this check internally — do NOT ask about it:

1. Every task's `implements.frd` must reference at least one FRD FR-XXX
2. Every task's `implements.frd` entries must be a subset of the parent group's `implements.frd`
3. EDD components without FRD backing → flag as suspicious, surface to user: "This EDD section ({component}) has no FRD requirement — should I include tasks for it, or is it out of scope?"
4. All FRD requirements must map to at least one task

**Hallucination guard:** Tasks implementing EDD-only concepts (no FRD ref) are likely hallucinated scope.

---

## Defaults (never ask about these)

| Decision             | Default                                | Reason                                        |
| -------------------- | -------------------------------------- | --------------------------------------------- |
| Task grouping        | Layer-based (DB → BE → FE)             | Natural build order, fastest path to prod     |
| Project structure    | Infer from EDD                         | Asking for file paths is an EDD quality issue |
| Parallel execution   | Auto-determine from code pointer graph | Mechanical, no user input needed              |
| External blockers    | Skip for v0                            | Rely on eng process                           |
| Implementation order | Build order (DB → BE → FE)             | Fastest path to prod                          |

---

## Question Budget

**Maximum: 4 questions** across all phases.

Prefer fewer when PRD/FRD/EDD are detailed and project structure is clear.

---

## CRITICAL: What NOT to Ask

- ❌ "What files should Task sdd.p1.be.1 modify?" — infer from EDD
- ❌ "Should I use sdd.p1.be.1 or T001 for IDs?" — format is standardized
- ❌ "How should I word the AC for sdd.p1.be.2?" — task creator determines from FRD
- ❌ "Should I group by layer or user story?" — default to layer-based
- ❌ "What's the build order?" — always DB → BE → FE
