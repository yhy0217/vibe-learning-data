# Swarm

Plugin for running an agent swarm in a Project. A swarm is one large, repetitive change, such as a migration, split into tasks. A coordinator starts a worker per task, and each worker owns one PR. The skills use runtime-neutral verbs; `references/runtime-cursor.md` and `references/runtime-claude.md` map them to each runtime's tools.

## Support

| Skill                  | Cursor Projects | Claude Code Projects                                                           |
| ---------------------- | --------------- | ------------------------------------------------------------------------------ |
| `start-swarm`          | Supported       | Not yet: needs a shared store and board.                                       |
| `swarm-coordinator`    | Supported       | Not yet: needs a shared store, worker events and a scheduled coordinator pass. |
| `swarm-task-planning`  | Supported       | Works in one thread, given the swarm files.                                    |
| `swarm-task-execution` | Supported       | Works in one thread; checks its PRs on every wake instead of subscribing.      |

Run full swarms on Cursor Projects until the Claude Code follow-ups land.

## Skills

| Skill                  | Runs in           | Does                                                                                                                                                     |
| ---------------------- | ----------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `start-swarm`          | the Project chat  | Interviews the owners, writes the swarm's store files, and starts the planning worker.                                                                   |
| `swarm-coordinator`    | the Project chat  | Each pass: rereads the store and board, starts ready tasks, flags stuck and quiet workers, keeps the self-check current.                                 |
| `swarm-task-planning`  | a planning worker | Writes the inventory script and drafts tasks, blockers and `plan.md` for the owners to review. Drafts only.                                              |
| `swarm-task-execution` | a task worker     | Owns one task's PR or stack: self-check, an isolated correctness review, draft PR with swarm labels, review comments, the `auto-merge` label once ready. |

## How a swarm runs

1. In a Project, run `/start-swarm` (it's manual-only, so it never starts a swarm on its own). `start-swarm` writes the swarm store (on Cursor, `swarm/` in the Project store).
2. A planning worker writes an inventory script that counts the work left, drafts the tasks and blockers, and writes `plan/plan.md`.
3. You review `plan.md`. The swarm starts only after you confirm it.
4. The coordinator runs the pilot tasks, then scales up to `batch_size` workers in parallel. The swarm is done when the inventory script prints nothing.

Every swarm PR opens as a draft with the `swarm` and `autopilot` labels. An owner reviews each draft and signs off by marking it ready (GitHub doesn't let the PR's author approve it); then the swarm's reviewers are asked. Workers add the `auto-merge` label only once a PR is ready to merge: marked ready, approved by a human, all required checks green and self-checked (full list in `skills/swarm-task-execution/references/pr-lifecycle.md`).

Most swarms can opt in to `blame_ignore`: the coordinator batches the merged squash SHAs of tasks their workers report as purely mechanical into a small PR to the repo's `.git-blame-ignore-revs`, so those PRs stay out of `git blame`.

## Store layout

```text
{{store}}          # on Cursor: /cursor/stores/<project-store-id>/swarm/
  swarm.yaml        # rules; schema in references/swarm-yaml.md
  self-check.md     # check commands every worker runs before each push
  tasks.json        # confirmed tasks (exists only after you confirm the plan)
  graph.json        # confirmed blockers (same)
  inventory.sh      # prints the units still to do; empty means done
  learnings.md      # lessons the coordinator distils
  coordinator-state.json  # plan-review, wake-up and blame-ignore state
  templates/brief.md
  templates/body.md
  plan/             # the planning worker's drafts and plan.md
```

## Rollout

Prerequisite: the `swarm` label exists in the target repo (added org-wide by PR Bot's label sync, frontend#99673).

- **Cursor:** a Cursor admin imports this repo as a team marketplace (Dashboard → Plugins & MCPs → Add Marketplace → Import from Repo) and sets this plugin to **Default Off**. Swarm owners opt in per person. Keep it Default Off: the skills start workers and open PRs in the owners' names.
- **Claude Code:** add the `faire-shared-eng` marketplace, then enable the plugin per Project in Project settings → Plugins, only in Projects that run swarm threads.

## Tests

```bash
python3 -m unittest discover -s tests   # swarm_check.py
```
