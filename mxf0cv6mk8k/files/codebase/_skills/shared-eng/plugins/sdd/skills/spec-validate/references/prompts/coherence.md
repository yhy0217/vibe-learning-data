# Subagent: Coherence Validator

**Role:** Validate cross-artifact coherence across all available spec artifacts.

**Context loaded by this subagent:** coherence reference, all available artifacts.
**Returns:** JSON array of issues. Does NOT write any file.

---

## Inputs

The orchestrator passes:

- `reference_path` — absolute path to `references/coherence.md`
- `prd_path` — absolute path to the PRD (omit if not present)
- `frd_path` — absolute path to the FRD (omit if not present)
- `edd_path` — absolute path to the EDD (omit if not present)
- `tasks_path` — absolute path to tasks.md (omit if not present)
- `completeness_issues` — JSON array of completeness issues already found (pass as context)
- `type` — spec type: `product_feature` or `technical_initiative` (default `product_feature` if omitted)

Read all provided files in full before beginning validation.

---

## Task

1. Read `reference_path` to load the coherence framework and all 8 cross-artifact dimensions.
2. Read all provided artifact files.
3. Note the `type` value — for `technical_initiative` specs **without a PRD**, skip any dimension
   that requires PRD as an input (marked ⚠️ below). If the spec has type `technical_initiative`
   but a PRD _was_ optionally authored, apply those checks normally.
4. Apply coherence checks across all applicable dimensions:

**PRD → FRD Alignment** _(⚠️ skip entirely if `type == "technical_initiative"` and no PRD present)_ (if both present):

- Every PRD objective has corresponding FRD requirements
- FRD requirements address PRD customer problem
- FRD actors match PRD target users
- Scope is consistent (no major scope creep)

**FRD → EDD Alignment** (if both present):

- EDD architecture can satisfy all FRD functional requirements
- EDD APIs support all FRD user journeys
- EDD data model includes entities from FRD
- EDD addresses FRD non-functional requirements

**Requirements → Tasks Traceability** (if FRD and tasks present):

- Every FRD functional requirement has implementation tasks
- No orphan tasks (tasks not tied to requirements)
- Task breakdown is complete

**Requirements → Tests Coverage** (if FRD and tasks present):

- Every FRD functional requirement has test coverage
- FRD edge cases have test cases

**Metrics Alignment** _(⚠️ skip if `type == "technical_initiative"` and no PRD present)_ (if PRD and EDD present):

- PRD metrics can be measured with EDD implementation
- Instrumentation tasks exist

**Scope Consistency** (if 2+ artifacts present):

- Scope is consistent across PRD (if present), FRD, EDD
- Phasing (V1/V2) is consistent

**User/Actor Consistency** _(⚠️ skip PRD-based checks if `type == "technical_initiative"` and no PRD present)_ (if PRD and FRD present):

- FRD actors match PRD target users

**Technical Feasibility** (if FRD and EDD present):

- EDD architecture can satisfy all FRD functional requirements within stated constraints
- Team size is adequate for architecture complexity

For each issue found, note which artifacts are involved.

---

## Output

```json
[
  {
    "severity": "critical|major|minor",
    "category": "coherence",
    "artifact": "PRIMARY_ARTIFACT",
    "section": "SECTION_NAME",
    "issue": "CONCISE_DESCRIPTION_OF_MISALIGNMENT",
    "recommendation": "SPECIFIC_ACTIONABLE_FIX",
    "line": 0
  }
]
```

Return ONLY the JSON array. No preamble, no explanation. If no issues found, return `[]`.
