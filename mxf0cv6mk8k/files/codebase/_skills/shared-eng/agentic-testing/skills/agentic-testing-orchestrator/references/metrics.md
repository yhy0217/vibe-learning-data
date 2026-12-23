# Agentic Testing Metrics

The pipeline calls `faire metrics lifecycle`. The CLI owns the Datadog call and
writes `metrics.json` to the supplied state directory. The Pipeline emits every
metric; Research, Build, Plan, Seed, Execute, and Report return their terminal result to it.
Read `agentic-testing/references/verdict-semantics.md` in full before selecting
or emitting any status. It is the canonical status contract; this file only maps
those values onto lifecycle commands.

## Flags

Every command, for every metric below, carries exactly these flags. Run it from
the platform file's **Checkout**:

```bash
eval "$(python3 "<workspace_root>/shared-eng/agentic-testing/scripts/setup_run.py" env)"
RUN_JSON="$RUN_DIR/run.json"
METRICS_STATE_DIR="$RUN_DIR/metrics"

FLAGS=(
  --state-dir "$METRICS_STATE_DIR"
  --tag repo=<repo tag> --tag agent_version=unified
  --tag run_type="$(jq -r .run_type "$RUN_JSON")"
  --tag run_id="$(jq -r .run_id "$RUN_JSON")"
  --tag pr_number="$(jq -r '.PR // "N/A"' "$RUN_JSON")"
  --tag subject="$(jq -r '.subject // "N/A"' "$RUN_JSON")"
  --attribute commit_sha="$(jq -r .source_sha "$RUN_JSON")"
)
```

`<repo tag>` is the platform file's **Repository** without `Faire/`.
`run_type` keeps the `PR` and `feature` values `run.json` holds, and `pr_number` is `N/A`
on a run with no PR. `subject` is what the run is about: the PR number on a `PR` run and
`feature-<slug>` on a `feature` run, so dashboards group any run by it.
`agent_version=unified` tells runs through this shared pipeline apart from runs
through platform pipeline skills. Rebuild `FLAGS` from `run.json` before each
emit because shell variables do not survive between turns.
The `started` and `completed` of one instance must carry the same
`--state-dir`, tags, and attributes so they pair into a duration.

`setup_run.py init` saves the CLI's output line, which names the `metrics.json`
it wrote for `run.started`, in `$RUN_DIR/.run-started`. Check that the `run_id`
in that `metrics.json` equals `run_id` before emitting anything else. Datadog
events cannot be retracted.

## Events

- `agentic_testing.run.started` and `agentic_testing.run.completed`
- `agentic_testing.stage.started` and `agentic_testing.stage.completed`
- `agentic_testing.scenario.generated`, `.started`, and `.completed`
- `agentic_testing.failure.completed`, one per member of `failure-groups.json`
- `agentic_testing.critique_check.completed`, one per `check_verdicts` entry of an
  `execute` Critique verdict

Every event uses `FLAGS`. Scenario events add `scenario_id`; scenario
completion adds `status`. Seed and Execute stages add `scenario_id`. The CLI
adds `metric_instance_id`.

A stage or run outcome goes in `--outcome`; a scenario status goes in
`--tag status`.

## Run lifecycle

`setup_run.py init` emits `agentic_testing.run.started` with instance ID
`pipeline` and exactly the `FLAGS` above once it has uploaded `run.json`. Never
emit it by hand: a rerun of `init` does not emit it twice. When `faire` is
missing or fails, `init` warns on stderr and Setup still succeeds; the run then
has no `run.started`, and Teardown emits no `run.completed`.
Teardown emits `agentic_testing.run.completed` with the same instance ID and
`--outcome <outcome>`. Datadog pairs the two into `agentic_testing.run.duration`.
Teardown runs after every Report outcome and after every controlled stop or
deadline, so every run that emitted `started` emits `completed`. The duration is
elapsed wall-clock time, not the sum of parallel stage durations. Never reset or
delete the state directory between the two calls, and do not backfill historical
runs: the CLI timestamps each event at invocation.

```bash
faire metrics lifecycle \
  --event completed \
  --metric agentic_testing.run \
  --instance-id pipeline \
  --outcome <outcome> \
  "${FLAGS[@]}"
```

The run outcome says whether the pipeline finished its job; a scenario that
failed its checks does not make the run `failed`:

| Run result                                                                               | `--outcome` | `--reason` and `--message`                                                                 |
| ---------------------------------------------------------------------------------------- | ----------- | ------------------------------------------------------------------------------------------ |
| Report reached a terminal result, whatever the scenarios found or Group returned         | `passed`    | none                                                                                       |
| Plan `skipped`: the source is not testable                                               | `passed`    | `skipped` and Plan's `reason`                                                              |
| A stage stopped the run: blocked, errored, or timed-out Research, Plan, Build, or Report | `failed`    | `invalid_context`, `output_missing`, or `execution_error`, and the stage's gate or failure |
| The overall deadline expired before Report reached a terminal result                     | `timed_out` | `execution_error` and the deadline                                                         |

Setup and Teardown emit only the run lifecycle, never a stage event.

## Stage lifecycle

Emit `started` immediately before running an inline stage or launching a child,
and `completed` when the stage returns or the child produces a terminal result:

```bash
faire metrics lifecycle \
  --event started \
  --metric agentic_testing.stage \
  --scope-id "<stage_slug>" \
  --instance-id "<metric_instance_id>" \
  "${FLAGS[@]}"
```

`completed` repeats the same scope, instance, and flags, plus
`--outcome "<outcome>"`. On `failed` or `timed_out`, also add `--reason` and
`--message`, as Outcomes says. For Seed and Execute add
`--tag scenario_id="<scenario_id>"` to both commands.

Stage slugs: `research`, `build`, `plan`, `seed`, `execute`, `report`, `group_failures`, plus the isolated `critique`, `seed_rerun`, and `execute_rerun`. Setup and Teardown
are not stages. Instance IDs identify actual invocations: `seed:<scenario_id>`,
`execute:<scenario_id>`, `build:<app>` (`build` for a Build that covers every
app); the other stages are singletons named after the stage (`research`, `plan`,
`report`). Build and Research `started` are when their child launches; their
`completed` is the child's result. Research is never a scenario event: it has no
`scenario_id`.

### Critique and rerun stages

Critique and its reruns use their own slugs, so the `seed` and `execute`
dashboards are not skewed by second tries:

| Stage           | `--scope-id`    | `--instance-id`                                                   |
| --------------- | --------------- | ----------------------------------------------------------------- |
| `critique`      | `critique`      | `critique:plan`, `critique:seed:<id>`, or `critique:execute:<id>` |
| `seed_rerun`    | `seed_rerun`    | `seed_rerun:seed:<id>` or `seed_rerun:execute:<id>`               |
| `execute_rerun` | `execute_rerun` | `execute_rerun:execute:<id>`                                      |

- **Rerun instance id.** Does a rerun stage need an instance id? If yes, write
  `<slug>:<mode>:<scenario_id>`, with the `mode` of the verdict that drove it,
  so a scenario's `seed` and `execute` reruns never share one.
- `started` and `completed` carry identical tags so `stage.duration` pairs: for
  `critique` the `mode` tag (`plan`, `seed`, or `execute`) plus `scenario_id` for
  seed and execute; for a rerun, the driving verdict's `mode`, `scenario_id`, and
  `--tag trigger=critique`.
- A `critique` `stage.completed` is exactly the `lifecycle_args` that
  `check_critique_verdict.py` prints, plus the run's flags, as `critique-rerun.md`
  "Verdict check" says. Never assemble its outcome, reason, tags, or message by
  hand. `decision` is on `completed` only, since `started` comes before the verdict.
- A valid verdict's `reason` is Critique's category for the scenario, the most
  severe of its check categories. It is not the cause of `decision`.
- A rerun stage's `--outcome` follows its result like `seed` and `execute`.
- **`execute_rerun` after Carried passes.** Did `Execute (rerun)` return a valid
  result? If yes, emit its `completed` after `carry_passes.py`, from the merged
  result, as `critique-rerun.md` says. The first `execute` stage still uses
  Execute's own result, since Critique has not run yet.
- **First Execute after a reseed.** Did a `seed` verdict launch this Execute
  after its `Seed (rerun)`? If yes, it is the scenario's first Execute: emit it
  as `execute` with instance `execute:<scenario_id>`, never as `execute_rerun`.

## Scenario lifecycle

When Plan passes, emit one `generated` event for each planned scenario, before
launching any Seed, and record it in that scenario's coordination-file entry so
it is never emitted twice:

```bash
faire metrics lifecycle \
  --event generated \
  --metric agentic_testing.scenario \
  --scope-id "<scenario_id>" \
  --instance-id "scenario:<scenario_id>" \
  --tag scenario_id="<scenario_id>" \
  "${FLAGS[@]}"
```

`generated` is the only scenario event an agent emits. A scenario's `completed` is
emitted once, in Teardown, by `scripts/emit_results.py` from its row in
`test_run.json` (see "Scenario results"), with `--tag status="<status>"`, no
`--outcome`, and, when it is failed, blocked, timed out, or inconclusive, `--reason`
and `--message` as Outcomes says. There is no scenario `started`, so a scenario has no
duration of its own; its Execute stage has one.

| What happened                                                         | `status` tag   |
| --------------------------------------------------------------------- | -------------- |
| Every check passed                                                    | `passed`       |
| A check failed                                                        | `failed`       |
| No check failed, one or more could not be judged                      | `inconclusive` |
| Never judged: Seed did not create its data, no Execute result, a stop | `blocked`      |
| A timeout stopped its Seed or Execute, including the overall deadline | `timed_out`    |

The `status` tag is the scenario status from
`agentic-testing/references/verdict-semantics.md` (or `timed_out`), so the
dashboard can tell a blocked or inconclusive scenario from a failed one. Record each
`generated` in the scenario's coordination-file entry. Stage and scenario events are
separate metrics.

## Outcomes

`--outcome` accepts only `passed`, `failed`, and `timed_out`. The mapping from a
stage result or scenario status to one of them is defined once, in
`agentic-testing/references/verdict-semantics.md` under "Outcomes". Do not
restate it here.

- A stage's `--outcome` is its mapped stage result. A skipped stage is `passed`,
  with `--message` saying why it was unnecessary and no `--reason`.
- An Execute stage's `--outcome` is its scenario's outcome, so an unsuccessful
  scenario makes its Execute `failed`. The scenario completion emitted by `emit_results.py`
  carries no `--outcome`, as the Scenario lifecycle table says.
- A stage completion adds `--reason` and `--message` on `failed` or `timed_out`.
- **Stage reason for a scenario result.** Did a Seed, Execute, or rerun stage
  return a valid result that is not `passed`? If yes, its `--reason` is that
  scenario's reason from verdict-semantics.md "Reasons": `criteria_not_met` for
  an Execute with a failed check, and `seed_failed` or `missing_capability` for a
  blocked Seed. `invalid_context`, `output_missing`, and `execution_error` are
  only for a stage that returned no valid result.
- `emit_results.py` adds to a scenario completion that did not pass `--reason` (its fixed reason, or the
  row's `reason`; see verdict-semantics.md "Reasons") and `--message` (its
  `message`, or a failed scenario's first failed
  check). A blocked one that did not time out also adds `--tag blocked_by`. `--reason` and `blocked_by` are
  metric tags; `--message` is high cardinality, so it is a log attribute only.

## Scenario results

In Teardown, after every Report outcome and every controlled stop, run one script that
emits a result for every planned scenario: its row in `test_run.json`; when Report wrote
none, its Execute `result.json` at `$PLAN_DIR/run/<scenario_id>/result.json`; or else an
infra block. When Report did not run, first download each scenario's recorded
`execute_result_uri` there, once, and keep going when it fails. A `blocked` row with reason `timeout` is emitted as `timed_out`.
No scenario can be skipped and no agent runs a per-scenario command for it:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/emit_results.py" \
  "$PLAN_DIR" --run-json "$RUN_JSON" --repo <repo tag> --state-dir "$METRICS_STATE_DIR"
```

It emits `agentic_testing.scenario.completed` once per scenario and uploads each
`metrics.json` it wrote to `<resources_prefix>/metrics/<key>/metrics.json` with
`handoff.py`, as Artifacts says, so the receipts are in S3 like every other event's. Its tags are
`status`, `reached`, `critique_seed`, `critique_execute`, and, for a blocked scenario,
`blocked_by`. `critique_seed` and `critique_execute` are always sent: each is the
decision the orchestrator applied to that stage, from the row's `critique_decisions`,
so `accept` when Critique failed open, or `none` when that stage had no Critique.
Their values are `accept`, `relabel`, `patch_plan`, `reseed`, or `none`. `--reason` carries the
reason from verdict-semantics.md "Reasons", and `--message` the free text, which stays
a log attribute. A run stopped before Report has no rows for scenarios Report had not
merged, and they are reported as infra blocks. `reached` is the furthest stage the scenario got to:

| `reached` | The scenario                                                                                                                |
| --------- | --------------------------------------------------------------------------------------------------------------------------- |
| `plan`    | was planned and stopped before Seed: `setup`, `build_failed`, a missing build, or `unreachable` for a scenario Plan blocked |
| `seed`    | stopped in Seed: `missing_capability` or `seed_failed`                                                                      |
| `execute` | reached Execute, whatever it found, including `unreachable` there; a timeout counts here because it names no stage          |

Keep `STOPPED_AT_PLAN` and `STOPPED_AT_SEED` in `scripts/emit_results.py` in step with
this table. `unreachable` is the one reason that does not decide `reached` alone: it is
`plan` when the scenario's entry in `test_plan.json` has a `blocked_reason`, else `execute`. A missing `faire` or a failed call is a warning, never a failed run.

## Failure groups

In the Group stage, right after its `completed` stage event and only when Group returned
`completed`, download the `failure-groups.json` in Group's `artifacts` and run one script that
emits a result for every failing check and blocked scenario the file places:

```bash
H="<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py"
python3 "$H" download "<failure-groups.json URI>" "$RUN_DIR/group/failure-groups.json"
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/emit_groups.py" \
  "$RUN_DIR/group/failure-groups.json" --test-run "$PLAN_DIR/test_run.json" \
  --run-json "$RUN_JSON" --repo <repo tag> --state-dir "$METRICS_STATE_DIR"
```

It emits `agentic_testing.failure.completed` once per member, with scope `group_kind` and
instance ID `failure:<scenario_id>:<check_id>` (`blocked` for a blocked scenario), and uploads
each `metrics.json` it wrote as Artifacts says. A blocked, errored, or timed-out Group emits
nothing here; its stage event already records it. Each event adds these tags to the run's:

| Tag              | Value                                                                                                                                          |
| ---------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| `group_kind`     | `product`, `setup`, or `excluded`                                                                                                              |
| `group_id`       | The group's `id`; none on an excluded check                                                                                                    |
| `lead`           | `true` on the first member of each product and setup group, so counting leads counts groups                                                    |
| `confirmed`      | `true` on every member of a product group with a `confirmed_defect` check, so counting confirmed leads counts confirmed defects                |
| `tier`           | A product group's `tier`                                                                                                                       |
| `classification` | A product member's latest `failure_reviews` classification (`unconfirmed` when it has none, none for a blocked member), or an excluded check's |
| `blocked_by`     | A setup group's `blocked_by`; none on a timeout                                                                                                |

A setup member also carries `--reason` with its group's reason, and a product member carries the
group's `defect` as `--message`, which stays a log attribute. A missing file or `faire`, or a
failed call, is a warning, never a failed run.

## Critique checks

Right after an `execute` Critique's `critique` `stage.completed`, and only when
`check_critique_verdict.py` printed `emit_critique_checks: true`, run one script on the
`verdict_path` it printed, which emits a result for each entry of its `check_verdicts`:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/emit_critique_checks.py" \
  "<verdict_path>" \
  --run-json "$RUN_JSON" --repo <repo tag> --state-dir "$METRICS_STATE_DIR"
```

It emits `agentic_testing.critique_check.completed` once per entry, with scope `execute` and
instance ID `critique_check:execute:<scenario_id>:<check_id>`, and uploads each
`metrics.json` it wrote as Artifacts says. A `plan` or `seed` verdict has no `check_verdicts`
and emits nothing. Each event adds these tags to the run's:

| Tag           | Value                                                              |
| ------------- | ------------------------------------------------------------------ |
| `mode`        | `execute`                                                          |
| `scenario_id` | The verdict's `scenario_id`                                        |
| `check_id`    | The entry's `check_id`, the row's 1-based place in its `steps`     |
| `category`    | The entry's `category`, such as `defect` or `test_plan_mistake`    |
| `action`      | The entry's `action`: `keep`, `patch`, `reseed`, `drop`, `relabel` |

Dashboards count these events grouped by `category` to see why checks fail or go
inconclusive, and by `category` and `action` to see what Critique did with each. A missing
file or `faire`, or a failed call, is a warning, never a failed run.

## Artifacts

The CLI's `metrics.json` is the lifecycle artifact. After each `completed`
event, upload it to
`<resources_prefix>/metrics/<metric_instance_key>/metrics.json` (the CLI prints
the path; its directory name is the key) with the shared `handoff.py`, and
return its URI with its checksum. Do not aggregate or create a
`run-metrics.json` replacement. Keep credentials, tokens, and other sensitive
values out of metrics.
