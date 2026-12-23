# Orca Task Reconciliation

Referenced from [SKILL.md Step 1.5](../SKILL.md). Runs only when `spec.json` `execution_engine == "orca"`.

The Orca-side projection contract (status mapping, slug conventions, plan payload schema) is exposed through `faire orca --agent --json plan show <plan_id> --view=sdd`. This document covers only the SDD-side reconciliation pipeline that consumes that output.

Treats Orca remote as the source of truth for the Plan's task list. Tasks may have been added, removed, or modified in Orca since the spec was last touched, so before any context-gathering or proposal work, this step:

1. Fetches the full Orca task map (against the **remote Faire sandbox** via the `faire orca` wrapper).
2. Diffs it against local `tasks.md`.
3. Confirms the diff with the user.
4. Overwrites `tasks.md` from Orca on approval and regenerates the DAG / handoff.

After reconciliation, the rest of the skill (context, proposal, validate, apply) runs on a `tasks.md` that matches Orca by construction.

---

## Step 1.5.0 — Verify Faire authentication

The fetch step shells out to `faire orca ...`, which requires an active Faire SSO session against the sandbox (CS sign-in may also be required on first use). Verify before running:

```bash
faire sso --check 2>/dev/null || faire whoami 2>/dev/null
```

If both checks fail (or the subsequent `fetch-orca-tasks.py` returns an auth error), stop the skill and tell the user:

> "Could not access the Faire sandbox via `faire orca`. Run `faire sso` and complete the browser sign-in (CS sign-in may be required). If `faire orca` still returns an auth error after a fresh SSO session, fall back to environment-targeted auth: `DEFAULT_ENV=staging faire auth` (or `faire auth --env staging`). Then re-run `/spec-plan-update`."

A future enhancement may add a prompt up-front to choose between local Orca and the remote sandbox; for now remote is the canonical case and the only mode wired through.

---

## Step 1.5a — Fetch the Orca task map

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/fetch-orca-tasks.py \
  --spec-dir .specs/{spec_id}
```

Wraps `faire orca --agent --json plan show <plan_id> --view=sdd`, which asks Orca to emit the projected SDD task map directly. The `<plan_id>` is derived from `spec.json` `id` by stripping the leading `YYYYMMDD-` date prefix. Override with `--plan-id <id>` if the spec's Plan was loaded under a custom id.

The Orca view produces the SDD task map shape, resolving `coding_status` / `queue_state` to the partition vocabulary (`completed` / `in_progress` / `pending` / `failed`) and reverse-slugifying task and group ids. The result is written to:

```text
.specs/{spec_id}/.local/spec-plan-update/orca-tasks.json
```

Shape (the on-disk file is the projected flat shape described by `spec-apply/scripts/schemas/sdd-task-map.schema.json`):

```jsonc
{
  "plan": { "id": "...", "name": "..." },
  "tasks": {
    "P1.DB.1": {
      "title": "...",
      "description": "...",
      "depends_on": ["P1.DB.0"],
      "repo": "orca",
      "deployment_unit": "",
      "code_pointers": [],
      "phase_id": 1,
      "group_id": "DB",
      "bridge_task_type": null,
      "status": "completed",
      "pr_urls": ["https://github.com/Faire/backend/pull/12345"],
    },
  },
}
```

Orca handles ID translation, status resolution, and metadata extraction; see the Orca `schemas/sdd-task-map.json` schema for the full output contract. Tasks added via `orca task add` with non-SDD IDs are passed through unchanged and surface as `orca_only` entries in the diff.

If `fetch-orca-tasks.py` exits non-zero, **stop the skill** and surface the error. Failures here are unambiguous: the `faire` CLI is missing, the Faire SSO session is expired, the Plan does not exist on the remote sandbox, `--view=sdd` failed, or the schema drifted. None of these are safe to silently skip — re-auth via `faire sso` if the message indicates a session issue; otherwise fix the underlying problem and re-run.

---

## Step 1.5b — Compute the task diff

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/compute-task-diff.py \
  --spec-dir .specs/{spec_id} \
  --orca-tasks .specs/{spec_id}/.local/spec-plan-update/orca-tasks.json
```

Output JSON:

```jsonc
{
  "orca_only": [{ "task_id": "P2.NEW.1", "title": "...", "status": "pending" }],
  "local_only": [{ "task_id": "P1.OLD.5" }],
  "modified": [
    {
      "task_id": "P1.BE.1",
      "field_diffs": {
        "title": { "local": "old", "orca": "new" },
        "depends_on": { "local": ["P1.DB.1"], "orca": ["P1.DB.1", "P1.DB.2"] },
      },
    },
  ],
  "matching": ["P1.DB.1", "P1.FE.1"],
  "is_empty": false,
}
```

Diffable fields: `title`, `description`, `depends_on`, `repo`, `phase_id`, `group_id`. `status`, `code_pointers`, `deployment_unit`, `bridge_task_type`, `pr_urls`, and `priority` are intentionally **not** diffed (status is a runtime concern handled by `partition-state.py`; the others either have schema mismatches between Orca and local or are local-only metadata).

If `is_empty: true`, **skip the rest of Step 1.5 silently** and proceed to Step 1.6. No prompt, no version bump, no message to the user — there is nothing to reconcile.

---

## Step 1.5c — Present the diff and confirm

Render the diff for the user before asking. Group by category:

```text
Orca remote has changes vs local tasks.md for {spec_name} ({plan_id}):

  + Added in Orca (will be added to tasks.md):
      P2.NEW.1   "..."   (status: pending)

  - Removed from Orca (will be removed from tasks.md):
      P1.OLD.5

  ~ Modified in Orca (will overwrite tasks.md):
      P1.BE.1
        title:      "old"        -> "new"
        depends_on: [P1.DB.1]    -> [P1.DB.1, P1.DB.2]
```

Then present the options to the user interactively (follow the [`ask-user-question`](../../ask-user-question/SKILL.md) skill pattern):

- **Question:** `Reconcile tasks.md from Orca?`
- **Header:** `Reconcile`
- **Options:**

| Option                                               | Behavior                                                                                                                                                                   |
| ---------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Approve and reconcile tasks.md from Orca` (default) | Run Step 1.5d to overwrite `tasks.md`, regenerate the DAG, bump `spec.json` version, refresh `handoff.json`. Then continue to Step 1.6.                                    |
| `Discard — investigate manually`                     | Stop the skill. The `orca-tasks.json` and diff stay under `.local/spec-plan-update/` for the user to inspect. Recommend re-running `/spec-plan-update` after manual edits. |

Pre-select `Approve and reconcile tasks.md from Orca` as the default — the user has already been shown the full diff and Orca is the source of truth.

---

## Step 1.5d — Apply the reconciliation

On approval, run the apply sequence in order. Stop on the first failure and leave the partially-applied artifacts in place so the user can recover.

1. **Build a flat task map keyed for `serialize-tasks.py`.** The `orca-tasks.json` `tasks` dict already matches the shape `serialize-tasks.py` expects (the same shape `apply-proposal.py` produces). Write it directly to a scratch file:

   ```bash
   python3 -c "import json,sys; d=json.load(open(sys.argv[1])); json.dump(d['tasks'], open(sys.argv[2],'w'), indent=2)" \
     .specs/{spec_id}/.local/spec-plan-update/orca-tasks.json \
     .specs/{spec_id}/.local/spec-plan-update/orca-task-map.json
   ```

2. **Overwrite `tasks.md` from the Orca task map.**

   ```bash
   python3 ${CLAUDE_SKILL_DIR}/scripts/serialize-tasks.py \
     --spec-dir .specs/{spec_id} \
     --task-map .specs/{spec_id}/.local/spec-plan-update/orca-task-map.json \
     --output .specs/{spec_id}/tasks.md
   ```

3. **Validate the new DAG.**

   ```bash
   python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts/check-dag.py .specs/{spec_id}/tasks.md
   ```

   On failure: restore `tasks.md` from `git` and stop. The diff was wrong (probably a schema bug) — do not proceed.

4. **Bump `spec.json` version.** This makes the reconciliation auditable on its own, separate from any later proposal-apply bump.

   ```bash
   python3 ${CLAUDE_SKILL_DIR}/scripts/bump-spec-version.py \
     --spec-dir .specs/{spec_id}
   ```

5. **Regenerate `handoff.json`** so any downstream tools that read it see the reconciled task list immediately.

   ```bash
   python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts/parse-tasks.py \
     --spec-dir .specs/{spec_id}/ \
     --output .specs/{spec_id}/.local/spec-apply/handoff.json
   ```

6. Print a one-line summary and continue to Step 1.6:

   ```text
   ✅ Reconciled tasks.md from Orca (added: 1, removed: 1, modified: 1). Spec version bumped to {new_version}.
   ```

---

## Edge cases

- **Empty diff:** Skip Step 1.5 silently as soon as `is_empty: true` is observed. No version bump, no prompt, no log line — there is nothing to reconcile.
- **`faire` CLI missing:** `fetch-orca-tasks.py` exits 1 with a clear error. Stop the skill and surface the error. Do not fall back to "treat tasks.md as source of truth" — that is exactly the bug this step exists to fix.
- **Faire SSO expired / not signed in:** `faire orca` will return an auth error and `fetch-orca-tasks.py` will surface it via the `failed (exit ...)` message. Re-auth via `faire sso` (browser sign-in; CS sign-in may be required); if it still fails, fall back to `DEFAULT_ENV=staging faire auth` (or `faire auth --env staging`) and re-run.
- **Plan not found on remote sandbox:** `fetch-orca-tasks.py` exits 1 with the underlying CLI error. This usually means the Plan was never loaded — run `/spec-apply --orca` first to convert the handoff and load the Plan via `spec-to-plan`. If the user customized the Plan id, pass `--plan-id <id>` to `fetch-orca-tasks.py`.
- **Malformed `plan show` output:** `fetch-orca-tasks.py` exits 1 with the JSON decode error or the field-validation error. Stop the skill — the Orca-side schema has drifted and `compute-task-diff.py` cannot trust the input.
- **Non-Orca specs:** The entire reconciliation step is skipped at SKILL.md Step 1.5 before any of this runs. Samurai specs continue with their existing flow.
- **User rejects reconciliation:** The skill stops cleanly. `orca-tasks.json` and the rendered diff stay under `.local/spec-plan-update/` for manual inspection.
- **Tasks added via `orca task add` with custom IDs:** Orca-side task IDs that do not match the SDD `P{n}.{GROUP}.{m}` slug pattern are passed through verbatim. They surface as `orca_only` entries in the diff and, when reconciled into `tasks.md`, retain their non-standard IDs — local `tasks.md` IDs cease to be a strict superset of SDD format after that point. Manual cleanup may be required.
