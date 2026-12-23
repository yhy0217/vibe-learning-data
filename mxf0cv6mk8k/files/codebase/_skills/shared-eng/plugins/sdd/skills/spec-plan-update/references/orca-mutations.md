# Orca mutations reference

> TODO(FD-344728): Decouple this artifact from Orca-specific plan/slug/group
> concepts once Orca can consume a generic SDD spec mutation schema.

This reference covers the `orca-mutations.json` artifact produced by Step 6b for Orca specs and the Step 6j CLI execution flow that applies those mutations against the remote Plan. The Orca-side mutation contract (slug conventions, CLI flags, auth model) is owned by the Orca plugin's [`sdd-bridge`](https://github.com/Faire/orca/blob/main/plugins/orca/skills/sdd-bridge/SKILL.md) skill; this document covers only the SDD-side artifact shape and the per-action invocation summary.

## `plan_id` derivation

`<plan_id>` is derived from `spec.json` `id` by stripping the leading `YYYYMMDD-` prefix. SDD delegates this to the bridge's `sdd_slug_utils.plan_id_from_spec_id`, which mirrors `plan_id()` in Orca's `convert_handoff_to_plan.py`.

## `--out-orca-mutations` JSON shape

The machine-readable schema lives at
[`../scripts/schemas/orca-mutations.schema.json`](../scripts/schemas/orca-mutations.schema.json).

```jsonc
{
  "plan_id": "auth-cutover",
  "mutations": [
    {
      "action": "edit",
      "task_id": "P1.BE.2",
      "slug": "p1-be-2",
      "fields": {
        "title": "...",
        "description": "...",
        "depends_on": ["p1-db-1"],
      },
    },
    {
      "action": "delete",
      "task_id": "P1.DB.3",
      "slug": "p1-db-3",
      "reason": "no longer needed",
    },
    {
      "action": "add",
      "task_id": "P2.NEW.1",
      "slug": "p2-new-1",
      "plan_id": "auth-cutover",
      "title": "...",
      "description": "...",
      "depends_on_slugs": ["p1-db-1"],
      "depends_on_sdd_ids": ["P1.DB.1"],
      "repo": "orca",
      "priority": 1,
      "phase_id": 2,
      "group_id_sdd": "NEW",
      "group": { "id": "NEW", "name": "New tasks", "phase_id": 2 },
      "orca_group_id": "group-2-new",
    },
  ],
}
```

## Replace semantics

Replace entries are emitted as a `delete` (old slug, with `reason` and `replaced_by`) followed by an `add` (new slug, with `replaces_task_id` and `replaces_slug`) so the executor in Step 6j can run them as ordered primitive operations.

## New group metadata

Add mutations can introduce groups that do not yet exist in the remote Plan.
When `group_id_sdd` is new, include `group` metadata matching
`spec-apply/schema/handoff.json`'s `group_entry` shape:
`{"id": "<SDD group id>", "name": "<human-readable name>", "phase_id": <number>}`.
The Orca executor still uses `orca_group_id` for CLI calls today, but full SDD
group metadata keeps the artifact maintainable and ready for a generic
orchestrator-side mutation consumer.

## Discarded outputs (Orca only)

For Orca specs, the `state-merge`, `state-patch`, `new-tasks`, and `jira-actions` outputs are **discarded** (Steps 6c and 6f are skipped) — only `task-map.json` (Step 6d) and `orca-mutations.json` (Step 6j) are consumed downstream.

## Step 6j — CLI invocation table

Read `orca-mutations.json` and run each entry against the remote Plan in order. Stop on the first failure and surface the error — leave already-applied mutations in place so the user can re-run or repair manually. Each action maps to a `faire orca --agent` CLI call:

| Action   | CLI invocation                                                                                                                                                                                                                                                                                                                                                             |
| -------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `edit`   | `faire orca --agent task edit <slug>` with `--title`, `--description`, `--repo`, `--depends-on "<slug1>,<slug2>,...">` flags for each present key in `fields`. Use the slugified dependency list (`fields.depends_on`).                                                                                                                                                    |
| `delete` | `faire orca --agent task delete <slug>`. The `reason` and (for replace) `replaced_by` are informational — the CLI doesn't accept them, but the audit lives in `tasks.md` + spec history.                                                                                                                                                                                   |
| `add`    | `faire orca --agent add --plan-id <plan_id> --title "<title>" --description "<description>" --repo <repo>` to create the task, then `faire orca --agent task edit <new_slug> --depends-on "<dep_slugs>"` to wire dependencies. If the CLI accepts `--group-id <orca_group_id>` in the same invocation, include it; otherwise add the group assignment in a follow-up edit. |

## PR URLs / open work

For `delete` entries that carry `replaced_by`, the old task's `pr_urls` in `tasks.md` may still be open. Print them and ask the user to close or repoint branches manually — this skill does not call `gh` to close PRs.

## Auth + retries

Each CLI call uses the same `faire` SSO session validated in Step 1 (Orca flow). If the session expires mid-batch, the next call returns an auth error; stop, instruct the user to run `faire sso`, and re-run `/spec-plan-update`. Re-runs are safe because earlier mutations leave the Plan in an intermediate-but-consistent state; the next reconciliation in Step 1.5 will detect the partial apply.
