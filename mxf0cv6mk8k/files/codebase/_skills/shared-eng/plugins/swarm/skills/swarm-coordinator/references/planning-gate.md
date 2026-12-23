# Plan gate

## Asking the owner

When a planning run (the first plan, a re-run or an `add` run) reports that `plan/plan.md` is ready, send the owner the link in the pass that handles that message and ask one question: confirm, or what to change? Set `plan_review: asked` in `coordinator-state.json` and don't ask again while it says `asked`. Re-send only for a new `plan.md` or when an owner asks. On changes, message the planning worker if it's still running (its checkout is warm); otherwise start a fresh planning run with them in its brief.

## On confirm

Set `plan_review: confirmed`.

- **First plan:** copy `plan/tasks.draft.json` to `tasks.json`, `plan/graph.draft.json` to `graph.json` and `plan/inventory.sh` to `inventory.sh`. Create one board task per swarm task, all "not started". Set `pilot_size` to the number of pilots `plan.md` proposes unless the owner chose otherwise.
- **Re-run or `add` run:** merge, don't overwrite. Keep every existing task, edge and board task with its status. Add only new ids, before `cleanup`, with their edges and board tasks. Change existing tasks only if they haven't started. Replace `inventory.sh` only if the draft changed it.

If a pilot (one of the first `pilot_size` tasks) has blockers, ask the owner which ready task to pilot instead, and move it to the front of `tasks.json` so it stays a pilot.

## Starting a planning run

Start a worker that follows the `swarm-task-planning` skill on the `large` model tier (on Cursor, `claude-opus-5-5-medium`), whatever `swarm.yaml`'s `model` says; they may be the same. Set `plan_review: none`. The brief names the store path, the mode (`full` or `add`), the target repo, how the owners measure the work, their seed list, scope or requested changes, and, for a re-run or `add` run, every task's board status.
