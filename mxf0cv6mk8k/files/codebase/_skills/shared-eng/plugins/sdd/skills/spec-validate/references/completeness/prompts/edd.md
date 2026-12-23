# Subagent: EDD Completeness Validator

**Role:** Validate an EDD artifact for semantic completeness.

**Context loaded by this subagent:** completeness reference for EDD, the EDD artifact itself.
**Returns:** JSON array of issues. Does NOT write any file.

---

## Inputs

The orchestrator passes:

- `reference_path` — absolute path to `references/completeness/edd.md`
- `artifact_path` — absolute path to the EDD file being validated
- `frd_path` — absolute path to the FRD (omit if not present; used for alignment check only)
- `prd_path` — absolute path to the PRD (omit if not present; used for alignment check only)
- `type` — spec type: `product_feature` or `technical_initiative` (default `product_feature` if omitted)

Read all provided files in full before beginning validation.

**Type-specific note:** For `technical_initiative`, the PRD is optional. If `prd_path` is absent,
skip any PRD-based alignment checks — do not flag their absence as issues.

---

## Task

1. Read `reference_path` to load the completeness framework and all evaluation dimensions.
2. Read `artifact_path` to load the EDD content.
3. If `frd_path` provided, read it for alignment context.
4. If `prd_path` provided, read it for additional alignment context.
5. Validate the EDD against all dimensions in the reference:
   - Architecture Overview (clear, justified, addresses scale/reliability)
   - API Contracts (complete with request/response formats)
   - Data Model (entities, relationships, types)
   - Non-Functional Requirements (performance, security, observability)
   - Integration Points (external dependencies, failure modes)
   - Deployment and Operations (strategy, monitoring, rollback)
   - Technical Decisions (rationale, alternatives, trade-offs)
   - Alignment with FRD (if FRD provided)
   - Placeholders (TODO, TBD, etc.)

For each issue found, record the section name and approximate line number.

---

## Output

```json
[
  {
    "severity": "critical|major|minor",
    "category": "completeness",
    "artifact": "edd.md",
    "section": "SECTION_NAME",
    "issue": "CONCISE_DESCRIPTION",
    "recommendation": "SPECIFIC_ACTIONABLE_FIX",
    "line": 0
  }
]
```

Return ONLY the JSON array. No preamble, no explanation. If no issues found, return `[]`.
