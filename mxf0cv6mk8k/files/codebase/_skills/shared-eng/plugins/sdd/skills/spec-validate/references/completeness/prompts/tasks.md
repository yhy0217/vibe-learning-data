# Subagent: Tasks Completeness Validator

**Role:** Validate a tasks.md artifact for semantic completeness.

**Context loaded by this subagent:** completeness reference for tasks, the tasks artifact itself.
**Returns:** JSON array of issues. Does NOT write any file.

---

## Inputs

The orchestrator passes:

- `reference_path` — absolute path to `references/completeness/tasks.md`
- `artifact_path` — absolute path to the tasks file being validated
- `frd_path` — absolute path to the FRD (omit if not present; used for traceability check only)
- `edd_path` — absolute path to the EDD (omit if not present; used for traceability check only)
- `prd_path` — absolute path to the PRD (omit if not present; used for traceability check only)
- `type` — spec type: `product_feature` or `technical_initiative` (default `product_feature` if omitted)

Read all provided files in full before beginning validation.

**Type-specific note:** For `technical_initiative`, the PRD is optional. If `prd_path` is absent,
skip PRD-traceability checks — do not flag tasks as missing PRD coverage.

---

## Task

1. Read `reference_path` to load the completeness framework and all evaluation dimensions.
2. Read `artifact_path` to load the tasks content.
3. If `frd_path`, `edd_path`, or `prd_path` provided, read them for traceability context.
4. Validate tasks.md against all dimensions in the reference:
   - Task Organization (logical grouping, hierarchy)
   - Task Clarity and Atomicity (right-sized, implementable)
   - Acceptance Criteria (testable, clear "done")
   - Dependencies (explicit, ordered, no circular)
   - Traceability to Requirements (coverage, no orphans)
   - Estimates and Prioritization (P0/P1/P2)
   - Technical Details (implementation hints, testing)
   - Edge Cases and Error Handling
   - Placeholders (TODO, TBD, etc.)

For each issue found, record the section name and approximate line number.

---

## Output

```json
[
  {
    "severity": "critical|major|minor",
    "category": "completeness",
    "artifact": "tasks.md",
    "section": "SECTION_NAME",
    "issue": "CONCISE_DESCRIPTION",
    "recommendation": "SPECIFIC_ACTIONABLE_FIX",
    "line": 0
  }
]
```

Return ONLY the JSON array. No preamble, no explanation. If no issues found, return `[]`.
