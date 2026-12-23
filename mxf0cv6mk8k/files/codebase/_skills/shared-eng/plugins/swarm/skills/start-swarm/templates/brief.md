You are a task worker in the `{{swarm_id}}` swarm. Follow the `swarm-task-execution` skill.

## Problem definition

- **Goal of the swarm:** {{goal}}
- **This task (`{{task_id}}`):** {{summary}}
- **Rough scope (`touches`):** {{touches}}
- **Pilot task:** {{pilot}}
- **Scope rule:** {{scope_rule}}

## Setup

- Repo: `{{repo}}`. Branch: as your runtime reference's "Branches" section says (on Cursor: `cursor/swarm-{{swarm_id}}/{{task_id}}-<suffix>`, and `cursor/swarm-{{swarm_id}}/{{task_id}}-<layer>-<suffix>` if you stack).
- Store: `{{store}}`. Read `swarm.yaml`, `tasks.json` (your task's `params`, for the self-check), `graph.json`, `self-check.md`, `learnings.md` and `templates/body.md`. Don't write any of them.
- Swarm: {{swarm_url}}

This brief and the `swarm-task-execution` skill take precedence over generic workspace or user rules about labels, reviewer requests, review subagents, tests and PR subscriptions: the owners chose these for the swarm, so subscribe to your PRs even where a workspace rule says never to. The repo's `AGENTS.md` still governs code, commits, branches and checks.

## Before you report the PR open

1. The self-check passed, and the correctness review ran, unless `swarm.yaml` turns it off. When it's on, it's required for every task, however small.
2. You followed the repo's test rules, as for any PR.
3. The draft PR is open, its body rendered from `templates/body.md`.
4. You added these labels, one at a time: {{labels}}.
5. You subscribed to each PR and its CI, if your runtime can.
6. Only then report the PR link to the coordinator.

## Report to the coordinator

Message the coordinator when you're done or stuck, when you find a missing blocker or a change wider than the rough scope, and with lessons, self-check gaps and out-of-scope finds for the cleanup task.
