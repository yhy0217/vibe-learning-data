# Artifact Amendments

Referenced from [SKILL.md](../SKILL.md) Steps 3, 4, 6g, 6h, and 6i.

Sub-document for the artifact amendment schema, per-artifact actions, and apply/validate steps used by `spec-plan-update` to keep upstream spec artifacts (PRD, FRD, EDD, test-spec) in sync with mid-flight task plan changes.

---

## Amendment schema (`artifact_amendments`)

The `artifact_amendments` field is **required** in the proposal (but all artifacts may have `needed: false` for pure task reshuffling). Each artifact entry must include `needed` (boolean) and `reason` (string). When `needed: true`, include an `amendments` array with per-artifact actions.

Example (inside `proposal.json`):

```jsonc
{
  "artifact_amendments": {
    "prd": { "needed": false, "reason": "No scope change" },
    "frd": {
      "needed": true,
      "reason": "New task P1.BE.4 implements functionality not covered by existing FRs",
      "amendments": [
        {
          "action": "add_requirement",
          "section": "Functional Requirements > Order Processing",
          "content": "#### FR-012: Batch order validation\n\nThe system shall validate orders in batch.\n\n**Scenario:** GIVEN a batch of orders WHEN validation is triggered THEN each order is validated independently.",
          "linked_task_ids": ["P1.BE.4"],
        },
        {
          "action": "descope_requirement",
          "fr_id": "FR-008",
          "reason": "Export-CSV path dropped per Slack decision",
          "linked_task_ids": ["P1.FE.2"],
        },
      ],
    },
    "edd": {
      "needed": true,
      "reason": "New batch validation requires queue architecture design",
      "amendments": [
        {
          "action": "add_section",
          "after_section": "APIs",
          "heading": "### Batch Validation Queue",
          "content": "Queue architecture for processing batch validation requests asynchronously.",
          "linked_task_ids": ["P1.BE.4"],
        },
      ],
    },
    "test_spec": {
      "needed": true,
      "reason": "New FR-012 needs test scenarios; FR-008 scenarios should be removed",
      "amendments": [
        {
          "action": "add_scenario",
          "section": "Test Plan > Order Processing",
          "content": "### TP-Batch-001: Batch order validation\n\nValidate batch order processing end-to-end.\n\nFRs covered: FR-012",
          "covers_frs": ["FR-012"],
        },
        {
          "action": "remove_scenario",
          "scenario_id": "TP-Export-CSV-001",
          "reason": "FR-008 descoped",
        },
        {
          "action": "update_coverage_table",
          "add_frs": ["FR-012"],
          "remove_frs": ["FR-008"],
        },
      ],
    },
  },
}
```

---

## Per-artifact actions

| Artifact    | Valid actions                                                                 |
| ----------- | ----------------------------------------------------------------------------- |
| `prd`       | `update_scope`, `update_risks`, `update_metrics`                              |
| `frd`       | `add_requirement`, `modify_requirement`, `descope_requirement`                |
| `edd`       | `add_section`, `modify_section`, `remove_section`                             |
| `test_spec` | `add_scenario`, `modify_scenario`, `remove_scenario`, `update_coverage_table` |

---

## Subagent rules for proposing amendments

- For every `add` task that doesn't map to an existing `FR-xxx`, propose `frd.amendments.add_requirement` with a new FR ID.
- For every `remove` task, check if its `FR-xxx` references become uncovered — if so, propose `descope_requirement`.
- For tasks with new technical scope, propose EDD section additions.
- Always propose `test_spec` amendments when FRD amendments exist.
- PRD amendments only when scope materially expands/contracts (not for implementation-level changes).
- Each amendment must cite `linked_task_ids` for traceability back to the task mutations.
- `artifact_amendments` with all artifacts `needed: false` is valid (pure task reshuffling with no upstream doc changes).

---

## Validation (Step 4)

Run alongside `validate-proposal.py` to check that proposed amendments are well-formed against current spec artifacts:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/validate-amendments.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json
```

`validate-amendments.py` checks:

- FR-xxx ID uniqueness (no collisions with existing FRs in `frd.md`)
- `descope_requirement` / `modify_requirement` target FR IDs that exist
- EDD section references are valid (existing for modify/remove, non-duplicate for add)
- `linked_task_ids` reference task IDs in the proposal's final task set
- `covers_frs` in test-spec amendments reference FR IDs that will exist after FRD amendments

Exit 1 → surface stderr and stop. Runs for **both** engines (Samurai and Orca) — amendments are independent of `execution_engine`.

---

## Apply amendments (Step 6h)

Apply section-level amendments to upstream spec documents. Runs for **both** engines. Each artifact is applied by a parallel sub-agent using:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/apply-amendments.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json \
  --artifact {artifact_key}
```

The `--artifact` flag restricts application to a single artifact type (`frd`, `edd`, `prd`, or `test_spec`), enabling parallel dispatch of one sub-agent per artifact.

The script:

- Applies amendments in order; if at least one amendment changed the artifact text, creates a `.bak` backup of the **original** file (e.g. `frd.md.bak`) and writes the updated text. If every amendment was a no-op (target section/FR not found, unsupported action), no backup is created and the artifact is reported under `skipped`.
- Updates `last_modified_at` in the amended file's YAML frontmatter (only when at least one amendment applied).
- Outputs a JSON summary: `{ "amended": [...], "skipped": [...], "backups": [...], "outcomes": [...] }`

`outcomes` is a list of per-amendment records:

```jsonc
{
  "artifact": "frd",
  "index": 0, // index into the artifact's amendments array
  "action": "add_requirement",
  "status": "applied", // or "skipped"
  "detail": "", // populated for skipped outcomes
}
```

Step 6h sub-agents should surface any `outcomes` with `status: "skipped"` in their reply so the orchestrating agent can include them in the Step 7 hand-off summary or escalate to the user.

If `artifact_amendments` has all artifacts `needed: false`, this step is a no-op.

### Hierarchical section paths

`add_requirement` and `add_scenario` accept a `section` field that may be a hierarchical path like `"Functional Requirements > Order Processing"`. Each segment is resolved within the previous segment's section, so two siblings sharing a leaf heading (e.g. an "Overview" subsection under both "APIs" and "Data Model") are correctly disambiguated. A single-segment path (no `>`) falls back to first-match semantics.

---

## Post-apply validation (Step 6i — sanity gate)

Run existing validation scripts as a verification pass. **Warn on failures but do not block** — amendments are already applied and the user can fix manually or re-run `/spec-validate`.

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-draft/scripts/validate_tasks.py \
  .specs/{spec_id}/tasks.md \
  --frd .specs/{spec_id}/frd.md
```

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-validate/scripts/validate_references.py \
  .specs/{spec_id}/
```

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-validate/scripts/check_staleness.py \
  .specs/{spec_id}/
```

Print results inline. If any script reports errors, list them under a **Post-apply warnings** heading so the user sees what needs attention. These are advisory — they do not stop the skill.
