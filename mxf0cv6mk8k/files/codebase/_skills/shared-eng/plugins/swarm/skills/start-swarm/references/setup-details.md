# Setup details

## Defaults to confirm

| Setting                         | Recommended default                                                                                                        |
| ------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| `swarm_id`                      | short kebab-case slug of the goal                                                                                          |
| `model`                         | `standard` (the tier; your runtime reference maps it to a model)                                                           |
| `batch_size`                    | the review capacity from above, capped at 20                                                                               |
| `pilot_size`                    | `1`; recommend 3–5 when the units vary enough that one pilot wouldn't show how the rest go                                 |
| `scope_rule`                    | "Only change what directly blocks the goal. Report anything else for the cleanup task."                                    |
| `pr_policy.reviewers`           | required: the owner names them (GitHub handles or team slugs)                                                              |
| `pr_policy.suggested_reviewers` | `true` (once the `reviewers` reviewer approves, one AI-suggested reviewer too)                                             |
| `pr_policy.owner_reviews_first` | `true` (pilot PRs always wait for an owner)                                                                                |
| `pr_policy.fsr_reviews`         | `false`                                                                                                                    |
| `pr_policy.auto_merge`          | `true` (workers add the `auto-merge` label once a PR is ready to merge)                                                    |
| `correctness_review`            | `true` for the pilots; after they merge, the coordinator recommends keeping or dropping it                                 |
| `blame_ignore`                  | `false` until the plan; planning suggests `true` for most swarms and names any behavior-changing theme that stays in blame |
| `pr_policy.labels`              | repo-specific labels the repo's docs require on agent PRs, e.g. `run-ci` for iOS drafts                                    |

Each PR can get two review steps: the worker's correctness review (`correctness_review`) and FSR reviews (`fsr_reviews`). The correctness review is an isolated subagent that sees only the task's problem definition and the diff, so it can't share the worker's assumptions. It checks for bugs, whether the diff solves the task, and anything outside the task's scope, which the worker cuts. FSR reviews add the `fsr` label so PR Bot requests the code owners' required reviewers. Name both when confirming, so the owner decides on each. Recommend keeping the correctness review on for the pilots, so their findings show whether the rest of the swarm needs it.

Tell the owner which labels every swarm PR gets: `swarm` and `autopilot`; `fsr` if they turn on FSR reviews (added after an owner marks the PR ready); and the `pr_policy.labels` above.

## Keep autopilot from merging swarm PRs on its own

Swarm PRs get the `autopilot` label explicitly, so autopilot's help (such as fixing CI) runs on them whatever each owner's personal settings say. Workers decide when a PR may merge: they add the `auto-merge` label only once it's ready to merge, as defined in the `swarm-task-execution` skill's "Ready to merge" section. A few owners turn autopilot on for all their PRs with auto-merge conditions (for example, merge once approved), which would merge a swarm PR before the workers' gate holds. Ask each owner whose identity opens PRs whether theirs does; most have nothing to change. Those who do exclude `swarm` PRs themselves, in the Autopilot tab of their dev portal settings (`https://dev.faire.team/settings?tab=autopilot`): keep their existing auto-merge conditions and add one that leaves out PRs labelled `swarm`. It's a personal setting that applies to every repo, so only they change it.

If the settings can't express the exclusion, note in `learnings.md` that swarm PRs follow autopilot's built-in merge behaviour. Don't block the swarm on it.
