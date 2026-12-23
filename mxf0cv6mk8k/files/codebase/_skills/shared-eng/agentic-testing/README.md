# Agentic testing

The parts of the agentic testing pipeline that are the same on every platform. Each platform repository (`Faire/android`, `Faire/ios`, `Faire/frontend`) keeps what depends on its own code: Plan, Build, and Execute.

Every agentic testing run on Android and iOS uses these files. The `agentic-testing` label on a pull request starts the agentic testing agent, which follows `skills/agentic-testing-orchestrator` with the platform file for the pull request's repository. Web is moving onto it stage by stage: the shared files for its Plan, Seed, Build, Execute, and Report are in place, and the frontend's coordinator switches to them next.

The agent runs from a workspace that holds this repository next to the platform repositories. Setup resolves that directory and the source context once and writes them to `run.json`. Every skill and platform file here names the directory as `<workspace_root>`, so agents reach these files at `<workspace_root>/shared-eng/agentic-testing/` and a platform's checkout at `<workspace_root>/<repo>`. Build, Seed, and Execute receive only `run_id` and `run_context_uri` for shared context, fetch `run.json`, and detach at its immutable `source_sha`. Which host environment variables Setup reads to find the run id and root is in `platforms/setup-pr.json` and `platforms/setup-feature.json`; nothing else here names a host.

For a PR trigger, Setup resolves the PR once and stores this source identity
(prefix and path fields omitted):

`run_type` is intentionally included because these are `run.json` examples;
`references/handoff.md` owns its semantics.

```json
{
  "run_id": "run-123",
  "repository": "Faire/frontend",
  "source_branch": "feature/payout-column",
  "source_sha": "0123456789abcdef0123456789abcdef01234567",
  "run_type": "PR",
  "run_context_uri": "s3://bucket/run-123/run.json",
  "PR": "4242",
  "PR_HEAD_SHA": "0123456789abcdef0123456789abcdef01234567"
}
```

Setup rejects the run when the trusted event SHA does not match the PR head it
resolves. `PR_HEAD_SHA` remains for Android and iOS compatibility and always
equals `source_sha`.

With no PR or source selector, Setup resolves `main`. An explicit branch or
benchmark uses its supplied branch and pinned SHA:

```json
{
  "run_id": "run-456",
  "repository": "Faire/frontend",
  "source_branch": "main",
  "source_sha": "89abcdef0123456789abcdef0123456789abcdef",
  "run_type": "PR",
  "run_context_uri": "s3://bucket/run-456/run.json"
}
```

Contexts without a PR number omit `PR` and `PR_HEAD_SHA`. `source_branch` may select the
checkout used to launch a child, but every stage trusts only `source_sha`.

Every context also carries `subject` and `commits[]`, and a feature run's `--set` inputs become
a `feature` object (`references/handoff.md`, Run context), including the optional read-only `slack_channel` and `slack_thread_urls`. Setup takes the stage time limits from
`platforms/setup-feature.json` for a run with a `feature` object and from
`platforms/setup-pr.json` for every other run.

The agent reads this repository's `main`, so a change here reaches live runs as soon as it merges. Run the unit tests, and try a pipeline change on a dummy pull request before merging it. The plan and the task breakdown: [Agentic Testing Consolidation](https://app.notion.com/p/faire/Agentic-Testing-Consolidation-40e2efb5c25a80e98531fa13e50f1fa2).

## Layout

```text
agentic-testing/
  platforms/   one file per platform: its values and rules
  references/  contracts every stage shares
  scripts/     shared scripts the pipeline calls
  skills/      shared skills agents follow by path
  tests/       unit tests
```

## Platform files

`platforms/<platform>.md` holds everything that differs per platform, in the same
four sections, so the shared skills never name a platform:

- **Values:** repository, checkout, S3 run prefix, Plan and Report skills, the
  Research, Build, Seed, Execute, and Group agents or stage skills, the Seed client and
  environment, and the Build artifact.
- **Host:** where the coordinator and each child may run.
- **Build:** which Builds to launch.
- **Execute inputs:** values Execute needs beyond the shared list.

A test checks that every platform file has every section and value, and that every
field the pipeline skill names exists.

`platforms/web.md` has the Plan, Seed, Build, Execute, and Report values and
sections. It names the Research, Build, Seed, Execute, and Group agents and, for hosts without
those agents, their stage skills. A test checks exactly what it has.

## Skills

- `skills/agentic-testing-orchestrator`: coordinates one pull request's run on any
  platform, with that platform's file: Setup, then a Research subagent, Plan, and the Build, Seed,
  and Execute subagents, then Report. Its metrics report `agent_version=unified`.
- `skills/agentic-testing-seed`: seeds one scenario's data through the
  `data-requester` skill, which also rewrites the steps Execute runs. It is
  platform-agnostic: the coordinator passes the platform file's **Client** and **Seed environment** in its
  request.
- `skills/agentic-testing-build-android` and `skills/agentic-testing-build-ios`: each
  platform's Build stage, moved here from its repository. They are not shared: each
  builds its own app, from its own checkout (`<workspace_root>/android` or
  `<workspace_root>/ios`), with that repository's tools.
- `skills/agentic-testing-execute-web`: runs one scenario's Execute stage on web. It starts the
  the scenario's `required_apps` with `scripts/setup_web.py` and drives a browser with the frontend's `agent-browser` helpers;
  `references/driver.md` says how to do each operation. Judging, attempt 2, and the Return object
  follow the same contract as mobile (`references/verdict-semantics.md`).
- `skills/agentic-testing-test-case-generator`: runs the Plan stage on any platform. The coordinator
  follows it as the platform file's **Plan skill**, from that platform's checkout. It checks out the
  pinned head, downloads the Research stage's `research.json` and `research.md` (checked with
  `write_research.py check`), loads the reference file for the run's `run_type` (`references/pr.md`
  holds how a PR's analysis becomes scenarios and what Plan adds to Gate, review, and upload;
  `references/feature.md` holds the same for a feature, including native bundles and the test-spec
  case ids), writes the scenarios (its Writing the plan section, shared by every run type), reviews
  them (against the research and, for a PR, `git diff`), and uploads the plan. It names no platform:
  the platform file's **Plan** section holds what differs (the apps, the PR context and plan folder
  commands, the plan file, the code search guide, and the theme; `references/skip-seeding.md` lists
  the logged-out reach by platform). `scripts/write_test_plan.py` saves the plan and stamps the
  timestamps Report reads.
- `skills/agentic-testing-research`: runs the Research stage for a run on any platform, as its own
  child subagent between Setup and the test case generator. It hands `research.md` and `research.json`
  to the generator through S3 only (`skills/agentic-testing-research/references/research-handoff.md`). Its `SKILL.md` is a
  dispatcher on the run type; for `PR` it follows `references/pr.md`, which decides whether a PR is
  testable through the app UI and, if so, what the plan needs, and keeps writing `pr_context.json`.
  For `feature` it follows `references/feature.md` (with `feature-figma.md`, `feature-loom.md`, `feature-slack.md`, and
  `feature-native.md`), which researches the feature's documents and cross-repository pull requests
  and checks them against the code; Linear and Slack are read only. The platform file's **Research skill** names
  this skill when it supports Research (web does). `scripts/write_research.py` projects a PR's
  `pr_analysis` onto `research.json` and checks the shape, and for a feature the extra fields and
  `research.md` headings. The method is shared; how to search each codebase
  (file types, callers, view state, how settings are declared and read) lives in the platform's
  **Code search guide**, `references/code-search-<platform>.md`.
- `skills/agentic-testing-execute-mobile`: runs one scenario's Execute stage on Android
  or iOS. `SKILL.md` holds what both share: the steps, how to judge each check against
  `references/verdict-semantics.md`, attempt 2, and the Return object. Each platform's
  driver in `drivers/` says how to run each step on its device (an Android emulator, or a
  simulator on a leased Namespace Mac), from its own checkout
  (`<workspace_root>/android` or `<workspace_root>/ios`).
- `skills/agentic-testing-check`: grades whether a PR needs agentic testing at all, and stamps a
  hidden search marker on the candidates. It is not a pipeline stage: Faire Review runs it, through
  each repo's `agentic-testing-check-<platform>` entrypoint skill.
- `skills/agentic-testing-report`: merges a run's results, renders, checks, and publishes
  the HTML report, on any platform, then follows the reference file for the run type: `references/pr.md`
  posts the PR comment; `references/feature.md` posts no PR comment and instead creates the Notion test
  doc, opens the `DO NOT MERGE` data-seeder pull request for failed tests, and returns the report URL and
  the owners to tag. It runs in the coordinator and reads only `test_plan.json`, the stage results, and
  their evidence (and `research.json` for a feature's owners).
- `skills/agentic-testing-group-failures`: groups a run's failures and blocked scenarios by root cause after
  Report publishes, as its own child on any platform, and uploads `group/failure-groups.json`
  (`skills/agentic-testing-group-failures/references/failure-groups.md`). It never changes the report or the
  run outcome, and it can regroup an archived run from a local `test_run.json`.
- `skills/agentic-testing-run-feedback`: the run's Slack messages. Setup opens
  one thread in the repository's progress channel (a feature run's is the Feature runs row, `#testing-party-bot`), mentioning the PR author or requester
  when it can, and every other stage replies once in that thread when it completes. A feature
  run with a `feature` object opens its thread with the Research message instead, tagging the
  `research.json` owners. It is the one place that sets each repository's channel and the message templates.

## References

- `references/handoff.md`: how stages move files through S3 on every platform: the
  child checkout, upload and download, and the run and resources paths. It names no
  platform; the coordinator resolves the platform's values into each child request.
- `references/verdict-semantics.md`: every agentic testing status (check verdicts,
  scenario statuses, stage results, outcomes) and how they propagate.
- `references/github-context.md`: interacting with GitHub. The agent makes every
  GitHub call, with `gh` or the GitHub MCP; the scripts make none.

## Scripts

- `scripts/handoff.py` uploads and downloads a run's files on S3.
  - `upload <run_prefix> <path> <local file or directory>`
  - `download <s3_uri> <local> [--sha256 <hex>]`
  - `check`: confirms the machine has AWS credentials.
  - Accepts the Android, iOS, and web run prefixes (`test-artifacts/android-PR_<PR>/…`, `test-artifacts/ios-PR_<PR>/…`, `test-artifacts/frontend/<run_id>/…`) and the report location (`test-artifacts/<PR>/<run_id>/results`).
  - A download is written to a temporary file and moved into place only after its SHA-256 matches. `--sha256` is refused for a directory download.
  - Installs AWS CLI v2 into `~/.local` when `aws` is missing, and never runs on a Mac.
- `scripts/pr_context.py` writes a run's `pr_context.json`, the PR facts Plan and Report read, for a platform whose own repository has no writer (web).
  - `write --repo <repo> --pr <PR> --sha <PR_HEAD_SHA>`: reads the PR from `pull.json` in the run directory (`references/github-context.md`), refuses when its head is no longer the pinned SHA, writes `<plan_dir>/pr_context.json` with `untrusted_fields` naming `pr_title` and `pr_body`, and prints the path.
  - `dir --repo <repo> --pr <PR>`: prints the run's `plan_dir` from `run.json`.
- `scripts/build_web.py` runs the web Build (affected apps only), and `scripts/setup_web.py` starts and stops the web server for one Execute's apps. Each script's docstring is its documentation: options, behavior, and output.
- Report scripts, used by `skills/agentic-testing-report` in this order:
  - `merge_test_run.py --run-json <run.json> --coordination <coordination file>` downloads every stage's results into `plan_dir` and writes `test_run.json` and the resolved `test_plan.json`, from each scenario's `scenarios.<scenario_id>` coordination entry.
  - `render_report.py <plan_dir>` writes the HTML report folder from `test_plan.json` and `test_run.json`.
  - `check_report.py <plan_dir> [--run-id <id> --metrics-dir <dir>]` checks the rows, statuses, and evidence copies; `--comment <file> --report-url <url> --sha <sha>` checks the PR comment.
  - `publish_report.py <plan_dir>` uploads the folder to `test-artifacts/<PR or feature-slug>/<run_id>/results/` with `handoff.py` and prints the URL.
  - `render_comment.py <plan_dir> --report-url <url> --sha <sha>` renders the PR comment.
- Group scripts, in `skills/agentic-testing-group-failures/scripts/` and used by that skill after Report publishes:
  - `failure_groups.py` builds and validates `failure-groups.json` (`skills/agentic-testing-group-failures/references/failure-groups.md`): `partition`, `link`, `key`, `bucket`, `agree`, `assign`, `verify`, `write` and `validate`.
  - `score_groups.py <gold.json> <failure-groups.json>... [--min-precision <p>]` scores grouping against a hand-labelled gold set: `tests/fixtures/oct17/`, which the Group skill was tuned on, and the untuned holdouts `tests/fixtures/nov12/` and `tests/fixtures/nov16/`.
  - `legacy_to_test_run.py <results_dir> <testCases.json> <out_dir>` converts a run from before the shared pipeline into `test_run.json`, marking timed-out tests with `blocked_by` `infra` and reason `timeout`. To regroup an archived run, download its `results/` folder with `handoff.py download`, convert it, and start the Group skill with `test_run_path` set to the converted `test_run.json`.
- `scripts/emit_results.py` emits Teardown's scenario metrics, `scripts/emit_groups.py` emits the Group stage's failure metrics, and `scripts/emit_critique_checks.py` emits each `execute` Critique's per-check metrics, as `skills/agentic-testing-orchestrator/references/metrics.md` says.
- `scripts/post_stop_comment.py <run.json> <coordination file>` renders the final PR comment Teardown posts when Report did not return `passed` (a skipped Plan, a stop, or the deadline), once per run, from the coordination file's `final_comment` entry. `skills/agentic-testing-run-feedback` says what that entry holds and what each exit code means.

## Tests

```bash
python3 -m unittest discover -s agentic-testing/tests
```

The tests use only the standard library. CI runs them on every pull request that touches this folder.
