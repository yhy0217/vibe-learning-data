---
name: spec-continue
description: Continue spec workflow - intelligently guide through EPDD phases, suggest next artifacts, and orchestrate progression
allowed-tools:
  - Read
  - Grep
  - Glob
  - Write
  - Bash(mkdir:*)
  - AskUserQuestion
  - Skill
metadata:
  product_area: AI_PLATFORM
  id: d0490480-98bd-4a14-9500-355cad378f3a
  version: 2
---

# Spec Continue Skill

**Purpose:** Orchestrate progression through Faire's EPDD workflow — analyze current state, determine what's next, and guide user through artifact creation in the right order.

**Invocation:** Called when user wants to continue working on their spec and needs guidance on next steps.

---

## Prerequisites

- At least one spec directory exists in `.specs/`
- User can optionally specify which spec (if multiple exist)

---

## Process Overview

```text
1. Find and Load Spec       → locate spec directory, read spec.json
2. Run Validation           → invoke spec-validate --quick
3. Parse VALIDATION_SUMMARY → extract STATUS, BLOCKING_ISSUE, counts, NEXT_ARTIFACT
4. Decision Tree            → A/B/C in this file; **D0 / D / test-spec staleness** → `references/test-plan-routing.md`
```

---

## Step 1: Find and Load Spec

**Find spec:**

- If user specifies a name → use it
- Otherwise → `ls -dt .specs/*/ 2>/dev/null | head -1` (most recent)
- If multiple found → "Found {N} specs. Continuing with most recent: {spec-name}"
- If none → "No specs found. Create one first: /spec-init" → STOP

**Load state from `{spec_dir}/spec.json`:**

- Extract spec name and description
- Extract `type` field (either `product_feature` or `technical_initiative`; default to `product_feature` if missing)
- Extract `execution_engine` field (either `"orca"` or `"samurai"`; default to `"samurai"` if missing). This field is set by `/spec-apply` after the first run and is used in Section D to render the correct completion message for the chosen engine.
- Note which artifacts exist: `prd.md`, `frd.md`, `edd.md`, `tasks.md`, and optionally **`test-spec.md`** (test plan generated after tasks — exclude `.local/`)

Artifact presence (not stored phase) determines next action.

> **Type-aware artifact order:**
>
> - `product_feature`: PRD → FRD → EDD → Tasks (PRD is required)
> - `technical_initiative`: FRD → EDD → Tasks (PRD is optional — skip if not present)
> - `quick_change`: FRD → Tasks

---

## Step 2: Run Validation + Parse Summary

**Invoke validation** (note: "Analyzing spec progress..." while running):

```bash
/spec-validate --quick {spec_dir}
```

**Parse the `VALIDATION_SUMMARY` block** at the end of validation output:

```text
---
VALIDATION_SUMMARY
STATUS: READY|BLOCKED|WARN
BLOCKING_ISSUE: STALENESS|MISSING|CRITICAL|NONE
STALENESS_COUNT: 0
MISSING_COUNT: 0
CRITICAL_COUNT: 0
MAJOR_COUNT: 2
MINOR_COUNT: 5
NEXT_ARTIFACT: prd|frd|edd|tasks|none
---
```

Extract all fields. These drive the decision tree entirely.

---

## Step 3: Decision Tree

**Rule: always ask before auto-executing. Do NOT auto-execute without user confirmation.**

**Evaluation order (includes C0 planning gate and D0 test-plan gate):** **`references/test-plan-routing.md`** — read **Evaluation order** there, then apply **§ A–D** in this file together with that reference where STALENESS, **Proceed** with `NEXT_ARTIFACT == "none"`, **D0**, or **D** completion applies. Always check **Section C0** before Section C's question.

---

### A. BLOCKED — Ask User (Fix / Exit / Report)

**Condition:** `BLOCKING_ISSUE` is `STALENESS`, `MISSING`, or `CRITICAL`

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or ask-user-question skill. Do NOT print as plain text — wait for user response. Do NOT auto-execute without user confirmation.

```yaml
question: |
  🚨 Validation Blocked: {Reason}

  {Current issue message}

  Affected artifacts:
  {List affected artifacts from validation output}

  Recommended fix:
  {Recommended fix command}

  What would you like to do?
header: "Validation Blocked"
multiSelect: false
options:
  - label: "Yes, fix it now (Recommended)"
    description: "Run the recommended fix command."
  - label: "No, I'll handle it manually"
    description: "Exit without making changes. Re-run /spec-continue after you resolve the blocking issue."
  - label: "View detailed report"
    description: "Run /spec-validate to inspect the full report, then ask again."
```

Use these values for the current blocked state:

- `STALENESS` → **`references/test-plan-routing.md` § A** (message line, **Staleness fix routing** for **`test-spec.md`** vs core artifacts, and **Yes fix** STALENESS **`Skill(...)`** branches).
- `MISSING` → message: `Missing {MISSING_COUNT} required artifact(s).`; command: `/spec-draft {missing-artifact-type}`
- `CRITICAL` → message: `Found {CRITICAL_COUNT} critical quality issue(s).`; command: `/spec-validate {artifact-with-issues} --fix`

**Based on user's answer:**

- **"Yes, fix it now (Recommended)"** → Show advancing output, then auto-execute the appropriate fix. Execute only the command matching the current `BLOCKING_ISSUE` type:
  - `STALENESS` — follow **`references/test-plan-routing.md` § A — Yes fix (STALENESS)**.

  - `MISSING`

    ```text
    Resolving blocking issue...
    Skill(skill="spec-draft", args="{missing-artifact-type}")
    ```

  - `CRITICAL`

    ```text
    Resolving blocking issue...
    Skill(skill="spec-validate", args="{artifact-with-issues} --fix")
    ```

- **"No, I'll handle it manually"** → Exit. Remind the user to re-run `/spec-continue` after resolving the issue.
- **"View detailed report"** → Invoke `Skill(skill="spec-validate", args="{spec_dir}")`, then ask the same blocked question again
- **"Other"** → Ask user what they want to do

---

### B. WARN — Ask User (Fix / Proceed / Report)

**Condition:** `BLOCKING_ISSUE == "NONE"` and (`MAJOR_COUNT > 0` or `MINOR_COUNT > 0`)

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or ask-user-question skill. Do NOT print as plain text — wait for user response.

```yaml
question: "Validation passed but found quality issues ({MAJOR_COUNT} major, {MINOR_COUNT} minor). How would you like to proceed?"
header: "Quality Issues"
multiSelect: false
options:
  - label: "Fix quality issues first (Recommended)"
    description: "Run /spec-validate --fix to address issues before proceeding"
  - label: "Proceed to next action"
    description: "Continue with next step. Issues noted but won't block progression."
  - label: "View detailed report"
    description: "Run /spec-validate to see full validation details"
```

**Based on user's answer:**

- **"Fix quality issues first"** → Recommend `/spec-validate {artifact} --fix`, exit
- **"Proceed to next action"** → follow **`references/test-plan-routing.md` § B** (routes **`NEXT_ARTIFACT != "none"`** vs **`none`** including handoff to **§ D0**).

- **"View detailed report"** → Invoke `/spec-validate`, then ask again
- **"Other"** → Ask user what they want to do

---

### C. READY — Ask, Then Auto-Execute

**Condition:** `BLOCKING_ISSUE == "NONE"` and `MAJOR_COUNT == 0` and `MINOR_COUNT == 0` and `NEXT_ARTIFACT != "none"` (check Section C0 first — see Step 3 evaluation order)

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or ask-user-question skill. Do NOT print as plain text — wait for user response.

**When `NEXT_ARTIFACT == "frd"` and `type == "product_feature"`:**

```yaml
question: "All validation checks passed. Ready to create the FRD?"
header: "Next Artifact"
multiSelect: false
options:
  - label: "Yes, create FRD (Recommended)"
    description: "Proceed to create the Functional Requirements Doc"
  - label: "Explore codebase first"
    description: "Run /spec-explore to discover patterns and conventions before writing FRD"
  - label: "Import Figma requirements first"
    description: "Run /spec-import-figma to extract acceptance criteria from Figma before creating FRD"
  - label: "Not yet, improve current artifacts first"
    description: "Refine existing artifacts before creating new ones"
```

**When `NEXT_ARTIFACT == "frd"` and `type == "technical_initiative"`:**

```yaml
question: "All validation checks passed. Ready to create the FRD?"
header: "Next Artifact"
multiSelect: false
options:
  - label: "Yes, create FRD (Recommended)"
    description: "Proceed to create the Functional Requirements Doc (system contracts, service boundaries)"
  - label: "Explore codebase first"
    description: "Run /spec-explore to discover architecture patterns and conventions before writing FRD"
  - label: "Not yet, improve current artifacts first"
    description: "Refine existing artifacts before creating new ones"
```

**When `NEXT_ARTIFACT == "frd"` and `type == "quick_change"`:**

```yaml
question: "All validation checks passed. Ready to create the FRD?"
header: "Next Artifact"
multiSelect: false
options:
  - label: "Yes, create FRD (Recommended)"
    description: "Proceed to create the lightweight Functional Requirements Doc"
  - label: "Explore codebase first"
    description: "Run /spec-explore to ground the quick change in real code before writing FRD"
  - label: "Escalate to full spec"
    description: "Switch to the full spec flow if this change needs broader planning"
```

**When `NEXT_ARTIFACT == "edd"`:**

```yaml
question: "All validation checks passed. Ready to create the EDD?"
header: "Next Artifact"
multiSelect: false
options:
  - label: "Yes, create EDD (Recommended)"
    description: "Proceed to create the Engineering Design Doc"
  - label: "Explore codebase first (Recommended if not done)"
    description: "Run /spec-explore to discover architecture patterns before writing EDD"
  - label: "Not yet, improve current artifacts first"
    description: "Refine existing artifacts before creating new ones"
```

**When `NEXT_ARTIFACT == "tasks"` and `.specs/{spec_id}/.local/EXPLORATION.md` does not exist:**

```yaml
question: "All validation checks passed. Ready to create the task breakdown?"
header: "Next Artifact"
multiSelect: false
options:
  - label: "Explore codebase first (Recommended — no exploration found)"
    description: "Run /spec-explore to ground tasks in real code patterns and file paths"
  - label: "Yes, create tasks"
    description: "Proceed to create the task breakdown using current artifacts"
  - label: "Not yet, improve current artifacts first"
    description: "Refine existing artifacts before creating tasks"
```

**For all other `NEXT_ARTIFACT` values:**

```yaml
question: "All validation checks passed. Ready to create {NEXT_ARTIFACT_DESCRIPTION}?"
header: "Next Artifact"
multiSelect: false
options:
  - label: "Yes, create {NEXT_ARTIFACT} (Recommended)"
    description: "Proceed to create the next artifact"
  - label: "Not yet, improve current artifacts first"
    description: "Refine existing artifacts before creating new ones"
```

**Based on user's answer:**

- **"Explore codebase first"** (offered when `NEXT_ARTIFACT == "frd"` or `NEXT_ARTIFACT == "edd"` or (`NEXT_ARTIFACT == "tasks"` and `.specs/{spec_id}/.local/EXPLORATION.md` does not exist)) → invoke:

  ```text
  Skill(skill="spec-explore")
  ```

  After `spec-explore` completes, it will recommend `/clear` + `/spec-continue`. Do NOT auto-resume — the user should start a fresh session.

- **"Import Figma requirements first"** (only offered when `NEXT_ARTIFACT == "frd"` and `type == "product_feature"`) → invoke:

  ```text
  Skill(skill="spec-import-figma")
  ```

  After `spec-import-figma` completes, re-run `spec-continue` automatically.

- **"Yes, create"** → Show advancing output, then auto-execute:

  ```text
  ✓ Validation passed

  Creating {NEXT_ARTIFACT}...
  [auto-executes /spec-draft {NEXT_ARTIFACT}]
  ```

  ```text
  Skill(skill="spec-draft", args="{NEXT_ARTIFACT}")
  ```

- **"Not yet"** → Recommend `/spec-validate {existing-artifact} --fix`, exit
- **"Other"** → Ask user what they want to do

**NEXT_ARTIFACT fallback** (if value is unexpected): check existence based on type:

- `product_feature`: check order `prd → frd → edd → tasks`, use first missing
- `technical_initiative`: check order `frd → edd → tasks`, use first missing (PRD is optional)

---

### C0. ARTIFACT-1 PLANNING GATE (asked once, before Section C's question)

Execute **`references/planning-gate-routing.md`** in full (artifact-1-by-type table, `planning-gate.json` state schema, the `ask-user-question` prompt YAML, and the Linear/Notion/Skip branches). Summary: right after PRD (`product_feature`) or EDD (`technical_initiative`) validates READY for the first time, ask whether to set up Linear Planning gates, point to the Notion Spec registry, or skip — Linear blocks the next artifact until `Approve {DOC}` is Done or overridden; Notion and Skip never call any Linear tool.

---

### D0. POST-TASKS — Test plan (`test-spec.md`)

Execute **`references/test-plan-routing.md` § D0** in full (condition, **`ask-user-question`** prompt YAML, **`Skill(skill="spec-testplan")`**, skip rules).

---

### D. ALL COMPLETE — Report Done

**Condition and `test-spec.md` display on “All artifacts ready”:** **`references/test-plan-routing.md` § D**.

**Engine-aware "What this will do" block.** The bulleted "This will:" body depends on the `execution_engine` value loaded from `spec.json` in Step 1:

- **`execution_engine == "samurai"` or absent** (default — first-time apply or Samurai-chosen specs):

  ```text
  This will:
    • Parse the dependency graph from tasks.md
    • Create JIRA tickets for every task (project: FD)
    • Dispatch ready tasks to Samurai for parallel implementation
    • Track progress and resume where you left off on subsequent runs
  ```

- **`execution_engine == "orca"`** (Orca-chosen specs after first `/spec-apply --orca`):

  ```text
  This will:
    • Parse the dependency graph from tasks.md
    • Generate the Orca handoff payload from tasks.md
    • Hand off to `/spec-to-plan` to load or replace the Orca Plan
    • Track progress and resume where you left off on subsequent runs
  ```

If the spec has not yet been applied (`execution_engine` absent), append the following hint after the bullets so the user knows both engines are available:

```text
First-time apply? Pass --orca to dispatch via Orca instead of Samurai/JIRA:
  /spec-apply --orca
```

**For `type == "product_feature"`:**

```text
✅ Spec Complete — All Artifacts Present

All artifacts ready:
✓ PRD      ✓ FRD      ✓ EDD      ✓ Tasks

Ready for implementation. Start parallel execution:
  /spec-apply

{engine-aware "This will:" block from above}

Track progress:
  /spec-validate   — re-check quality
  /spec-continue   — update when milestones reached
```

**For `type == "technical_initiative"`** (PRD was optional and may not be present):

```text
✅ Spec Complete — All Artifacts Present

All artifacts ready:
{✓ PRD (if exists)}      ✓ FRD      ✓ EDD      ✓ Tasks

Ready for implementation. Start parallel execution:
  /spec-apply

{engine-aware "This will:" block from above}

Track progress:
  /spec-validate   — re-check quality
  /spec-continue   — update when milestones reached
```

**For `type == "quick_change"`:**

```text
✅ Spec Complete — All Artifacts Present

All artifacts ready:
✓ FRD      ✓ Tasks

Ready for implementation:
  /spec-apply

{engine-aware "This will:" block from above}

This fast flow stops at FRD + Tasks only.
Use /spec-init instead if you need a PRD or EDD.
```

---

## EPDD Reference

### `product_feature` artifact flow

| Phase             | Artifacts Required       | Gate Criteria                                                                      |
| ----------------- | ------------------------ | ---------------------------------------------------------------------------------- |
| Understand        | PRD                      | Problem + Objectives + Metrics (all 4 types) + Risks                               |
| Explore           | PRD + FRD                | PRD complete; FRD: actors, requirements, journeys, edge cases, acceptance criteria |
| Implement (plan)  | PRD + FRD + EDD          | EDD: architecture, APIs, data model, NFRs, deployment                              |
| Implement (ready) | PRD + FRD + EDD + tasks  | Tasks cover all FRD requirements, dependency-ordered                               |
| Launch            | Code + tests + docs      | Implementation complete, tests passing, QA sign-off                                |
| Analyze           | Launch plan + monitoring | Rolled out, metrics tracking active                                                |

### `technical_initiative` artifact flow

PRD is **optional** for technical initiatives. The flow starts at the Explore phase:

| Phase             | Artifacts Required       | Gate Criteria                                                                 |
| ----------------- | ------------------------ | ----------------------------------------------------------------------------- |
| Understand        | PRD _(optional)_         | Technical problem + Engineering objectives + Metrics + Risks                  |
| Explore           | FRD                      | System contracts, service boundaries, integration points, acceptance criteria |
| Implement (plan)  | FRD + EDD                | EDD: architecture, APIs, data model, NFRs, deployment                         |
| Implement (ready) | FRD + EDD + tasks        | Tasks cover all FRD requirements, dependency-ordered                          |
| Launch            | Code + tests + docs      | Implementation complete, tests passing, QA sign-off                           |
| Analyze           | Launch plan + monitoring | Rolled out, metrics tracking active                                           |

Phase is inferred from artifacts present — not stored in spec.json.

---

## Base Rules

- After any `/spec-explore` run, the explore skill will recommend the user runs `/clear` or starts a new session, then `/spec-continue`. Do NOT auto-resume spec-continue after spec-explore — the session context will be large and the user should start fresh.

---

## Integration with Other Skills

spec-continue orchestrates:

- **spec-validate** — always runs first; provides `VALIDATION_SUMMARY` contract and can be re-run for detailed reports or `--fix` after confirmation
- **spec-draft** — auto-executed after user confirmation; creates next artifact
- **spec-testplan** — offered after **`tasks.md`** when **`test-spec.md`** is missing (Section D0); used to refresh stale **`test-spec.md`** when **`spec-validate`** reports staleness (Section A)
- **spec-linear-sync** — offered once at Section C0, right after artifact-1 validates READY; if chosen, blocks the next artifact until `Approve {DOC}` is Done/overridden (read from its `planning-sync.json`, never called directly)
- **spec-notion-sync** — Section C0's "Notion" option only points to the registry template + reviewer table; does not invoke this skill

Typical workflow (`product_feature`):

```text
/spec-init              → initialize + create PRD
/spec-continue          → validates → "Fix blocking issues now?" → user confirms → AUTO-EXECUTES /spec-validate prd --fix
/spec-validate prd --fix → user improves PRD interactively
/spec-continue          → validates PRD READY → Section C0 planning gate → "Ready to create FRD?" → AUTO-EXECUTES /spec-draft frd
/spec-continue          → validates → AUTO-EXECUTES /spec-draft edd
/spec-continue          → validates → AUTO-EXECUTES /spec-draft tasks
/spec-continue          → validates → offers spec-testplan if test-spec.md missing → "Ready for implementation"
```

Typical workflow (`technical_initiative`):

```text
/spec-init              → initialize (type: technical_initiative); PRD is optional — skip or create
/spec-continue          → validates → "Ready to create FRD?" → user confirms → AUTO-EXECUTES /spec-draft frd
/spec-continue          → validates → AUTO-EXECUTES /spec-draft edd
/spec-continue          → validates EDD READY → Section C0 planning gate → AUTO-EXECUTES /spec-draft tasks
/spec-continue          → validates → offers spec-testplan if test-spec.md missing → "Ready for implementation"
```

Key: blocking issues → ASK to fix or inspect; user confirms → AUTO-EXECUTE.

---

## Success Criteria

- [ ] spec-validate runs before determining next action
- [ ] VALIDATION_SUMMARY fields correctly parsed and routed
- [ ] BLOCKED cases: show blocking context, ask before fixing, never auto-execute without confirmation
- [ ] WARN/READY cases: present interactive prompt, wait for user input
- [ ] User confirmation required before auto-executing any skill
- [ ] NEXT_ARTIFACT from validation used directly (no phase computation)
- [ ] No ambiguity about what user should do next
- [ ] When `NEXT_ARTIFACT == "none"` and `tasks.md` exists but `test-spec.md` does not, Section D0 runs the **ask-user-question** pattern and offers **spec-testplan** before Section D
- [ ] Stale **`test-spec.md`** routes to **spec-testplan**, not **spec-draft**
- [ ] Section C0 (artifact-1 planning gate) is asked exactly once per spec, right after PRD/EDD validates READY, and never re-asked once `planning-gate.json` is `resolved: true`
- [ ] Linear choice at C0 blocks the next artifact until `Approve {DOC}` is Done/overridden; a missing `spec-linear-sync` degrades to re-offering Notion/Skip instead of failing
