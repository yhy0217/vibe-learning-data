# Runtime: Claude Code Projects

The swarm skills use runtime-neutral verbs. On Claude Code Projects, each verb maps to the tool below. The README support matrix lists what isn't supported yet.

## Verbs

| Verb in the skills           | On Claude Code Projects                                                                                                                                                                                                                  |
| ---------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| the swarm store, `{{store}}` | There is no shared filesystem. Use the swarm files the owner gives the thread (for example a checked-out folder). Changes aren't shared across threads.                                                                                  |
| the board                    | No user-writable board. Not supported yet.                                                                                                                                                                                               |
| the Project's members        | The swarm's `owners`, plus anyone the owner lists in the brief.                                                                                                                                                                          |
| `swarm_url`                  | The Claude Code Project's URL (`https://claude.ai/code/project/<id>`).                                                                                                                                                                   |
| `{{worker_url}}`             | This thread's URL if the brief gives it. Otherwise drop the line that uses it: the runtime's "project thread" link at the top of the PR already points to this thread. A thread that takes over a PR replaces the old link with its own. |
| start a worker               | Start a new thread in the Project with the rendered brief, or ask the owner to start one.                                                                                                                                                |
| stop a worker                | Ask the owner to stop the thread.                                                                                                                                                                                                        |
| message a worker             | Not available mid-run. The owner relays it, or the worker reads it from the swarm files at its next wake.                                                                                                                                |
| report to the coordinator    | Put the report at the end of your turn; the owner relays it.                                                                                                                                                                             |
| fallback wake-up             | A scheduled routine if the Project offers one; otherwise the owner runs the next pass.                                                                                                                                                   |
| ask a structured question    | The structured question tool.                                                                                                                                                                                                            |
| subscribe to a PR            | Not available. Check each of your PRs on every wake instead (see the rules below).                                                                                                                                                       |
| open a draft PR              | `gh pr create --draft`, or the GitHub MCP, as the target repo's `AGENTS.md` allows. Project threads open PRs ready for review unless told otherwise, so confirm it's a draft. Add labels after creating the PR.                          |
| add or remove a label        | `gh pr edit --add-label` / `--remove-label`, or the GitHub MCP, one label at a time, never replacing the label set.                                                                                                                      |
| post a PR comment            | `gh pr comment`, or the GitHub MCP. Reviewer requests are PR Bot `/request-review` comments.                                                                                                                                             |
| read a shared-eng skill      | When it isn't installed: read `skills/<name>/SKILL.md` from `Faire/shared-eng` on GitHub.                                                                                                                                                |

## Model tiers

| Tier       | Model   |
| ---------- | ------- |
| `standard` | Sonnet. |
| `large`    | Opus.   |

Set effort separately from the model. A `swarm.yaml` `model` that isn't a tier name is a Claude model id; use it for the worker's thread, or, where you can't pick the model when starting a thread, ask the owner to start it on that model.

## Branches

Project threads push to `claude/` branches with a generated suffix (for example `claude/project-thread-e6iion`). If you can choose the name, use `claude/swarm-<swarm_id>/<task_id>-<suffix>`, and `claude/swarm-<swarm_id>/<task_id>-<layer>-<suffix>` for a stack layer, lowercase. Otherwise keep the generated name: the `swarm` label, not the branch, identifies swarm PRs.

## What the runtime adds to PRs

- **Author:** the PR is opened in the owner's GitHub identity, and each commit is co-authored by Claude. Leave the `Co-Authored-By` lines.
- **Body:** the runtime adds a "Requested by … · project thread" line at the top and a "Generated by Claude Code" footer. Keep both, and put the rendered `templates/body.md` between them.
- **Labels:** PR Bot adds `claude` and `background` itself. Don't set them.

## PR checks and restacking

- **Check mergeability on every wake**, since threads get no PR events. For each of your PRs, read `gh pr view <n> --json mergeable,mergeStateStatus,statusCheckRollup` plus new comments. Rebase only when it needs it: `mergeable` is `CONFLICTING`, or `mergeStateStatus` is `BEHIND` and the repo requires an up-to-date branch. Then rebase (`gh stack rebase` then `gh stack push` for a stack) and push. A PR that is only behind otherwise stays as it is, so CI and reviews don't restart. Then handle CI and comments as the skill says.
- **Reading checks:** `statusCheckRollup` above lists each check; read a failing one's output from its details link or `gh run view --log`. PR Bot's "Fairely specific requirements" check is a merge gate, not CI: it fails until its requirements, usually a human approval, are met, so leave it out of "CI is green".
- **`gh stack`:** follow the `gh-stack` skill; it's the source of truth for commands. If your token can't create PRs, push with `gh stack push` and open the layers yourself, bottom-up.
