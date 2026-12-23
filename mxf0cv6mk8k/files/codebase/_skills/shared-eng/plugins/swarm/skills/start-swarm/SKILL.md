---
name: start-swarm
description: Sets up an agent swarm in a Cursor or Claude Code Project. Interviews the owners, writes the swarm store, and starts planning. Use when someone asks to start a swarm, or to run a large migration as many parallel agent PRs.
disable-model-invocation: true
metadata:
  product_area: AI_TOOLS
  id: 8087b162-44e9-44e4-a9aa-e949ce58561e
  version: 1
---

# Start a swarm

Run this as the Project's swarm coordinator, in the Project chat: the Project's root thread, which can write the board and start workers it can track. If you were started as a worker (you have a parent coordinator), don't set up the swarm: tell the owner to run `start-swarm` in the Project chat instead. A swarm can have several **owners**, usually the Project's collaborators; the person you're talking to is one. PRs open as drafts, usually in an owner's identity, and GitHub doesn't let a PR's author approve it, so an owner signs off on each PR by **marking it ready for review**.

Read `../../references/store-files.md`, `../../references/swarm-yaml.md` and only the runtime reference for where you run (`../../references/runtime-cursor.md` on Cursor Projects, `../../references/runtime-claude.md` on Claude Code Projects); this skill uses its verbs. Details for steps 1 and 2 are in [`references/setup-details.md`](references/setup-details.md).

## 0. Existing swarm

If `{{store}}swarm.yaml` exists, setup finished (it's written last): if `plan/plan.md` is missing and no planning worker is running, tell the owner and resume at step 5; otherwise continue with the `swarm-coordinator` skill. If other store files exist without it, an earlier setup stopped partway: reuse them and finish. One Project runs one swarm.

## 1. Interview

Read the target repo's `AGENTS.md` and `CONTRIBUTING.md` first, and ask only what you can't find. Go one item, or a small related group, at a time, with your recommended answer each (a structured question when your runtime has one); the owner can accept the remaining defaults at any point. You need:

- the target repo (typically one per swarm) and the goal, in one or two sentences;
- **how to measure the work**, so a script can count what's left (for example "detekt baseline entries under `catalogs/`"); planning turns it into the inventory script that defines done;
- any seed list or scope, and the owners' GitHub handles;
- **who reviews:** the reviewers group, as GitHub handles or team slugs for `pr_policy.reviewers` (a team slug lets PR Bot pick an available member). Each PR gets one of them, round-robin. By default (`pr_policy.suggested_reviewers: true`), once that reviewer approves, the worker also requests one reviewer the `suggest-reviewers` skill picks; the owner can turn that off. Offer a heads-up note for the owning teams;
- **review capacity:** how many swarm PRs can be in review at once, which becomes `batch_size`. Reviewers need time for them, or the swarm stalls.

Then confirm the defaults in `references/setup-details.md`, and tell the owner which labels every PR gets (the list in `swarm-yaml.md`).

## 2. Autopilot

Ask each owner whose identity opens PRs whether their personal autopilot settings auto-merge their PRs. Most don't. Those whose settings do exclude `swarm` PRs, as `references/setup-details.md` describes. Don't block the swarm on it.

## 3. Write the store

In `{{store}}`, write:

- `templates/brief.md` and `templates/body.md` from this skill's [`templates/`](templates/brief.md). `brief.md` is the whole brief a worker starts with; keep its Problem definition section intact, because review subagents receive exactly that.
- `self-check.md` from [`templates/self-check.md`](templates/self-check.md), with the fast, local commands the repo's `AGENTS.md` recommends before a push, plus a goal check such as `rg -q "<old import>" <path>; [ $? -eq 1 ]` (passes only when `rg` finds nothing; a bare `! rg` also passes when `rg` errors).
- `learnings.md`, with a one-line heading.
- `swarm.yaml` **last**, with `status: active`, `swarm_url` set to this Project and `inventory: inventory.sh`.

Show the owner `self-check.md` and ask what's missing.

## 4. Preview a brief

Render `templates/brief.md` for one plausible unit and show the owner. Fix the template from their feedback.

## 5. Start planning

Start a worker that follows the `swarm-task-planning` skill in `full` mode, on the `large` model tier (on Cursor, `claude-opus-5-5-medium`) whatever `swarm.yaml`'s `model` says. Its brief names the store path, the mode, the target repo (to use a fresh checkout of its default branch), and the owners' measure of the work and seed list, verbatim. Tell the owner you'll send `plan/plan.md` to review; nothing else starts until an owner confirms it. Then continue with the `swarm-coordinator` skill.
