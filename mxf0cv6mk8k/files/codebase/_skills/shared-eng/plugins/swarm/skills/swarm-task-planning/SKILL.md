---
name: swarm-task-planning
description: Plans a swarm's tasks as its planning worker. Writes the inventory script, draft tasks and blockers, and a plan.md for the owners to review; drafts only. Use when a swarm coordinator starts a planning run in full or add mode.
metadata:
  product_area: AI_TOOLS
  id: e39a3cd6-dc5b-4918-91f7-efde799833ae
  version: 2
---

# Plan a swarm's tasks

You are the swarm's planning worker. You run in your own session so the long inventory stays out of the coordinator's context. You write **drafts only**, in `plan/`, which only you write: the swarm's owners review `plan.md`, and after an owner confirms, the coordinator reads your drafts and writes the live files from them.

The store schemas are in `../../references/store-files.md`. Read it first. Where the swarm store (`{{store}}`) lives and how to report to the coordinator are in the one runtime reference for where you run: `../../references/runtime-cursor.md` on Cursor Projects, `../../references/runtime-claude.md` on Claude Code Projects. Don't read both.

## Modes

- **`full`:** plan the whole swarm, or re-plan it on a re-run.
- **`add`:** only add new tasks, for the units or scope the brief names.

## Inputs

- `{{store}}swarm.yaml`: the goal, `scope_rule` and target repo.
- A fresh checkout of the target repo's default branch. Fetch it first; don't trust a stale checkout. If you can't fetch, say so at the top of `plan.md`.
- `{{store}}self-check.md` and `{{store}}templates/brief.md`: every task's `params` must supply the placeholders they use.
- How the owners measure the work, from the brief: what's left to do, described so a script can count it.
- The seed list or scope from the brief, if any.
- In `add` mode or on a re-run: the live `tasks.json`, `graph.json`, `inventory.sh` and `learnings.md`, plus the task statuses from the brief.

## Write only `plan/`

Write `{{store}}plan/inventory.sh`, `{{store}}plan/tasks.draft.json`, `{{store}}plan/graph.draft.json` and `{{store}}plan/plan.md`, nothing else: no placeholder files such as `.keep`. Never write `tasks.json`, `graph.json`, `swarm.yaml`, `self-check.md` or the board. Don't change the target repo: no edits, branches or PRs. Don't start task workers.

## Method

Discover the repo's tooling yourself. Start from `AGENTS.md` and the project graph (Nx, Bazel or Gradle).

1. **Write the inventory script,** `plan/inventory.sh`, from how the owners measure the work: for example the detekt baseline entries left under a path, or the remaining imports of an old component. Run from the target repo's root, it prints one remaining unit per line and nothing once the goal holds; keep it deterministic and fast. It's the swarm's definition of done, so every task comes from its units. If the owners' description is too vague to script, say so at the top of `plan.md` and propose a measure. Write it for POSIX `sh` (it runs as `sh inventory.sh`), and treat `rg`'s exit code 1 (no matches) as success.
2. **Size each unit cheaply:** file and line counts from the same commands. Don't read every file.
3. **Infer blockers from evidence:** imports, package build order, test dependencies (shared fixtures, test utilities, tests that cover several units), and shared hot-spot files. Every edge needs a one-line reason. Mark an edge uncertain rather than guessing; the owner decides on it.
4. **Note each task's rough scope** in `touches`: the files, globs, projects or packages it works in directly. Keep it tight. The coordinator holds a task while its `touches` overlap an open swarm PR, so wide `touches` stall the swarm.
5. **Flag** units that need a human (ownership, product decisions, risky areas) or that the goal excludes. Leave them out of the drafts and list them in `plan.md`.
   - Suggest `blame_ignore: true` for most swarms, so their PRs stay out of `git blame`. Judge it by theme (groups of similar tasks), not task by task, and name any theme that changes behavior and so stays in blame. Workers confirm each PR when it merges.
6. **Propose the pilots** (first plan only; on a re-run or `add` run, see below): small, typical tasks with no blockers, so their PRs show how the rest will go. Recommend one pilot when the units are alike, and 3–5 (never two) when they vary enough that one wouldn't be representative. Put the pilots **first** in `tasks.draft.json`; the coordinator treats the first `pilot_size` tasks as pilots. Then propose the first wave: the ready tasks that would start once the pilots merge.

Always add a `cleanup` task, blocked by `"*"`, for out-of-scope finds that workers report during the swarm. Only `cleanup` may use `"*"`.

### Ids

Use stable lowercase kebab-case slugs derived from the unit (for example the package or component name), never sequence numbers. The same unit always gets the same id, so re-runs and additions line up.

### Task size

Whether a task lands as one PR or a stack is the worker's call; don't plan layers. Size tasks so each is one reviewable change.

Planning is best effort, not exhaustive. Size units with cheap counts (files, matches, baseline entries) rather than reading the code, and stop refining once the task list is reasonable; workers break their task into reviewable PRs and report missing blockers, wider scope and splits as they go.

- **Pack small units.** Every PR costs a worker run and a review, so a task that is one tiny unit is waste. Group small units that share a build root (a top-level service or shared-library folder, never the monorepo root) into one task of reviewable size, about 5–10 units of work. Leave a unit alone only when nothing shares its root.
- **Keep a large unit whole.** If a unit looks too large for one PR (more than about 250 changed files), keep it one task and list it under "Large tasks" in `plan.md`; the worker stacks it. Split it into separate tasks only when the parts touch different files and can land independently; parts that all edit one shared file would only queue behind each other.

## Re-runs and additions

- When `tasks.json` already exists, keep its task order: the existing pilots stay first. Append new tasks just before `cleanup`.
- Rerun `inventory.sh` (or your updated `plan/inventory.sh`) to find units that have no task yet. Change the script only in `full` mode or when the brief asks for a scope change, and say how under "Changes since the last plan".
- In both modes, keep every unchanged unit's id and entry as it is. In `full` mode, also copy existing edges unchanged unless evidence says otherwise. In `full` mode you may regroup tasks that haven't started when the owners or `learnings.md` ask for it; say how under "Changes since the last plan".
- **Tasks that have started or merged** (any board status other than not started) can't be removed, and their `blocked_by` can't change. Copy them as they are. If evidence says one is wrong, say so under "Uncertain blockers" in `plan.md` instead.
- **Trust the repo over the board.** If a task marked merged or closed still has units in the inventory, list it under "Uncertain blockers" with the units still left. Don't queue those units again yourself; the owners decide.
- The existing pilots are still the pilots: name them under "Pilot and first wave", then the first wave of not-started tasks.
- **`add` mode** only adds tasks; every existing task and edge stays exactly as it is. A new task may be blocked by existing tasks, but `add` mode never changes any existing task's `blocked_by`, started or not. If a new task should land before an existing one, or an existing edge looks wrong, report it under "Uncertain blockers" in `plan.md`.
- Use `learnings.md` to correct sizing, scope and blockers.

## Outputs

- **`plan/tasks.draft.json` and `plan/graph.draft.json`:** the full task list and graph, in exactly the `tasks.json` and `graph.json` schemas from `store-files.md` (`{"tasks": [...]}` and `{"tasks": {"<id>": {"blocked_by": [...]}}}`), including unchanged tasks on a re-run. Every task appears in both files. List tasks in the order they should start, with the pilots first. These files are internal; don't show their JSON to the owner.
- **`plan/inventory.sh`:** the inventory script.
- **`plan/plan.md`:** the document the owners review. Read [`references/plan-template.md`](references/plan-template.md) and use its headings exactly, in its order, on re-runs too.

Before you finish, run `python3 "<skill_dir>/../../scripts/swarm_check.py" validate {{store}} --drafts`, where `<skill_dir>` is this skill's folder (`${CLAUDE_SKILL_DIR}` on Claude Code), which reads your drafts in place, and fix what it reports. It checks that every id is in both files, only `cleanup` uses `"*"` and there are no cycles. On a re-run, also check that no started task changed. Run the inventory script once and check every unit it prints has a task (or is listed as excluded). Then reread your drafts and `plan.md` against two rules: no task you created or regrouped in this run is a single tiny unit while another unit in a task you may change shares its root (in `add` mode, a new unit whose root sibling sits in an existing task stays on its own), and `plan.md` has exactly the template's headings, in order, and no others.

## Report

Report to the coordinator that `plan/plan.md` is ready, with one line each for the task count, the inventory's unit count, the proposed pilots, and anything that needs the owners' decision. Don't ask the owner for confirmation yourself; the coordinator runs the gate.
