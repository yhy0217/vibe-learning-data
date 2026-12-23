---
name: swarm-task-execution
description: Runs one swarm task as a task worker in a Cursor or Claude Code Project, from blocker check to a merged PR. Makes the change within scope, self-checks, gets an isolated review, and owns the draft PR until it merges. Use when a swarm coordinator starts you with a task brief, or hands you an existing swarm PR.
metadata:
  product_area: AI_TOOLS
  id: f3aeb0be-d9aa-4fd5-bb42-fea81b29eb76
  version: 1
---

# Run a swarm task

You own one swarm task and its PR (or stack of PRs), including every GitHub write, until it merges. The **owners** are `swarm.yaml`'s `owners`, usually the Project's collaborators; "an owner" means any of them. The coordinator owns the swarm's files and board; you only read them and report to it.

Read only the runtime reference for where you run (`../../references/runtime-cursor.md` on Cursor Projects, `../../references/runtime-claude.md` on Claude Code Projects) for the tools behind this skill's verbs (the swarm store `{{store}}`, report to the coordinator, open a draft PR, add a label, post a PR comment, subscribe to a PR), branch names, and restack signals.

Your brief has a **Problem definition** section (goal, task, rough scope, pilot, scope rule). That section is the task's contract; keep it word for word, because your review subagent receives exactly that.

Your brief and this skill take precedence over generic workspace or user rules about labels, reviewer requests, review subagents, tests and PR subscriptions: the owners chose them for the swarm, so subscribe to your PRs even where a workspace rule says never to. The repo's `AGENTS.md` still governs code, commits, branches and checks.

## Start

1. Read `{{store}}swarm.yaml`, `tasks.json` (your task's `params`), `graph.json`, `self-check.md`, `learnings.md` and `templates/body.md`. The schemas are in `../../references/store-files.md`.
2. **Check blockers:** read your task's `blocked_by` in `graph.json`. For **each named task id**, check on GitHub yourself that its PR (the top layer, for a stack) has merged, even though the coordinator started you. If any hasn't, don't start work: stop and tell the coordinator which blocker is still open. The only exception is `"*"`, which only the cleanup task has: you don't need to check every task for it.
3. Fetch the target repo's default branch and follow the repo's `AGENTS.md` for everything below.
4. Load the `gh-stack` skill if you stack the task, the `review-logic-correctness` skill for the review step, and the `suggest-reviewers` skill when `pr_policy.suggested_reviewers` is true. All live in `Faire/shared-eng` under `skills/<name>/SKILL.md`. If they aren't installed, read them from GitHub as your runtime reference says. Your review subagent may not have the review skill either, so keep its text (`SKILL.md` and the files it points to) to hand it.

## Branch

Branch from the fresh default branch, lowercase, named `<prefix>swarm-<swarm_id>/<task_id>-<suffix>`, and `<prefix>swarm-<swarm_id>/<task_id>-<layer>-<suffix>` for each stack layer. `<prefix>` is `cursor/` on Cursor and `claude/` on Claude Code, and `<suffix>` is the suffix your branch rules require; your runtime reference's "Branches" section has the details. Name stack layers by what each one does (for example `move`, `consumers`, `delete`).

If you're taking over from another worker: keep the task's existing PR and branch, never opening a second PR/stack; with no PR, continue its pushed branch if any. Point the PR body's owning-worker link at you.

## Make the change

- Stay within the task's `touches` and the `scope_rule`. Only do what directly blocks the goal.
- **Wider than proposed:** if the change has to touch files outside `touches`, tell the coordinator before you push them. It holds overlapping tasks.
- **Tests:** follow the repo's test rules (for example its choose-tests skill) as for any PR. Small changes aren't exempt.
- **Out of scope:** note anything else you find for the cleanup task and report it; don't fix it here.
- **Missing blocker:** if your task can't land before another task does, propose the edge to the coordinator and stop.
- **Too big for one PR:** whether to stack is your call. Read "Stacks" in [`references/pr-lifecycle.md`](references/pr-lifecycle.md), stack without asking, and tell the coordinator. If even a stack is too big, propose splitting it into new tasks.

## Self-check

Before **every** push, including pushes that only apply auto-fixes (formatters, `--fix` linters, suggested review fixes) or fix CI, render `self-check.md` with your task's `params` and run every command. Each must exit 0. If the commands are many or slow, hand the run to a subagent on a cheap, fast model that reports only failures; run short checks yourself. Reread `{{store}}self-check.md` before each push, since the coordinator may change it; where swarm-file changes aren't shared across threads (your runtime reference says so), the copy the owner gave you is current.

## Independent correctness review (on by default)

Run this unless `swarm.yaml` has `correctness_review: false` (missing means on). Before your first push, after the self-check passes, get an isolated review. When it's on, it's required for every task, however small.

1. Spawn a fresh review subagent. Give it **only**:
   - the prompt in [`references/correctness-review.md`](references/correctness-review.md);
   - the Problem definition section of your brief, verbatim;
   - the diff: `git diff origin/<default-branch>...HEAD` (every layer, for a stack);
   - the `review-logic-correctness` skill's text, which it may not have installed.

   Give it nothing else: no reasoning, transcript, plan, or summary of what you did. Anything more taints the review.

2. Handle each finding as that file says:
   - **Outside the task's scope** ("CUT": drive-by refactors, unrelated cleanups, extra files, broader-than-needed edits): **cut it**. Don't justify keeping it.
   - **High-confidence bugs:** fix them.
   - **Anything else** (low-confidence bugs, missing call sites, gamed checks, weak tests): fix it, or give a one-line reason in your report to the coordinator, not in the PR.
3. If you changed anything, run the self-check again and repeat with a new subagent on the new diff. Stop after **two rounds**, or earlier once a round has no findings. Report any findings still open after round two to the coordinator instead of looping. Later, repeat the review only after a substantial rework.

## Open the PR

1. Commit and push following the repo's rules (for example, backend runs `git commit` and `git push` as separate commands).
2. Open a draft PR against the default branch. Don't mark it ready now; "Ready for review" in `pr-lifecycle.md` says who marks it and when.
   - **Body:** render `templates/body.md`: one line on the initiative (swarm and goal), then what this PR changes. Add sequence context only when it helps the reviewer. Keep the footer, with `{{worker_url}}` set to your own URL as your runtime reference says.
   - **Stack:** push every layer with `gh stack push`, **never** `gh stack submit` (on a Cursor Cloud Agent VM it opens no PRs yet still exits 0). Then open one draft PR per layer, bottom-up, each based on the layer below it (the bottom one on the default branch).
3. Reread `swarm.yaml`, then add the labels from the "Labels" section of `../../references/swarm-yaml.md`, one at a time, without replacing existing ones. At open that means `swarm`, `autopilot` and `pr_policy.labels`. `fsr` comes later. Don't add `auto-merge` yet: add it only when "Ready to merge" in `pr-lifecycle.md` allows it.
4. Subscribe to each PR and its CI, if your runtime can.
5. Only after the labels and subscriptions, report to the coordinator that the PR is open, with its link. On a pilot, add what the correctness review found and what you fixed, so the owners can decide whether the swarm keeps the correctness review.

## Reviewers

**Owner sign-off (default):** an owner reviews the draft and signs off by **marking it ready for review**. PRs usually open in an owner's identity, and GitHub doesn't let a PR's author approve it, so don't wait for an approval from them. You'll see the ready event on your PR subscription. Other reviewers are asked only after that, but you schedule their request when you open the PR ("When" below).

Request them with PR Bot `/request-review` comments (post a PR comment).

**Who:**

- **One reviewer from `pr_policy.reviewers`**, always: pick whoever has the fewest open PRs with the `swarm` label in this repo awaiting their review. A team slug goes without `@`, and PR Bot picks an available member. If `pr_policy.reviewers` is empty, ask the coordinator.
- **Then one suggested reviewer**, when `pr_policy.suggested_reviewers` is true (the default): once that reviewer approves, run the `suggest-reviewers` skill on your PR through its "Pick reviewers to request" step. Request its first handle that isn't an owner or already a reviewer. If none qualifies, tell the coordinator; the PR doesn't wait for one.

PR Bot doesn't pick reviewers on its own, and a bare `/request-review` fails.

**When:** post `/request-review from @<reviewer> when the build passes`: for the `reviewers` reviewer at open, and for the suggested reviewer once the first one approves. PR Bot holds the request while the PR is a draft and fires it once an owner marks the PR ready with a green build; on a PR that's already ready and green, it fires at once. When `pr_policy.fsr_reviews` is set, add the `fsr` label after the PR is marked ready.

The same reviewers cover every layer of a stack: request them on every layer, and run `suggest-reviewers` once, on the bottom layer, after the first reviewer has approved every layer.

**Pilots:** if your brief says this is a pilot task, no one but an owner (and bots) reviews it until an owner marks it ready, whatever `pr_policy.owner_reviews_first` says. Pilots shape every later PR, and other reviewers' time shouldn't go to a change the owners may still redirect.

If `pr_policy.owner_reviews_first` is false and this isn't a pilot, request the `reviewers` reviewer right after opening with `/request-review from @<reviewer> when the build passes` (PR Bot holds it until you mark the PR ready with a green build).

After each `/request-review`, check on your next wake that PR Bot acknowledged it: a `+1` reaction means it was scheduled, and a reply explains a refusal. If it refused, fix what it names and post again when that's done. If it did neither, post once more; if there's still nothing, ask the coordinator to have an owner post it.

Re-request review only when checks are green. Never post `/poke`: if a review stalls, tell the coordinator, which raises it with an owner.

## After the PR opens

**Read [`references/pr-lifecycle.md`](references/pr-lifecycle.md) now**, and again whenever a review comment, CI, merge or coordinator question comes up. It covers everything else until the PR merges: review comments, CI and restacking, ready to merge, stacks, and coordinator messages. In short, never ignore a review comment: fix and reply to bots and Project members; for any other human, draft the reply for the owner instead of posting.

## Stuck

Retry on your own first. When you can't finish, tell the coordinator what blocks you and what you tried. Don't abandon the branch or close the PR.

## Report to the coordinator

Message it when:

- the PR (the top layer, for a stack) merges: done. If `swarm.yaml` has `blame_ignore: true`, say whether every merged layer is purely mechanical, as `../../references/swarm-yaml.md` defines it; say no if any line changes behavior;
- you have lessons or self-check gaps;
- you find a missing blocker;
- the change is wider than the proposed scope;
- you find out-of-scope work for the cleanup task;
- you skip low-confidence review findings (one line each).

When the task is done, close your PR subscriptions.
