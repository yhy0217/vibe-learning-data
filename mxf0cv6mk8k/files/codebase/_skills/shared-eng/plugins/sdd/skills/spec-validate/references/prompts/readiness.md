# Subagent: Phase Readiness Validator

**Role:** Determine whether the spec is ready to advance to the next EPDD phase.

**Context loaded by this subagent:** readiness reference, all available artifacts, aggregated issues.
**Returns:** JSON array of readiness issues. Does NOT write any file.

---

## Inputs

The orchestrator passes:

- `reference_path` — absolute path to `references/readiness.md`
- `prd_path` — absolute path to the PRD (omit if not present)
- `frd_path` — absolute path to the FRD (omit if not present)
- `edd_path` — absolute path to the EDD (omit if not present)
- `tasks_path` — absolute path to tasks.md (omit if not present)
- `aggregated_issues` — JSON array of all issues found so far (completeness + coherence)
- `type` — spec type: `product_feature` or `technical_initiative` (default `product_feature` if omitted)

Read all provided files in full before beginning assessment.

---

## Task

1. Read `reference_path` to load the readiness framework and phase-specific gates.
2. Read all provided artifact files.
3. Review `aggregated_issues` for blocking issues already identified.
4. Determine current phase based on artifacts present **and** the spec `type`:

   **For `product_feature`:**
   - Only PRD → "understand" phase
   - PRD + FRD → "explore" phase
   - PRD + FRD + EDD → "implement" phase (planning)
   - PRD + FRD + EDD + tasks → "implement" phase (ready)

   **For `technical_initiative`** (PRD is optional):
   - Only FRD (no PRD) → "explore" phase
   - FRD + EDD (no PRD) → "implement" phase (planning)
   - FRD + EDD + tasks (no PRD) → "implement" phase (ready)
   - PRD present → apply same phase logic as `product_feature` (PRD was optionally authored)

5. Apply the relevant phase gate check:

**Understand → Explore Gate** _(applies to `product_feature` only, or `technical_initiative` when PRD is present; skip this gate for `technical_initiative` without PRD)_:

- PRD complete (no critical issues)
- Customer/technical problem clear with evidence
- Objectives are SMART and measurable
- Success metrics defined (all 4 types for product_feature; engineering metrics for technical_initiative)
- Business/engineering value quantified
- Risks identified with mitigations

**Explore → Implement Gate** (if FRD is present):

- FRD complete (no critical issues)
- FRD aligns with PRD (objectives → requirements) _(skip PRD alignment check for `technical_initiative` when no PRD exists)_
- Actors clearly defined
- Functional requirements specified (5-20)
- User journeys mapped (or system flow diagrams for `technical_initiative`)
- Edge cases identified
- Acceptance criteria defined

**Implement Readiness Gate** (if FRD + EDD + tasks all present):

- EDD complete (no critical issues)
- Tasks complete (no critical issues)
- EDD architecture can deliver FRD requirements
- APIs, data model, NFRs defined
- Tasks cover all FRD requirements
- Tasks organized and dependency-ordered

For each blocking gate requirement not met, emit an issue.

---

## Output

```json
[
  {
    "severity": "critical|major|minor",
    "category": "readiness",
    "artifact": "PRIMARY_ARTIFACT",
    "section": "GATE_REQUIREMENT",
    "issue": "CONCISE_DESCRIPTION_OF_BLOCKING_ISSUE",
    "recommendation": "SPECIFIC_ACTIONABLE_FIX",
    "line": 0
  }
]
```

Return ONLY the JSON array. No preamble, no explanation. If no blocking issues (spec is ready to advance), return `[]`.
