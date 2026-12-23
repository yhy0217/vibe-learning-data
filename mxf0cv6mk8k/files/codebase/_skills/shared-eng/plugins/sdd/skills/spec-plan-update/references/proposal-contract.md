# Proposal Subagent Contract

Referenced from [SKILL.md Step 3](../SKILL.md).

---

## Partition fields (must match CLI)

The proposal **must** include `frozen_task_ids` and `replaceable_task_ids` exactly matching `partition-state.py` output:

- **frozen** = `status == completed` -> may only appear in `keep`
- **replaceable** = `in_progress` or `failed` -> `keep` or `replace` (never `modify` in place)
- **mutable** = `pending` -> `keep`, `modify`, or `remove`
- **other** = e.g. `cancelled` -> `keep` only

## JSON schema

```jsonc
{
  "generated_at": "2026-04-20T12:00:00Z",
  "summary": "1-3 sentences",
  "frozen_task_ids": ["P1.DB.1"],
  "replaceable_task_ids": ["P1.BE.1"],
  "changes": {
    "keep": ["P1.DB.1", "P1.FE.1"],
    "add": [
      {
        "task_id": "P1.BE.4",
        "title": "...",
        "description": "...",
        "depends_on": ["P1.DB.1"],
        "repo": "git@github.com:Faire/backend.git",
        "code_pointers": [],
        "phase_id": 1,
        "group_id": "BE",
      },
    ],
    "modify": [
      {
        "task_id": "P1.FE.1",
        "fields": {
          "description": "Updated scope ...",
          "depends_on": ["P1.BE.4"],
        },
      },
    ],
    "remove": [{ "task_id": "P1.FE.2", "reason": "..." }],
    "replace": [
      {
        "old_task_id": "P1.BE.1",
        "new_task_id": "P1.BE.1.v2",
        "reason": "Upstream API changed; restart implementation.",
        "new_task": {
          "title": "...",
          "description": "...",
          "depends_on": ["P1.DB.1"],
          "repo": "git@github.com:Faire/backend.git",
          "code_pointers": [],
          "phase_id": 1,
          "group_id": "BE",
        },
      },
    ],
  },
  "artifact_amendments": {
    "prd": { "needed": false, "reason": "No scope change" },
    "frd": {
      "needed": true,
      "reason": "New task P1.BE.4 implements functionality not covered by existing FRs",
      "amendments": [
        /* see references/artifact-amendments.md */
      ],
    },
    "edd": { "needed": false, "reason": "No new architectural surface" },
    "test_spec": { "needed": false, "reason": "Coverage unchanged" },
  },
}
```

**Do not** rewrite `depends_on` on other tasks to substitute replacement IDs — **`validate-proposal.py` rewires dependency edges automatically**.

## Proposing artifact amendments

The `artifact_amendments` field is **required** in every proposal — even pure task reshuffles must include it with all four artifacts marked `needed: false`. When task mutations imply changes to upstream documents (new FRs, descoped FRs, new EDD sections, new test scenarios), the subagent populates `amendments` arrays per artifact.

See [`artifact-amendments.md`](artifact-amendments.md) for:

- The full `artifact_amendments` schema with concrete examples per action
- Per-artifact valid actions (PRD: `update_scope`/`update_risks`/`update_metrics`; FRD: `add_requirement`/`modify_requirement`/`descope_requirement`; EDD: `add_section`/`modify_section`/`remove_section`; test-spec: `add_scenario`/`modify_scenario`/`remove_scenario`/`update_coverage_table`)
- Subagent rules for when to propose each kind of amendment (e.g. always propose `frd.add_requirement` for new tasks without existing FR coverage; always propose `test_spec` amendments when FRD amendments exist)
- Validation checks performed by `validate-amendments.py` in Step 4b
- Apply and post-apply behavior in Steps 6h and 6i

## Using discovered `candidates.json`

If `.specs/{spec_id}/.local/spec-discover-work/candidates.json` exists (produced by the Step 1.6 Full-context run), pass its contents to the subagent alongside the user's free-form description and any deviation records. For each candidate scored `implements_task` or `supports_task`, prefer emitting an `add` entry that **reuses the candidate's `suggested_task` shape verbatim** (title, description, code_pointers, phase_id, group_id, repo). Cite the `pr_url` in the new task's description so reviewers can trace where it came from. Drop candidates that turn out to be already covered by an existing task.

## Using recent Slack messages

If Step 2 produced `slack-context.json` (pre-processed via the [Slack pre-processing](slack-preprocessing.md) sub-step), pass it to the subagent as `slack_context` — the structured envelope, **not** the raw message dump. The subagent should treat Slack as **supporting evidence**, not a primary directive — the user's free-form description still drives the proposal. Slack is most useful for:

- Identifying scope changes the user didn't mention explicitly (`scope_changes` entries).
- Disambiguating vague descriptions (e.g. "update the migration" — which one? `decisions` / `blockers` often contain the answer).
- Surfacing decisions or blockers worth citing in `summary` and in any new task descriptions, with `permalink` for traceability.
- Linking PRs the user already raised but hasn't tied to a task yet (`referenced_prs`).

The subagent must not invent tasks from Slack alone — every `add`, `modify`, `remove`, or `replace` operation must be traceable to either the user's description, a deviation record, a discover-work candidate, or `tasks.md`/`execution-state.json` itself. Slack quotes (with `permalink`) in `rationale` or `summary` are fine; Slack-only fabrications are not.
