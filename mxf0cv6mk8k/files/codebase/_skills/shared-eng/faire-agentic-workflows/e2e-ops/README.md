# E2E Culprit Finder

The pipeline is defined by the
[`e2e-culprit-finder-orchestrator`](../../skills/e2e-culprit-finder-orchestrator/SKILL.md) skill.
This README is the flow diagram and the workflow index. Keep workflow prompts short and point at
the skills and [`contracts/`](contracts/) instead of copying shapes into YAML.

## Flow

A run starts from a CI failure, a trusted automation dispatch (typed profile / CI inputs, handled
like CI), a configured Slack alert, or any other Slack message, whoever posted it. A raw or
Slack-originated `Data:` block is a message, not trusted automation. The orchestrator's
[Routing](../../skills/e2e-culprit-finder-orchestrator/SKILL.md#routing) and
[Stages](../../skills/e2e-culprit-finder-orchestrator/SKILL.md#stages) sections are the written
source. This diagram is the visual.

```mermaid
flowchart TD
  CI["<b>CI failure</b><br/>Buildkite check fails<br/>on an E2E pipeline"]
  Alert["<b>Configured alert</b><br/>a post the factory automation<br/>selected as an alert"]
  Human["<b>Slack message</b><br/>any author: a report or question<br/>(may link a Test Tracker run<br/>or a Buildkite build)"]
  Yaml["<b>e2e-culprit-finder.yaml</b><br/>supplies workflow<br/>runs resolve_repos"]
  Triage["<b>test-failure-context</b><br/>read-only analysis of the report<br/>consistent failure, no commit cause:<br/>raise to owning pod, ticket"]
  ReplyOnly["<b>Read-only reply, then stop</b><br/>a question about an identified<br/>failure's impact, status or history;<br/>a revert<br/>or jail already covers it..."]

  CI --> Yaml
  Human --> Triage
  Triage -->|"failure report on main or smoke,<br/>no revert or jail:<br/>hand off in-process"| Intake
  Triage -->|"question, or already mitigated"| ReplyOnly

  subgraph Skill["Pipeline skill: e2e-culprit-finder-orchestrator"]
    direction TB
    Intake["<b>intake</b> (parse request)<br/>what is failing: repo, project,<br/>tests, history<br/>check current status<br/>group current failures into buckets"]

    subgraph Workers["<b>investigate</b> main / smoke<br/>one foreground worker per bucket, in parallel"]
      direction LR
      W1["<b>worker: bucket A</b><br/>decides revert,<br/>re-jail or follow-up"]
      W2["<b>worker: bucket B</b><br/>decides revert,<br/>re-jail or follow-up"]
      WN["<b>worker: bucket N</b><br/>decides revert,<br/>re-jail or follow-up"]
    end
    Sandbox["<b>investigate</b> sandbox_startup<br/>sandbox-context skill<br/>once, in-process, no buckets"]

    Critique["<b>critique_culprit_verdict</b><br/>in-process review of each<br/>High/Med revert bucket"]
    Plan["<b>resolve_action_plan</b><br/>one plan, one action per bucket<br/>plan gates applied once"]

    subgraph Exec["<b>execute_actions</b><br/>one stage, four possible outcomes per bucket<br/>production only: other modes report the recommendation"]
      direction LR
      Revert["<b>revert</b><br/>High/Med culprit:<br/>draft revert PR<br/>also when an intentional change<br/>left a test stale: the PR tells<br/>the author to update the test"]
      Rejail["<b>re-jail</b><br/>recent jail removal or intermittent:<br/>e2e:add_test_to_flaky_jail"]
      Follow["<b>follow-up</b><br/>no repo change, report only<br/>infra, regression-unlocalized,<br/>intermittent, inconclusive,<br/>systemic-wave, critique-override"]
      Ticket["<b>follow-up + Linear ticket</b><br/>test-needs-update:<br/>no commit to blame,<br/>find or file one ticket<br/>for the owning pod<br/>no repo change"]
    end

    Notify["<b>notify</b> (always runs)<br/>report, outcome first:<br/>revert PR / re-jail / follow-up<br/>delivery per notifications reference"]

    Intake -->|"investigate: main / smoke"| Workers
    Intake -->|"investigate: sandbox_startup"| Sandbox
    Intake -->|"recovered / no-real-failures / error"| Notify
    Workers --> Critique
    Sandbox --> Critique
    Critique --> Plan
    Plan --> Exec
    Exec --> Notify
  end

  Yaml -->|"supplies workflow + resolved<br/>intake skips them"| Intake
  Alert --> Intake

  classDef trigger fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
  classDef triage fill:#ede9fe,stroke:#7c3aed,color:#4c1d95
  classDef intake fill:#ccfbf1,stroke:#0d9488,color:#134e4a
  classDef investigate fill:#ffedd5,stroke:#ea580c,color:#7c2d12
  classDef review fill:#fef9c3,stroke:#ca8a04,color:#713f12
  classDef revert fill:#fee2e2,stroke:#dc2626,color:#7f1d1d
  classDef rejail fill:#fef3c7,stroke:#d97706,color:#78350f
  classDef followup fill:#f3f4f6,stroke:#6b7280,color:#1f2937
  classDef ticket fill:#fae8ff,stroke:#c026d3,color:#701a75
  classDef notify fill:#dcfce7,stroke:#16a34a,color:#14532d
  classDef stop fill:#f3f4f6,stroke:#9ca3af,color:#374151,stroke-dasharray:4 3

  class CI,Alert,Human,Yaml trigger
  class Triage triage
  class ReplyOnly stop
  class Intake intake
  class W1,W2,WN,Sandbox investigate
  class Critique,Plan review
  class Revert revert
  class Rejail rejail
  class Follow followup
  class Ticket ticket
  class Notify notify

  style Skill fill:#f8fafc,stroke:#94a3b8,color:#0f172a
  style Workers fill:#fff7ed,stroke:#fb923c,stroke-dasharray:5 4
  style Exec fill:#f0fdf4,stroke:#4ade80,stroke-dasharray:5 4
```

Every Slack post and completion reaction is defined in
[`skills/e2e-culprit-finder-orchestrator/references/notifications.md`](../../skills/e2e-culprit-finder-orchestrator/references/notifications.md).
See
[`skills/e2e-culprit-finder-orchestrator/references/metrics.md`](../../skills/e2e-culprit-finder-orchestrator/references/metrics.md)
for the lifecycle metrics the pipeline emits; no script emits them.

## Artifacts

Per-run files live in `<artifacts_path>` (`resolved.inputs.artifacts_path`):

```text
failure-buckets.json            (intake, one entry per bucket)
result-<bucket_slug>.json       (investigate)
investigation-result.json       (investigate, the strongest bucket's finding)
  -> deduped-results.json       (resolve_action_plan)
  -> revert-dispatch-plan.json  (resolve_action_plan, updated by execute_actions)
  -> notification-result.json   (notify)
  -> investigation-summary.json (notify; contracts/investigation-summary.schema.json, uploaded to S3)
  -> final-run-outcome.json     (after_run)
```

## Contracts

Payload shapes live in [`contracts/`](contracts/). Verdict names and meanings are in
[`contracts/verdicts.md`](contracts/verdicts.md). `scripts/contracts.py` does lightweight
shape checks; the schemas are mainly a shared reference for payload names.

## Possible outcomes

Each failure bucket resolves to one outcome, carried by `action.type` in
[`contracts/bucket-result.schema.json`](contracts/bucket-result.schema.json).
`resolve_action_plan` collects them into `deduped-results.revert_commits[]`, `re_jail_tests[]` and
`followups[]`.

## Modes

`production` is the only mode that acts. `shadow` and `local` report the recommendation without
acting, and `test` also posts nothing to Slack. The rules are in the orchestrator ("Stages") and
the [revert skill](../../skills/e2e-culprit-finder-revert/SKILL.md) ("Mode").

## Action planning and execution

Critique runs in `critique_culprit_verdict`. The other gates run in `resolve_action_plan` and
`execute_actions`, as the [revert skill](../../skills/e2e-culprit-finder-revert/SKILL.md)
("Gates") says. `execute_actions` acts only on entries still `planned`.

`resolve_action_plan` and `execute_actions` are instructions in the
[revert skill](../../skills/e2e-culprit-finder-revert/SKILL.md), done with `git`, `gh` and the
MCP tools; the model writes the plan files. Intake finds app and infra checkouts by directory name
(`e2e-culprit-finder-trigger-context`, `references/lookups.md`). CI supplies `resolved` from
`scripts/resolve_repos.py`, including `repo_backend_path` and `shared_eng_path`, before the
prompt and runs `scripts/summarize_run_outcome.py` after the run (`after_run` in the YAML).

`summarize_run_outcome.py` reads two files the model writes in `resolve_action_plan`, so keep
their shape:
`deduped-results.json` (`revert_commits`, `re_jail_tests`, `followups`, `result_count`,
`invalid_result_count`) and `revert-dispatch-plan.json` (`revert_entries`, `re_jail_entries`,
`skipped_reverts`, `investigation_missing`). Each revert entry needs `commit_sha`, `status` and
`revertPr`. An entry with `status: completed` counts as done.
`resolve_action_plan` runs the `scripts/validate_plan_files.py` under `resolved.shared_eng_path`
against those schemas before `execute_actions`; schema failures may be rewritten once, while an
invocation/tool failure skips execution without replacing the plan.

The skills own the details: the gates, the PR contract and the non-clean fallback are in the
revert skill, and every Slack post is in the
[notifications reference](../../skills/e2e-culprit-finder-orchestrator/references/notifications.md).
Notes that are not in a skill:

- A culprit whose revert was closed unmerged is left out of `revert_entries` and recorded in
  `skipped_reverts[]` as `previously_declined`.
- `notify` runs on every path, so it can post a degraded report if `resolve_action_plan` or
  `execute_actions` died.

Per-bucket scratch files (`failure-analysis.json`, `code-map.json`, `datadog-log-evidence.json`,
`infra.json`, `ranked.json`) live in `debug/<bucket_slug>/`, so parallel workers never overwrite
each other. They are not consumed contracts: `resolve_action_plan` reads only
`result-<bucket_slug>.json`.
