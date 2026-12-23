# Landing a stack through the Trunk merge queue

Use this only when the repo's `AGENTS.md` says PRs land through the Trunk merge
queue.

Land through the queue only by posting a PR comment whose exact body is `/merge`
(no extra text or flags) on the target PR (the highest PR in the stack that
should land), using MCP / harness PR tools (preferring them over `gh`). PR Bot
submits the stack to the Trunk merge queue via the Trunk API.

- **Agents must not comment `/trunk merge`** — Trunk rejects `/trunk merge`
  comments from unapproved bot accounts (such as `cursor[bot]`); `/trunk merge`
  is for humans only.
- Submit one PR per stack. Do not also comment on the PRs below it.
- Never use `gh stack merge` or the GitHub merge button here. Both skip the
  queue.

Follow the queue with the Trunk MCP. Call `get_submitted_pull_request` every 30
seconds or so, for up to an hour, and tell the user when the state changes.
On `MERGED`, if PRs remain above the one that merged, restack them: for a
GitHub stack, run `gh stack sync --prune` as described in SKILL.md under "After
a layer merges"; for a Graphite stack or plain chain, go back to step 3 of
[non-github-stacks.md](non-github-stacks.md). On `FAILED` or
`CANCELLED`, get the reason from
`get_merge_queue_testing_details`, report it to the user (or to the PR author if
you are running unattended), and stop. Don't restack or resubmit on your own. To
pull a PR out of the queue, use `cancel_pull_request`.
