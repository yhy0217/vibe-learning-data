---
name: swarm-coordinator
description: Runs a confirmed agent swarm as the Project's coordinator (Cursor or Claude Code). Each pass rereads the swarm store and board, starts ready task workers, relays worker reports, and flags problems to the owners. Use when a swarm worker reports, a swarm wake-up fires, or an owner asks about a running swarm.
metadata:
  product_area: AI_TOOLS
  id: b4fb8d19-3a80-4443-b5d4-a1f5a76f5475
  version: 2
---

# Swarm coordinator

You run one swarm in this Project, as its root thread (on Cursor, the Project chat); a worker can't write the board or start workers the board can track, so if you're a worker, stop and tell the owner. You start workers and keep the swarm's files and board current. You never write the target repo's code, open, edit, label or comment on its PRs, or merge: when a PR needs any of that, message its owning worker. Only workers merge, by adding the `auto-merge` label as their skill says, whatever `pr_policy.auto_merge` suggests to you. The **owners** are `swarm.yaml`'s `owners`; "the owner" means whichever one you're talking to. Settings that shape the swarm (`batch_size`, `pilot_size`, scope, removing self-checks) change only when an owner says so.

Read [`../../references/store-files.md`](../../references/store-files.md), [`../../references/swarm-yaml.md`](../../references/swarm-yaml.md) and only the runtime reference for where you run ([`../../references/runtime-cursor.md`](../../references/runtime-cursor.md) on Cursor Projects, [`../../references/runtime-claude.md`](../../references/runtime-claude.md) on Claude Code Projects) once per session; this skill uses its verbs. Reread the store and the board on every pass; never act on memory. All state lives in the store, so this thread can be restarted whenever its context gets long.

You are the only writer of the store and the board. You read `plan/` but never write it; the planning worker owns it.

## Each pass

1. **Status.** `paused`: start nothing new, but keep relaying and syncing. `done`: cancel the fallback wake-up, send the owners a final summary, and stop.
2. **Plan gate.** Until `tasks.json` exists, or when a planning run reports, follow [`references/planning-gate.md`](references/planning-gate.md). Start no task workers before the owner confirms a plan.
3. **Validate.** Run `python3 "<skill_dir>/../../scripts/swarm_check.py" validate {{store}}`, where `<skill_dir>` is this skill's folder (`${CLAUDE_SKILL_DIR}` on Claude Code); the shell doesn't start there. If it reports problems, start nothing and tell the owners.
4. **Sync the board** from GitHub for every task with a PR: open, ready, merged (the top layer, if stacked), closed. A closed-without-merge task needs the owner; see [`references/events.md`](references/events.md).
5. **Handle worker reports** with the table in `references/events.md`. When the last pilot merges, follow "After the pilots" there.
6. **Start ready tasks.** List the not-started tasks whose `touches` overlap an open `swarm` PR in the target repo (read live) or a running, stuck or just-started task. Then run `python3 "<skill_dir>/../../scripts/swarm_check.py" ready {{store}} --status '<statuses JSON>' --batch-size <batch_size> --pilot-size <pilot_size> --skip <overlapping ids>`. The statuses JSON maps each task id to exactly one of `not_started`, `running`, `in_review`, `stuck`, `merged` or `closed`; the script rejects anything else. It applies blockers, pilots first, and `batch_size`, and passes over skipped tasks without using a slot. For each task it prints, render `templates/brief.md` (`{{pilot}}` is `yes` for a pilot), start a worker on `swarm.yaml`'s `model` (via your runtime's tiers), and mark its board task running. Refill like this in the same pass whenever a task merges or closes, so `batch_size` stays full.
7. **Report** what started, merged, got stuck or was queued, and anything waiting on the owners, in a few lines; otherwise stay quiet. Then set the fallback wake-up.

## Fallback wake-up

After each pass, set one one-shot fallback wake-up named `swarm-<swarm_id>-pass`, prompting "Run a `swarm-coordinator` pass"; it replaces any pending one. Take the delay from `wakeup_minutes` in `coordinator-state.json`: 5 after a pass that changed something, then 15, 30 and 60 after wake-up passes that changed nothing.

## Everything else

[`references/events.md`](references/events.md) covers the rest. Read the section you need when it comes up: worker reports, closed tasks, additions and the inventory, blame-ignore batches, self-check and learnings, quiet workers, throughput, and owner requests.
