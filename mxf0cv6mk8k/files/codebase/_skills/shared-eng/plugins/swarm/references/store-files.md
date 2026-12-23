# Swarm store files

All paths are under the swarm store, `{{store}}` (on Cursor, the Project store's `swarm/` folder; see the runtime reference). The coordinator writes everything here except `plan/`, which only the planning worker writes; the coordinator reads it.

| File                                      | What it is                                                                                                                                                                                                                                                                                                                                 |
| ----------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `swarm.yaml`                              | The rules. Schema in `swarm-yaml.md`.                                                                                                                                                                                                                                                                                                      |
| `tasks.json`, `graph.json`                | Confirmed tasks and blockers. They exist only after an owner confirms the plan; their presence is the gate.                                                                                                                                                                                                                                |
| `inventory.sh`                            | Prints one remaining unit per line, run from the target repo's root, and nothing once the goal holds. The swarm's scope and definition of done. Run it as `sh inventory.sh`: the store may not allow the executable bit. Write it for POSIX `sh`, and treat `rg`'s exit code 1 (no matches) as success, since that's what done looks like. |
| `self-check.md`                           | Commands every worker runs before each push; each must exit 0. Fast, local checks from the target repo's `AGENTS.md`; CI covers the rest.                                                                                                                                                                                                  |
| `learnings.md`                            | Short lessons the coordinator distils from reviews, CI and worker reports.                                                                                                                                                                                                                                                                 |
| `templates/brief.md`, `templates/body.md` | The whole brief a task worker starts with, and the PR body.                                                                                                                                                                                                                                                                                |
| `coordinator-state.json`                  | The coordinator's own state (below).                                                                                                                                                                                                                                                                                                       |
| `plan/`                                   | Planning drafts: `tasks.draft.json`, `graph.draft.json`, `inventory.sh`, `plan.md`.                                                                                                                                                                                                                                                        |

Check `tasks.json` and `graph.json` with [`../scripts/swarm_check.py`](../scripts/swarm_check.py) (`validate`, `blockers <task>`, `ready`), not by eye.

## `tasks.json` and `graph.json`

```json
{
  "tasks": [
    {
      "id": "badge",
      "summary": "Move Badge imports to @faire/slate",
      "params": { "component": "Badge" },
      "touches": ["packages/brand-portal/src/badges/**"]
    },
    {
      "id": "cleanup",
      "summary": "Out-of-scope finds",
      "params": {},
      "touches": []
    }
  ]
}
```

```json
{
  "tasks": { "badge": { "blocked_by": [] }, "cleanup": { "blocked_by": ["*"] } }
}
```

- Tasks are in start order; the first `pilot_size` are the pilots.
- `id`: stable lowercase kebab-case, never reused. `params` fill the templates. `touches` is the rough scope used for the file-overlap hold.
- Every task appears in both files. No cycles. `"*"` (every other task) is only for `cleanup`.

## Templates

`brief.md`, `body.md` and `self-check.md` are rendered per task, and the coordinator may edit them as it learns. Placeholders: the task's `params` (a list renders space-separated, so it reads as command arguments); `{{task_id}}`, `{{summary}}`, `{{touches}}` (comma-separated); `{{pilot}}` (`yes` or `no`); any top-level `swarm.yaml` field; `{{store}}`; `{{labels}}`, the labels this task's PRs get at open (comma-separated, from the "Labels" section of `swarm-yaml.md`); and, in `body.md`, `{{worker_url}}`, the URL of the worker that owns the PR, which the worker fills in. PR bodies link the owning worker rather than `swarm_url`, because PR bots send their requests to the agent a PR links. A self-check line with an unfilled placeholder is skipped for that task.

## `coordinator-state.json`

```json
{
  "plan_review": "asked",
  "wakeup_minutes": 15,
  "board_keys": { "badge": "FU-3" }
}
```

`plan_review` is `none`, `asked` or `confirmed`; `wakeup_minutes` is 5, 15, 30 or 60. Missing means `none` and 5. `board_keys` maps each task id to its board task's key, so a restarted coordinator finds them. With `blame_ignore: true`, `blame_ignore_pending` and `blame_ignore_open` hold merged squash SHAs waiting for, or in, a blame-ignore batch PR, and `blame_ignore_paused` is true after a batch closed unmerged until an owner decides (see the coordinator's `events.md`); missing means none and false.

## The board

One board task per swarm task (on Cursor, the Project's tracked tasks): status (`not_started`, `running`, `in_review`, `stuck`, `merged` or `closed`, the values `swarm_check.py ready` takes), the PR or PRs, and the current worker. Only the coordinator writes it.
