# `plan.md` template

`plan/plan.md` is the one document the swarm's owners review before any task starts. Write it for a person: plain sentences and short tables, no JSON. Task lists can be long, so lead with summaries and put full lists in `<details>` blocks. Keep every section; write "None." when one is empty.

```markdown
# Plan: <swarm name>

<One or two sentences: the goal, the target repo, and the size of the swarm (N tasks; the inventory reports M units).>

## Changes since the last plan

<Re-runs only: tasks added, removed, re-scoped or re-blocked, and why. Otherwise "First plan.">

## Tasks

<How the tasks were derived from the inventory: one task per what (package, component, baseline file), how units were grouped, and the task count. Then the shape of the work at a glance: counts by area or size, the blocker chains, and anything unusual. The owners review this summary; the full list is for spot checks.>

<details>
<summary>All N tasks</summary>

| Task      | What it changes                                        | Rough scope                               | Blocked by                                           |
| --------- | ------------------------------------------------------ | ----------------------------------------- | ---------------------------------------------------- |
| `button`  | Moves Button imports in brand-portal to `@faire/slate` | `packages/brand-portal/src/components/**` | `icons`: Button renders Icon from the migrated icons |
| `cleanup` | Out-of-scope finds reported during the swarm           | decided later                             | every other task                                     |

</details>

## Large tasks

<Tasks likely too large for one PR, which the worker may land as a stack, and why. Otherwise "None.">

## Suggested settings

<Usually "None." Suggest `blame_ignore: true` for most swarms, and name any theme of tasks that changes behavior and so stays in blame.>

## Pilot and first wave

- **Pilots** (`pilot_size`: N): `<task-id>`, … (first in the task list). <Why they're good pilots: small, typical, unblocked; why one is enough or why 3–5 are needed.>
- **First wave** after the pilots merge: `<task-id>`, `<task-id>`, … (up to `batch_size`).

## Excluded and human-gated units

| Unit | Why |
| ---- | --- |

## Uncertain blockers

<Edges you're unsure of, and edges on started tasks that look wrong. Say what evidence would settle each.>

## How the work is measured

<What `inventory.sh` counts and how, its current output size, and the commands used to size units.>
```
