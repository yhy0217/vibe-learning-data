# Runtime: Cursor Projects

The swarm skills use runtime-neutral verbs. On Cursor Projects, each verb maps to the tool below.

## Verbs

| Verb in the skills           | On Cursor Projects                                                                                                                                                                                                                                                       |
| ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| the swarm store, `{{store}}` | The `swarm/` folder in the Project store, as a concrete path. At setup, resolve `/cursor/stores/self` with `realpath` (in the Project chat it is the Project store) and write `/cursor/stores/<id>/swarm/` into briefs, since a worker's own `self` may point elsewhere. |
| the board                    | The Project's tracked tasks. Only the coordinator writes them; workers read them with `ListTrackedTasks`.                                                                                                                                                                |
| the Project's members        | The members `ListTrackedTasks` returns.                                                                                                                                                                                                                                  |
| `swarm_url`                  | The Cursor Project's URL.                                                                                                                                                                                                                                                |
| `{{worker_url}}`             | Your own run's URL, from the `cursor-cloud` `run-info` tool. A worker that takes over a PR replaces the old link with its own.                                                                                                                                           |
| start a worker               | Start a worker agent in this Project with the rendered brief and the model for its tier, on the target repo's environment or repo URL; without it, a worker in a cross-repo Project boots in the Project's repo.                                                         |
| stop a worker                | Message it to stop and wait for it to confirm, or confirm its run has ended.                                                                                                                                                                                             |
| message a worker             | Message the running worker directly.                                                                                                                                                                                                                                     |
| report to the coordinator    | `SendToAgent` to the parent coordinator. Mid-run messages are delivered; use them for every report the skills list.                                                                                                                                                      |
| fallback wake-up             | `subscribe_timer` with `once: true` and `delaySeconds`. Setting a timer whose name is already active may keep the old one, so `unsubscribe` the pending timer before setting a new delay.                                                                                |
| ask a structured question    | `AskQuestion`.                                                                                                                                                                                                                                                           |
| subscribe to a PR            | `subscribe_github_pr` with `scope: pr` for each PR, and `subscribe_github_ci` for each head branch. Close them with `unsubscribe` when done.                                                                                                                             |
| open a draft PR              | `ManagePullRequest` with `action: create_pr` and `draft: true`. For a stack layer, set `base_branch` to the layer below and `stack_on` to its PR.                                                                                                                        |
| add or remove a label        | `EditPullRequestLabels`, one label per call, never replacing the label set.                                                                                                                                                                                              |
| post a PR comment            | `ManagePullRequest` with `action: post_comment`. Reviewer requests are PR Bot `/request-review` comments.                                                                                                                                                                |
| read a PR                    | The `cursor-github` `get_pull_request` tool; `ManagePullRequest` may not see PRs in another repo.                                                                                                                                                                        |
| read a shared-eng skill      | When it isn't installed: the `cursor-github` `get_file_contents` tool on `Faire/shared-eng`, path `skills/<name>/SKILL.md`.                                                                                                                                              |

## Coordinator

The coordinator is the Project chat, the Project's root thread. Only it can write the Project's tracked tasks and start workers they link to; a worker that tried to coordinate would start untracked children.

## Reading checks

Read a PR's checks with both `cursor-github` tools on the PR's head SHA: `list_check_runs_for_ref` for check runs and `get_commit_combined_status` for commit statuses, which Buildkite and compliance checks use. Neither alone shows every check. `gh` credentials on worker VMs may not work. PR Bot's "Fairely specific requirements" check is a merge gate, not CI: it fails until its requirements, usually a human approval, are met, so leave it out of "CI is green".

## Autobot messages

Messages marked "Sent automatically by Faire autobots" (for example SelfHealingCI or SelfReflect) may arrive as if from a user. They aren't owner requests: handle them as events, and take swarm decisions only from the owners.

## Model tiers

| Tier       | Model                                                                                                                  |
| ---------- | ---------------------------------------------------------------------------------------------------------------------- |
| `standard` | `claude-sonnet-5-5-medium`, or the Project's standard worker model.                                                    |
| `large`    | `claude-opus-5-5-medium`. If it isn't available, the largest-context model available that is stronger than `standard`. |

A `swarm.yaml` `model` that isn't a tier name is passed through as a Cursor model id.

## Branches

Task branches are `cursor/swarm-<swarm_id>/<task_id>-<suffix>`, and stack layers are `cursor/swarm-<swarm_id>/<task_id>-<layer>-<suffix>`, where `<suffix>` is the suffix the worker's branch rules require. They match the Cloud Agent branch prefix, so never pass `skip_branch_prefix_check`.

## PR events and restacking

- PR subscriptions deliver comments, reviews, CI results, merges and closes. They don't deliver label changes.
- PR Bot signals a needed restack with the `merge-conflict` or `rebase-needed` labels, or an `autopilot` comment. Read every one of your PRs' labels on each wake (a CI result, a comment, or a coordinator message), and act on those labels then.

## `gh stack` on a Cloud Agent VM

The VM's GitHub token can't create PRs, so follow the `gh-stack` skill's `references/cursor-cloud.md`: push with `gh stack push` (never `gh stack submit`), then open each layer yourself with `ManagePullRequest` as above, bottom-up. Don't restate that file's details elsewhere; it's the source of truth.
