# Android

## Values

| Field            | Value                                                                            |
| ---------------- | -------------------------------------------------------------------------------- |
| Repository       | `Faire/android`                                                                  |
| Checkout         | `<workspace_root>/android`                                                       |
| S3 run prefix    | `s3://faire-us-east-1-tools2-e2e-data/test-artifacts/android-PR_<PR>/<run_id>`   |
| Research agent   | `Agentic Testing Research Agent`                                                 |
| Plan skill       | `shared-eng/agentic-testing/skills/agentic-testing-test-case-generator/SKILL.md` |
| Report skill     | `shared-eng/agentic-testing/skills/agentic-testing-report/SKILL.md`              |
| Build agent      | `Agentic Testing Android Build Agent`                                            |
| Seed agent       | `Agentic Testing Seed Agent`                                                     |
| Critique agent   | `Agentic Testing Critique Agent`                                                 |
| Client           | `Android`                                                                        |
| Seed environment | `prerelease`                                                                     |
| Execute agent    | `Agentic Testing Android Execute Agent`                                          |
| Group agent      | `Agentic Testing Group Failures Agent`                                           |
| Group skill      | `shared-eng/agentic-testing/skills/agentic-testing-group-failures/SKILL.md`      |
| Build artifact   | `<resources_prefix>/build/<app>.apk`                                             |

## Host

None. The coordinator and every child run on Linux.

## Plan

| Field               | Value                                                                                                                                                                                                                           |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Apps                | `retailer` and `brand`                                                                                                                                                                                                          |
| PR context command  | `python3 "<workspace_root>/shared-eng/agentic-testing/scripts/pr_context.py" write --repo android --pr "$PR" --sha "$PR_HEAD_SHA"`                                                                                              |
| Plan folder command | `python3 "<workspace_root>/shared-eng/agentic-testing/scripts/pr_context.py" dir --repo android --pr "$PR"`                                                                                                                     |
| Plan file           | `draft_test_plan.json`                                                                                                                                                                                                          |
| Code search guide   | `shared-eng/agentic-testing/skills/agentic-testing-research/references/code-search-android.md`                                                                                                                                  |
| Theme               | Locked to light mode                                                                                                                                                                                                            |
| Entry route         | Link only: the path of a link the app opens, such as `/year-in-review/2026`, when the link is what a scenario tests. `retailer` only, as the Code search guide's Links section says: Brand claims no links from outside the app |
| Locales             | None. Agentic testing runs the app in its default language                                                                                                                                                                      |
| Timing              | Seconds. Each action is its own Maestro run, which waits for the screen to settle, so the gap between two actions is not controlled                                                                                             |
| Network             | Off and on only: a step can turn the whole device offline (airplane mode) and back online, in both apps. Execute cannot fail one request, slow the network, or fake a timeout or server error                                   |
| Screen size         | One phone (`mobile`): the Pixel 6 emulator the boot script starts, about 411dp wide. No tablet, and no screen wider than that                                                                                                   |

## Build

Pick the targets from the pinned changed paths: `retailer`, `brand`, or both.
A path under `retailer/` is `retailer`, and one under `brand/` is `brand`. A shared
path, such as one under `faire/`, is each app whose modules depend on it; when you
can't tell, pick both.
Launch one Build per target, node `build:<app>`, with `app` set to that target.
If a scenario's app (`references/handoff.md`) is not among the targets, launch one
more Build for that app when Plan passes.

## Execute inputs

None.
