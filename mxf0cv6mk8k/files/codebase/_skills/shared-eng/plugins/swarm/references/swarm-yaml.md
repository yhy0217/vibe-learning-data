# `swarm.yaml` schema

`swarm.yaml` in the swarm store holds the swarm's rules. `start-swarm` writes it; only the coordinator edits it, and only owners decide changes.

```yaml
swarm_id: brand-portal-slate # lowercase kebab-case; used in branch names; never changes
name: Move brand-portal off @faire/web/slate
repo: Faire/frontend # the target repo
goal: >- # one or two sentences every task serves
  Every brand-portal import of @faire/web/slate uses @faire/slate instead.
swarm_url: https://cursor.com/... # the swarm's Project (Cursor or Claude Code); in briefs, not PR bodies (see store-files.md)
owners: [jane-doe, sam-lee] # GitHub handles; any owner signs off and answers questions
model: standard # task workers' tier (standard | large) or a runtime model id
batch_size: 3 # 1–20 tasks in flight (running, in review or stuck), sized to review capacity
pilot_size: 1 # first N tasks run, and merge, before the swarm scales up; 3–5 when units vary
inventory: inventory.sh # prints the units still to do; empty output means done
scope_rule: >-
  Only change what directly blocks the goal. Report anything else for the cleanup task.
status: active # active | paused (no new starts) | done
correctness_review: true # workers' isolated review before the first push (bugs, problem fit, scope); owners revisit it after the pilots
blame_ignore: false # list merged mechanical PRs in the repo's .git-blame-ignore-revs; planning suggests true for most swarms
pr_policy:
  reviewers: [] # required: GitHub handles or team slugs, round-robin, one per PR; a team slug lets PR Bot pick an available member
  suggested_reviewers: true # after the `reviewers` reviewer approves, workers also request one reviewer the `suggest-reviewers` skill picks
  owner_reviews_first: true # owners sign off (mark ready) before others review; pilots always do
  fsr_reviews: false
  auto_merge: true # workers add the `auto-merge` label once a PR is ready to merge
  labels: [run-ci] # repo-specific labels from the repo's docs
templates:
  brief: templates/brief.md # the whole brief a task worker starts with
  body: templates/body.md # PR body
```

**Purely mechanical**, for `blame_ignore`, means no functional or runtime change: lint and detekt fixes, formatting, renames that nothing outside the code can see (not a serialized field, JSON or proto property, setting key, route, or a name bound by reflection or DI), baseline edits, build-config changes that only feed tooling (such as detekt `classpath_targets`), and test-only changes. A change to what production code does isn't.

Owners sign off on a PR by **marking it ready for review**: PRs open in an owner's identity, and GitHub doesn't let a PR's author approve it. The models behind each tier are in the runtime reference; planning always uses `large`. How and when workers request reviewers is in the `swarm-task-execution` skill.

## Labels

Every swarm PR gets `swarm` and `autopilot`; `fsr` when `fsr_reviews` is set, added only after an owner marks the PR ready; every label in `pr_policy.labels`; and `auto-merge` once the PR is ready to merge (on a stack, only its top layer). Workers never set `background`, `cursor` or type labels; PR Bot adds those. If a repo lacks a label, workers skip it and report it.
