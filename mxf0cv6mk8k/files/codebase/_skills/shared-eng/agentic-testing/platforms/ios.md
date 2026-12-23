# iOS

## Values

| Field            | Value                                                                            |
| ---------------- | -------------------------------------------------------------------------------- |
| Repository       | `Faire/ios`                                                                      |
| Checkout         | `<workspace_root>/ios`                                                           |
| S3 run prefix    | `s3://faire-us-east-1-tools2-e2e-data/test-artifacts/ios-PR_<PR>/<run_id>`       |
| Research agent   | `Agentic Testing Research Agent`                                                 |
| Plan skill       | `shared-eng/agentic-testing/skills/agentic-testing-test-case-generator/SKILL.md` |
| Report skill     | `shared-eng/agentic-testing/skills/agentic-testing-report/SKILL.md`              |
| Build agent      | `Agentic Testing iOS Build Agent`                                                |
| Seed agent       | `Agentic Testing Seed Agent`                                                     |
| Critique agent   | `Agentic Testing Critique Agent`                                                 |
| Client           | `iOS`                                                                            |
| Seed environment | `prerelease`                                                                     |
| Execute agent    | `Agentic Testing iOS Execute Agent`                                              |
| Group agent      | `Agentic Testing Group Failures Agent`                                           |
| Group skill      | `shared-eng/agentic-testing/skills/agentic-testing-group-failures/SKILL.md`      |
| Build artifact   | `<resources_prefix>/build/<app>.app.zip`                                         |

## Host

The coordinator runs on Linux. iOS compilation and the simulator do not.
Never lease a Namespace Mac from the coordinator, never pass a box name in a
child request, and never run `aws` or `handoff.py` on a Mac.

Plan, Seed, Report, and Teardown stay on Linux. Build and Execute each lease
their own Namespace Mac from Linux, as their stage skills say: the child
hydrates the Linux HEAD, pulls artifacts back, expires the box, and uploads from
Linux. Parallel Executes are parallel leases. Never share a Mac between
scenarios.

A cancelled, timed-out, or stopped Build or Execute expires its own box before
it returns, including on SIGTERM from the coordinator. The coordinator never
records a box name and cannot expire a Mac after the child is gone.

## Plan

| Field               | Value                                                                                                                                                                                                                                                                                       |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Apps                | `retailer` and `brand`                                                                                                                                                                                                                                                                      |
| PR context command  | `python3 .agents/agents/scripts/write_pr_context.py "$PR" "$PR_HEAD_SHA"`                                                                                                                                                                                                                   |
| Plan folder command | `python3 .agents/agents/scripts/pr_artifacts_dir.py "$PR"`                                                                                                                                                                                                                                  |
| Plan file           | `draft_test_plan.json`                                                                                                                                                                                                                                                                      |
| Code search guide   | `shared-eng/agentic-testing/skills/agentic-testing-research/references/code-search-ios.md`                                                                                                                                                                                                  |
| Theme               | Locked to light mode                                                                                                                                                                                                                                                                        |
| Entry route         | Link only: the path of a link the app opens, such as `/year-in-review/2026`, when the link is what a scenario tests. `retailer` only, as the Code search guide's Links section says: Brand's default root drops custom-scheme links                                                         |
| Locales             | None. Agentic testing runs the app in its default language                                                                                                                                                                                                                                  |
| Timing              | Seconds. Each action is its own Maestro flow, which takes seconds to start and returns after the screen settles, so the gap between two actions is not controlled                                                                                                                           |
| Network             | Both apps, through the app's E2E network hook: a step can take every request offline, or make the next requests whose path contains a given text fail as connection lost or timed out, then bring the network back. Video playback and web views do not go through the hook and stay online |
| Screen size         | An iPhone (`mobile`, the default) or an iPad (`tablet`): Execute picks the simulator from the scenario's `viewport`, the devices `.env.simulator` names as `DEFAULT_SIM_DEVICE` and `DEFAULT_SIM_IPAD_DEVICE`. No other size                                                                |

Viewports are `mobile` (iPhone) and `tablet` (iPad), as the Code search guide's Screens and view
state section says. Execute's driver picks the simulator from a scenario's `viewport`.

## Build

Pick the targets from the pinned changed paths: `retailer`, `brand`, or both.
A path under `Apps/Retailer/` is `retailer`, and one under `Apps/Brand/` is
`brand`. A shared path, such as one under `Modules/`, is each app whose code
uses that module (for example, `Modules/Messenger/` backs the Brand
messenger); when you can't tell, pick both.
Launch one Build per target, node `build:<app>`, with `app` set to that target.
If a scenario's app (`references/handoff.md`) is not among the targets, launch one
more Build for that app when Plan passes.

## Execute inputs

None.
