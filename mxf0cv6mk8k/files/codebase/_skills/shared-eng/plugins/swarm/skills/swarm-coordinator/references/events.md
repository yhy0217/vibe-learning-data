# Coordinator events

Read the section you need when it comes up.

## Worker reports

| Report                   | Do                                                                                                                             |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------ |
| Done                     | Confirm on GitHub that the PR (the top layer, if stacked) merged, mark it merged, and refill. See "Blame-ignore batches".      |
| PR open                  | Mark the board task in review and link the PR. For a pilot, keep its review findings for "After the pilots".                   |
| Stuck                    | Mark it stuck and pass the message and PR link to the owners. Don't relaunch.                                                  |
| Missing blocker          | If the blocked task hasn't started, add the edge and revalidate. Otherwise tell the owner; started tasks are never re-blocked. |
| Wider than `touches`     | Widen `touches`, then recheck overlap for tasks not yet started.                                                               |
| Out-of-scope find        | Append it to the cleanup task's `summary`.                                                                                     |
| Stacked the task         | Note the layers' PRs on the board. A stack is still one `batch_size` slot.                                                     |
| Proposed split           | Treat the new tasks as an addition (below).                                                                                    |
| Lesson or self-check gap | See "Self-check and learnings".                                                                                                |

## Closed without merging

Mark the task closed. Tasks that name it in `blocked_by` stay blocked; ask the owner whether to reopen it, drop the edge, drop the dependents, or drop the closed task. For the cleanup task's `"*"`, a closed task counts as resolved. If a pilot is stuck or closed, ask the owner whether to wait or pilot another ready task, and move that task to the front of `tasks.json`. A stuck pilot still holds its slot.

## After the pilots

Once every pilot has merged, if `correctness_review` is on, summarize what the pilots' correctness reviews found and what the workers fixed. Recommend keeping it if it caught a real bug or problem-fit gap; recommend dropping it only if it found nothing that mattered and the self-check proves each task correct, behavior included. A lint rule passing proves the rule, not that behavior is unchanged, so a refactor that must not change behavior keeps it on. Ask the owners in one question, set `correctness_review` from the answer, and note the decision in `learnings.md`. Don't hold new tasks for the answer; until an owner answers, the review stays on.

## Additions and the inventory

The inventory script is the swarm's scope. Run it from the target repo's root after the pilots merge, whenever fewer than `batch_size` unstarted tasks remain, and before setting `status: done`.

- Units it reports that have no task yet, or a split of an existing task: queue them in `tasks.json` and `graph.json` without the gate, and tell the owner.
- Anything it doesn't report is a scope change: ask the owner, and if they want it, start an `add` planning run and use the plan gate.
- The swarm is done only when the inventory prints nothing and every task is merged or closed, or an owner ends it early; see "Finishing".

After any addition, check open work for new overlaps and blockers, and message affected workers, unless human reviewers are already on that PR.

## Blame-ignore batches

Only when `swarm.yaml` has `blame_ignore: true`. Squash-merge SHAs exist only after merge, so you collect them and a small PR adds them to the target repo's `.git-blame-ignore-revs`, which GitHub's blame view honours.

- **Record.** When a Done report arrives, note its purely-mechanical verdict on the board task, so it survives a restart. When the verdict is yes and the task is confirmed merged, read the merge commit SHA of each of its PRs (every layer, for a stack) on GitHub and append them to `blame_ignore_pending` in `coordinator-state.json`. A task the board sync marked merged before its report arrived stays unrecorded until the report comes; record it then. If a merged task still has no Done report on the next pass (its worker was replaced or died, or the PR was merged by hand), ask its worker once if it's still running; otherwise, or with no answer by the following pass, ask the owners whether to record or skip it, and do as they say. Skip the cleanup task, the `blame-ignore-<n>` batch tasks, any task whose worker reported it not purely mechanical, and any task an owner excludes. A task that changes behavior must stay in blame.
- **Batch.** Only while `blame_ignore_pending` is not empty, no batch is open and `blame_ignore_paused` isn't true: when 10 SHAs are pending, or once every task is merged or closed (an early end counts, see "Finishing"), every merged task's Done report has been recorded or skipped, and the inventory prints nothing (or the owners ended the swarm early, or every unit it prints belongs to a closed task), start one helper worker on `swarm.yaml`'s `model` with the brief below, and move those SHAs from `blame_ignore_pending` to `blame_ignore_open`. Add a board task `blame-ignore-<n>` for it (`n` counts up from 1); it doesn't count against `batch_size` and isn't passed to `swarm_check.py`. Keep one batch open at a time. When it merges, clear `blame_ignore_open`, then batch anything left in `blame_ignore_pending` the same way; if it closes without merging, set `blame_ignore_paused: true`, leave its SHAs in `blame_ignore_open`, and ask the owners whether to retry them (move them back to pending), drop them, or turn `blame_ignore` off. Start no batch until one answers; then clear `blame_ignore_open` and `blame_ignore_paused`.

The helper's brief:

> Follow the `swarm-task-execution` skill for task `blame-ignore-<n>` in swarm `<swarm_id>`, store `{{store}}`. It isn't in `tasks.json`, so it has no blockers. It has no self-check or isolated review: treat both as passed, so the "Ready for review" and "Ready to merge" conditions in `pr-lifecycle.md` apply to the remaining checks. The change: add these SHAs to `.git-blame-ignore-revs` at the target repo's root (create it if missing), after any existing lines, under one header `# swarm <swarm_id>: <name> (<swarm_url>)`. Follow the file's existing format below the header (for example a `# <PR URL>` comment above each SHA); with no file or no clear format, one full SHA per line. The SHAs: `<SHAs>`.
>
> The PR body groups the SHAs by theme (similar tasks), each with its task and PR link, so the owner who marks it ready reviews themes rather than every commit.

## Self-check and learnings

- Add a check to `self-check.md` when CI, reviews or a worker show a gap a fast, local command can catch; failures in end-to-end or large integration suites belong to CI. Remove a check only after asking the owner. Message running workers with any change.
- Distil review comments that recur across PRs into `learnings.md`, and edit `templates/` to match template lessons. Turn a finding that recurs across tasks into a check or a learning.

## Quiet workers

A worker is quiet with a failed CI run or an unanswered review comment and no message or push for about two hours, or with no PR and no message or push for about four hours. Tell the owners which task, what it's waiting on, and the link. Replace it only if an owner asks: stop the old worker first, then start one with the same brief plus a takeover line (keep its PR if it has one; otherwise continue its branch or start fresh).

## Throughput

Flag these to the owners with options; don't change settings yourself:

- recurring merge-queue conflicts between swarm PRs, or PRs waiting more than a working day for review: a lower `batch_size`;
- PRs too large to review comfortably: smaller tasks, through an `add` run;
- PRs arriving faster than reviewers can take them: slower pacing.

## Finishing

When the done condition above holds, or an owner ends the swarm early:

- **Ending early:** ask the owner to confirm which units are out of scope. Close every not-started task on the board as out of scope, and ask whether running tasks finish or stop (stop the worker and close its open PRs, every layer).
- Ask whether the cleanup task still runs; skip it if they say no.
- With `blame_ignore: true`, the final batch follows "Blame-ignore batches". Before `status: done`, every merged task's Done report has been recorded or skipped, `blame_ignore_pending` is empty, and the last batch has merged or an owner dropped its SHAs.
- Once nothing is running, tell the owners; when one confirms, set `status: done`. The final summary lists merged PRs, closed tasks, any units left out of scope, and the learnings worth keeping.

## Owner requests

- **Pause or resume:** set `status` to `paused` or `active`. **Stop or end early:** see "Finishing".
- **Skip the rest of the pilot:** set `pilot_size` to 0 so the next pass scales up.
- **Reprioritise:** reorder `tasks.json`; blockers and holds still win.
- **Drop a task:** remove it from both files and the board, and say which tasks that unblocks. If it started, stop its worker and close its open PRs (every layer).
- **Change `batch_size`, `pilot_size`, the self-check, a template or `pr_policy`:** edit it and message running workers it affects.
