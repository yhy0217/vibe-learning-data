# Web

Web is moving onto the shared pipeline stage by stage. This file holds what the stages
on it need: Research, Plan, Seed, Build, Execute, and Report. It names the Research, Build, Seed,
Execute, and Group agents, and the stage skills a subagent follows on a host without those agents.

## Values

| Field            | Value                                                                            |
| ---------------- | -------------------------------------------------------------------------------- |
| Repository       | `Faire/frontend`                                                                 |
| Checkout         | `<workspace_root>/frontend`, with `workspace_root` from `run.json`               |
| S3 run prefix    | `s3://faire-us-east-1-tools2-e2e-data/test-artifacts/frontend/<run_id>`          |
| Research agent   | `Agentic Testing Research Agent`                                                 |
| Research skill   | `shared-eng/agentic-testing/skills/agentic-testing-research/SKILL.md`            |
| Plan skill       | `shared-eng/agentic-testing/skills/agentic-testing-test-case-generator/SKILL.md` |
| Report skill     | `shared-eng/agentic-testing/skills/agentic-testing-report/SKILL.md`              |
| Build agent      | `Agentic Testing Web Build Agent`                                                |
| Seed agent       | `Agentic Testing Seed Agent`                                                     |
| Critique agent   | `Agentic Testing Critique Agent`                                                 |
| Seed skill       | `shared-eng/agentic-testing/skills/agentic-testing-seed/SKILL.md`                |
| Client           | `web`                                                                            |
| Seed environment | `new_staging`                                                                    |
| Execute agent    | `Agentic Testing Web Execute Agent`                                              |
| Execute skill    | `shared-eng/agentic-testing/skills/agentic-testing-execute-web/SKILL.md`         |
| Group agent      | `Agentic Testing Group Failures Agent`                                           |
| Group skill      | `shared-eng/agentic-testing/skills/agentic-testing-group-failures/SKILL.md`      |

## Plan

| Field               | Value                                                                                                                                                                                             |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Apps                | Every Hive app in the `marketplace` group: the projects Execute serves. A scenario names its own `app` when it is not the plan's                                                                  |
| PR context command  | `python3 "<workspace_root>/shared-eng/agentic-testing/scripts/pr_context.py" write --repo frontend --pr "$PR" --sha "$PR_HEAD_SHA"`                                                               |
| Plan folder command | `python3 "<workspace_root>/shared-eng/agentic-testing/scripts/pr_context.py" dir --repo frontend --pr "$PR"`                                                                                      |
| Plan file           | `draft_test_plan.json`                                                                                                                                                                            |
| Code search guide   | `shared-eng/agentic-testing/skills/agentic-testing-research/references/code-search-web.md`                                                                                                        |
| Theme               | Locked to light mode                                                                                                                                                                              |
| Entry route         | The path of the page a scenario starts on, such as `/brand-portal/orders`                                                                                                                         |
| Locales             | Every locale with a `lang/<locale>.json` file, such as `de_DE` or `pl_PL`: Execute switches the app to it                                                                                         |
| Required apps       | `required_apps` on every unblocked scenario: each app that serves a page it opens, its own included, such as `visitor`, `signup`, and `retailer` for a retailer signup                            |
| Timing              | Not established. Each browser action is its own `agent-browser` command, and the gap between two input events is not measured, so a window shorter than a few seconds is not reachable on purpose |

## Build

Launch one Build, node and metric instance `build`, with no `app`.
Follow `skills/agentic-testing-build-web/SKILL.md`. It starts only the apps the change affects.

## Execute inputs

None beyond the shared list. Execute launches one subagent per scenario, node `execute:<scenario_id>`,
each following **Execute skill** from `<workspace_root>`. A web Build publishes nothing, so a
subagent's request carries no `artifact_url`, `sha256`, `size_bytes`, or `app_id`. Each subagent
starts its own server with `scripts/setup_web.py`, for the apps its scenario's `required_apps`
names, and uploads under `execute/<scenario_id>/attempt-<n>/` (`references/handoff.md`).
