# Agentic Testing Handoff

The contract every stage follows to move files between stages, on every
platform. It names no platform: the coordinator resolves the platform's values
once and puts them in each child request.

Isolated children share no files with each other or with the coordinator's
disk. Every file a child hands to another stage goes through S3 under the
`resources_prefix` in its request, except the run's `test_plan.json` and seeded data
below. The coordinator derives `resources_prefix` from the platform file's
**S3 run prefix**: the run prefix plus `/resources`.

## Checkout

Setup writes the source once to `run.json`. Every Research, Build, Seed, and
Execute receives `run_id` and `run_context_uri`, then starts with:

```bash
export RUN_ID="<supplied run_id>"
RUN_CONTEXT_URI="<supplied run_context_uri>"
RUN_JSON="$(python3 "<workspace_root>/shared-eng/agentic-testing/scripts/setup_run.py" fetch --locator "$RUN_CONTEXT_URI")" \
  || { echo "checkout blocked"; exit 1; }
SOURCE_SHA="$(jq -r .source_sha "$RUN_JSON")"
[[ "$SOURCE_SHA" =~ ^[0-9a-f]{40}$ ]] || { echo "checkout blocked"; exit 1; }
git fetch origin "$SOURCE_SHA" && git checkout --quiet --detach "$SOURCE_SHA" \
  || { echo "checkout blocked"; exit 1; }
test "$(git rev-parse HEAD)" = "$SOURCE_SHA" \
  || { echo "checkout blocked"; exit 1; }
```

Use `source_branch` only to launch the child; always trust `source_sha`.
`checkout blocked` is a blocked stage result. PR contexts also keep `PR` and
`PR_HEAD_SHA == source_sha` for compatibility.

## Upload and download

```bash
H="<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py"
python3 "$H" upload "<resources_prefix>" <path> <local file or directory>
python3 "$H" download "<s3_uri>" <local> [--sha256 <hex>]
```

`upload` prints the `s3://` URI, plus SHA-256 and size for a file; return them in
`artifacts`. `download` fails on a SHA-256 mismatch and leaves no file behind.

Run `handoff.py` on Linux only. It refuses to run on a Mac, and it installs the
AWS CLI into `~/.local` when `aws` is missing. A stage that builds or tests on a
leased Mac pulls its files back to Linux first, as its own stage skill says.

## Run prefix

The run's plan and seeded data live one level up, outside `resources`, under the
run prefix (the `resources_prefix` without `/resources`). Each file has one
writer and is written once, so parallel stages never touch each other's:

- `run.json`, `<run prefix>/run.json`: the run context, uploaded by Setup. Every
  stage reads its values from it. Setup includes the source identity, run type,
  workspace, paths, and prefixes. `run_type` is `feature` for a run with feature
  inputs and `PR` for every other run: a PR, or a commit/branch. Fetch it as
  Checkout shows; failure blocks.
  [Run context](#run-context) lists the fields Setup derives.

- `test_plan.json`, the supplied `plan_uri`: the final `test_plan.json`, uploaded by
  the orchestrator after the `plan` Critique. Each scenario's `id` is its `scenario_id`.
- `<scenario_id>_seeded_scenario.json`: one per scenario that has a Seed,
  uploaded by that scenario's Seed, created or blocked. It is the scenario as
  `data-requester` returned it: the plan's `steps` rewritten with sign-in and
  `Use:` lines, each keeping its `expected_result` and dropping its
  `step_evidence` and `expected_result_evidence`, next to the plan's
  `setting_overrides` unchanged.
  Execute runs these steps, not the plan's:

```json
{
  "seeded_data_status": {
    "status": "created",
    "requester_status": "ready|ready_with_warnings|no_data_needed|failed",
    "requirements": [
      {
        "requirement": "<data-requester need, verbatim>",
        "status": "satisfied|deferred_to_execution|unsatisfied",
        "evidence": "request: <fields and values that met it>; template: <path in the recipe, or none>; read-back: <call> returned <key values>, or none"
      }
    ],
    "warnings": [],
    "capability_follow_up": "<data-requester's capability_follow_up, or null>",
    "reason": null,
    "blocked_by": "<blocked only: infra or data_seeder from verdict-semantics.md, else null>",
    "blocked_cause": "<blocked only: the Reasons key from verdict-semantics.md, else null>"
  },
  "scenario": {
    "id": "<scenario_id>",
    "setting_overrides": {},
    "steps": [
      {
        "step": "<data-requester's rewritten step, in order>",
        "expected_result": "<the plan step's expected_result, unchanged; a step Seed adds has none>"
      }
    ]
  },
  "seeded_data": {
    "accounts": [
      {
        "role": "retailer|brand",
        "email": "...",
        "password": "...",
        "token": "..."
      }
    ],
    "entities": [
      "<each entity data-requester reported, with its token and state>"
    ]
  },
  "created_at": "<ISO-8601 UTC>"
}
```

Seed writes each requirement's `evidence` from what it ran, so a later run can
repeat it: the request fields and values that met the requirement, the entity
template file's path in the recipe, and the read-back call with the key values
it returned. A requirement is `satisfied` only when a read-back proves it;
with no such read-back it is `deferred_to_execution`. `evidence` never holds a
password or a token; a call names each token by a placeholder for its entity.
When the seeding ran no template, `request:` holds the full call it ran and
`template:` is `none`. When reused data met the requirement, `request:` names
the reused entity and its needed state, and `read-back:` is the call that proved
that state.

- `<scenario_id>_seed_recipe/`: the recipe, uploaded by that scenario's Seed
  when its seeding ran a template, into the folder that holds its `seeded_uri`.
  It holds `data_template.json` and each entity template file it names, at the
  relative paths `data_template.json` names them by. It never holds the `.env`.
- `<scenario_id>_seed_recipe_reseed_<mode>/`: the recipe a Critique reseed
  uploads beside the first one, holding the same kinds of files, named by the
  `mode` of the verdict that drove it. The reseed's `template:` paths point into
  it. It never holds the `.env`.

Seed uploads each folder with `handoff.py upload-seed-recipe`, which picks
`<scenario_id>_seed_recipe_reseed_<mode>/` only when `seed_input.json`'s
`critique_verdict_uri` is set, takes `<mode>` from its `critique_mode`, never
from the seeded file's name, and refuses a folder that already exists, so a
recipe is never overwritten.

`test_plan.json` has this shape. Every field is filled, except the optional ones listed
after it; `discrepancies` is `[]` when there are none. The
Plan stage's writer script adds `generated_at` and `generation_duration_seconds`:

```json
{
  "schema_version": 1,
  "pr_number": "<PR, as a string; a PR run only>",
  "subject": "<run.json.subject; a feature run always, a PR run may leave it out>",
  "app": "<one of the platform's Apps>",
  "plan_summary": "<what changed, and how these scenarios cover it>",
  "discrepancies": [
    {
      "claim": "<what the PR description or the source says>",
      "code_does": "<what the diff or the code does instead>",
      "consequence": "<what a user sees, or null>"
    }
  ],
  "scenarios": [
    {
      "id": "<short_snake_case_label; it is the scenario_id>",
      "category": "happy_path|journey|regression|strings|boundary|branch|edge",
      "title": "<one line: the user-visible outcome under test>",
      "mutates": false,
      "data": [
        "<the account to sign in with, first, when the scenario signs in>",
        "<one plain-English sentence per further thing that must exist>"
      ],
      "setting_overrides": { "<setting key>": true },
      "entry_state": "<where the tester is standing when the steps begin>",
      "steps": [
        {
          "step": "<one thing to do>",
          "expected_result": "<what the tester sees after it, stated so a person could disagree>",
          "step_evidence": "<file:line or symbol, or a spec source, showing the step can be done>",
          "expected_result_evidence": "<file:line or symbol, or a spec source, showing the expected_result>"
        }
      ],
      "app": "<optional: one of the platform's Apps, when it differs from the plan's>",
      "required_apps": [
        "<optional, web only: each app Execute must serve, the scenario's own included>"
      ],
      "viewport": "<optional: desktop|mobile|tablet>",
      "viewport_dimensions": "<optional: <width>x<height>, such as 390x844>",
      "locale": "<optional: the language to run in, such as de_DE or pl_PL>",
      "country": "<optional, web only: the ISO 3166-1 alpha-3 country to run in, such as MEX>",
      "priority": "<optional: P0|P1|P2|P3>",
      "entry_route": "<optional: the path the tester opens first, such as /brand-portal/orders>",
      "blocked_reason": "<optional: why the run cannot reach this scenario>",
      "spec_case_ids": [
        "<optional: the test spec rows this scenario covers, in spec order>"
      ]
    }
  ],
  "coverage": [
    {
      "change": "<a pr_analysis.test_worthy_changes description, word for word>",
      "scenarios": ["<id of each scenario whose checks prove that outcome>"]
    }
  ]
}
```

A plan written without a PR analysis may leave `coverage` out.

An empty `data` (`[]`) means the scenario creates all it uses, such as signup: it gets
no Seed and no seeded-scenario file, and Execute runs the plan's steps, typing a
plausible value wherever one is open. An email must be a unique `@faire.com` address,
such as `retailer.test+<random digits>@faire.com` or `brand.test+<random digits>@faire.com`:
other domains are blocked, and a reused address sends a signup to the login screen.

The optional scenario fields are left out, never `null`, when they do not apply:

- A scenario's app is its own `app` when it has one, otherwise the plan's `app`.
  Every stage that picks an app, a Build, or a client for a scenario uses the
  scenario's app. A platform whose Plan writes one app per run never sets it.
- `required_apps` lists the apps whose pages the scenario opens, its own `app` included. Execute
  starts those and no others; without it, only the scenario's app.
- `viewport` and `viewport_dimensions` are the size Execute opens; with neither,
  Execute decides from the scenario. `viewport_dimensions` wins when both are set.
  A mobile driver lists the sizes it supports in its Gate (iOS: `mobile` and
  `tablet`, no dimensions); any other size is `blocked`, never run on another.
- `locale` is the locale Execute switches to before the first step. Only a platform
  whose Locales value names some sets it; without it, the app runs in its default
  language.
- `entry_route` is a path the tester opens directly before reaching `entry_state` by
  judgment, with no parameter or token in it. Only a platform whose Entry route value names one sets it; on the others,
  the tester reaches every screen through the app. On a platform whose Entry route is
  link only, it is the path of a link the app opens, and the link is under test: Execute
  reaches `entry_state` first, signed in unless the screen works logged out, then
  sends the app to the background and opens the link, which brings it back. The first check
  says where it lands, and the steps begin on the screen it opened.
- `steps` holds one object per step: its `step` text, one simple thing to do, its
  `expected_result`, the judged assertion, and the evidence behind each.
  `step_evidence` names the source showing the tester can do the step: the control,
  route, or flow it uses. `expected_result_evidence` names the source showing what
  the screen shows after it. Each is a file path and line or symbol, or a spec
  source: a `research.md` line, the PR description or a link to a specific PR
  comment, or a Figma, Slack, or Notion link, used when the step or result comes
  from stated intent rather than code. The writer script requires all four keys as
  non-empty strings on every step, blocked scenarios too, and does not check the
  evidence format. Execute judges each expected result and
  returns one row per step in `steps` of `test_run.json`. Each row has `step_number`
  (the first step is 1), `expected_result`, `verdict`, `evidence`, and `artifacts`.
  A plan has no `checks` or `step_results`: the writer script refuses them, and
  refuses a step that is a plain string.
- `spec_case_ids` lists the test spec rows a feature scenario covers (`B1`, or
  `<spec key>:<ID>` with more than one spec). Only a feature run sets it.
- `priority` ranks the scenario: `P0` is the smallest set that proves the main
  behavior. Without it, a scenario is unranked. A feature run has no merge gate, so it
  uses `P1` to `P3` only. Nothing orders by it yet.
- `blocked_reason` marks a scenario the run cannot reach. It gets no Seed and no
  Execute; its `test_run.json` row is `blocked` with this reason and every check
  `blocked`. A scenario is either run or blocked.

Upload either with `handoff.py upload "<run prefix>" <file name> <local file>`.

Each Critique reseed adds one more run-prefix file, written once:

- `<scenario_id>_seeded_scenario_critique_reseed_<mode>.json`: the second-try Seed
  file, written when `seed_input.json`'s `critique_verdict_uri` is set, with the
  same shape as `<scenario_id>_seeded_scenario.json`. `<mode>` is the verdict's
  `mode`, so one scenario can hold a `seed` and an `execute` reseed file.

## Run context

`setup_run.py init` writes `run.json` once. Besides the source identity, prefixes, and
the platform setup values, it derives:

- `subject`: the PR number; `branch-<slug>` of the source branch for a `PR` run with no
  PR number; or `feature-<slug>`. Metrics and reports label the run with it.
- `commits`: `{repository, sha}` entries. The first is the pinned source
  commit and equals `source_sha`. Unless the source is `Faire/backend`, Setup
  adds `Faire/backend`'s `main` SHA at run start, read with `git ls-remote`.
  Every stage that reads backend code reads it at that SHA. Setup leaves the
  entry out when it cannot read that SHA, and then no stage reads backend code.
- `feature`: a `feature` run's inputs, passed with `--set`; `feature_name` and
  `setting_names` are required. `build_feature` in `setup_run.py` validates them and fills
  the defaults.
  `slack_channel` (a channel id or lowercase name) and `slack_thread_urls`
  (message links) are optional, read-only research input, and are left out when not given.
- `critique_apply`: `true` or `false` from the same setup file, `false` when it
  is missing, and settable with `--set critique_apply=true`. When `false`,
  Critique still runs and its files are uploaded, but the orchestrator applies
  every decision as `accept`.
- `timeouts_minutes`: from `platforms/setup-feature.json` for a run with a `feature`
  object, and from `platforms/setup-pr.json` for every other run.

## Research

The Research stage's contract (`research.md`, `research.json`, and `pr_context.json`) is in
`agentic-testing/skills/agentic-testing-research/references/research-handoff.md`.

## Feature plan artifacts

A `feature` run's Plan also uploads, next to the plan, `plan/feature-test-manifest.json`
and, when a native client was researched, the native test bundles under
`plan/native/<client>/`. Web is the only client Execute runs: the bundles are generated
and uploaded for a native runner to read, never executed by this pipeline. The manifest
names each client's test file relative to `plan/`.

## Resources prefix

Paths: `research/`, `build/<artifact>`, `plan/`, `critique/`,
`execute/<scenario_id>/attempt-<n>/`, `report/`,
`metrics/<metric_instance_key>/`, and `pipeline/`. `<artifact>` is the
file your Build skill names (the platform file's **Build artifact**). Workers
cannot delete objects, so a new attempt uses a new `attempt-<n>` path. A failed
AWS identity, upload, or download returns your stage's blocked result, except a
download your stage says may be missing; Report needs only `test_plan.json`.

### Write-once paths

Each object has one writer and is written once.

| Path under `<resources_prefix>`                | Writer            | Notes                                                                   |
| ---------------------------------------------- | ----------------- | ----------------------------------------------------------------------- |
| `plan/draft_test_plan.json`                    | Plan              | The plan before Critique                                                |
| `execute/<id>/attempt-<n>/resolved.json`       | Execute           | The first attempt of each run                                           |
| `execute/<id>/attempt-<n>/result.json`         | Execute           | The final attempt of each run; `carry_passes.py` may write it once more |
| `execute/<id>/attempt-<n>/result.execute.json` | `carry_passes.py` | Execute's own rerun result, kept before a carried pass changes it       |
| `critique/plan_critique_verdict.json`          | Critique          | Verdict on the plan                                                     |
| `critique/<id>_seed_critique_verdict.json`     | Critique          | Verdict on a scenario's first Seed                                      |
| `critique/<id>_execute_critique_verdict.json`  | Critique          | Verdict on a scenario's first Execute, after any seed rerun             |

A rerun's `result.json` is the one object with two writers. When
`carry_passes.py` turns a carried row `pass`, it keeps Execute's file as
`result.execute.json` and writes the merged result in its place, once.

`<id>_seeded_scenario_critique_reseed_<mode>.json` goes under the [run prefix](#run-prefix), not
here.

Each `resolved.json` records where its run came from: `critique_verdict_uri`
(the verdict that drove a rerun, or `null`), `scenario_source` (`plan` or
`revised_scenario`), and `seeded_uri` (the seeded file it loaded, or `null`).
An `execute` verdict's rerun reads the `resolved.json` of the run it reviewed,
named by the `result.json` under `attempt-<prior_last_attempt>`. A verdict that
does not reseed loads that run's `seeded_uri`. A verdict with no
`revised_scenario` keeps the `revised_scenario` of that run's seed verdict.

### Critique output

Every `critique/*_critique_verdict.json` file has this shape:

```json
{
  "schema_version": 2,
  "mode": "plan|seed|execute",
  "scenario_id": "<id, or null for the plan>",
  "decision": "accept|relabel|patch_plan|reseed",
  "category": "valid_outcome|test_plan_mistake|execution_mistake|transient_seed_error|seed_mismatch|timing_or_capture|unclear_cause|invalid_check|genuine_block|defect",
  "rationale": "<evidence-backed explanation>",
  "needs_reseed": false,
  "prior_last_attempt": null,
  "revised_plan": null,
  "revised_scenario": null,
  "revised_result": null,
  "check_verdicts": [
    {
      "check_id": 1,
      "category": "<category>",
      "action": "keep|patch|reseed|drop|relabel",
      "rationale": "<one sentence>"
    }
  ],
  "carried_passes": [
    {
      "expected_result": "<the row's expected_result, word for word>",
      "frame_uri": "<s3 URI of critique/<scenario_id>/NN_label.frame.png>",
      "evidence": "<what the frame shows, with its t=<seconds>s timestamp>"
    }
  ],
  "discrepancies": [
    {
      "claim": "<what the PR description says>",
      "code_does": "<what the code does instead, with its file and line>",
      "consequence": "<what a user sees, or null>"
    }
  ],
  "suggested_skill_fix": [
    {
      "target_skill": "<the skill whose stage caused the problem>",
      "rule": "<the section or rule that stage broke>",
      "suggestion": "<one sentence>"
    }
  ]
}
```

A `patch_plan` embeds its fix: `revised_plan` is the whole revised plan in plan
mode, and `revised_scenario` the revised scenario in `seed` and `execute` mode;
both are `null` otherwise. No separate patch file is written.
`prior_last_attempt` is the Execute run's `last_attempt` in `execute` mode and
`null` otherwise. An `execute`-mode Critique rerun's first attempt is the
verdict's `prior_last_attempt` plus one; any other rerun starts at attempt 1.
`revised_result` is `null` unless `decision` is `relabel`; then it holds `status`,
`reason`, `blocked_by`, `message`, and `steps`.
`check_verdicts` is in `execute` mode only: one entry per `fail` or
`inconclusive` check, and per other check the critique changes, where
`check_id` is the row's 1-based place in the result's `steps`. The
`decision` and `category` derive from it: any `patch`, `drop`, or `reseed` makes
one rerun that carries them all, else any `relabel` makes a `relabel`, else
`accept`; `category` is the most severe entry category, `defect` first. A
`defect` entry is always `keep`, and only a `defect` entry keeps a `fail`.
Category `defect` is a defect in the PR's change, a subset of the defect
`agentic-testing/references/verdict-semantics.md` defines.
Category `unclear_cause` is allowed only on an `execute` `relabel` entry that
turns a `fail` check `inconclusive`. A `relabel` entry with category
`test_plan_mistake` or `seed_mismatch` also turns a `fail` check
`inconclusive`. The allowed decisions per mode and
the validation rules are in
`agentic-testing/skills/agentic-testing-critique/SKILL.md`.

`carried_passes` is optional, and a missing field means `[]`. Only an `execute`
`patch_plan` with `needs_reseed: false` may list entries, since new data may not
match the same check. Each entry is an `inconclusive` check a cut video frame
proved, with a `relabel` `check_verdicts` entry of category `timing_or_capture`.
`revised_scenario` keeps its `expected_result` word for word, and the patch
changes nothing but the steps after its `step_number`. Seed and Execute never
read it.
After a valid rerun, `scripts/carry_passes.py` turns each carried row the
rerun left `inconclusive` into `pass` with `source: critique`; Report never
reads `carried_passes`.

`discrepancies` is optional, `execute` only, and needs a `patch_plan`: one entry
per PR claim the code contradicts, in the plan's `discrepancies` shape. The
report adds them to the plan's list. `suggested_skill_fix` is `null` or a list
of skill notes, each `{target_skill, rule, suggestion}`; a single object is not
valid. A skill note never changes `decision`, `category` or
any check verdict, and a decision never counts on the skill being fixed.
`target_skill` is the folder name under `agentic-testing/skills/` of a stage the
mode reviews:

| Mode      | `target_skill`                                                                                         |
| --------- | ------------------------------------------------------------------------------------------------------ |
| `plan`    | `agentic-testing-test-case-generator`                                                                  |
| `seed`    | `agentic-testing-seed`                                                                                 |
| `execute` | `agentic-testing-execute-web`, `agentic-testing-execute-mobile`, `agentic-testing-test-case-generator` |
