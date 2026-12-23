# E2E Culprit Finder Metrics

The pipeline calls `faire metrics lifecycle`; the CLI owns the Datadog call and writes
`metrics.json` into the state directory. Skills never emit metrics. All metrics are best-effort:
run each `faire` command once, in the foreground, and prefix it with `timeout 30` when `timeout`
exists, so a stuck call cannot stall the run. If `faire` is missing or a call fails, carry on.
Never fail or retry the run over one.

Every command carries the same flags, so the `started` and `completed` of one instance pair into
a duration:

```bash
FLAGS=(
  --state-dir "<artifacts_path>/metrics"
  --tag mode=<mode> --tag repo_type=<repo_type> --tag failure_type=<failure_type>
)
```

| Metric                         | Events                   | Emitted at                                                                                                           |
| ------------------------------ | ------------------------ | -------------------------------------------------------------------------------------------------------------------- |
| `e2e_culprit_finder.run`       | `started`, `completed`   | `started` in `intake` once `resolved` exists; `completed` in `notify` on every path                                  |
| `e2e_culprit_finder.bucket`    | `generated`, `completed` | `generated` in `investigate`; `completed` in `resolve_action_plan`, or in `notify` for any bucket that is still open |
| `e2e_culprit_finder.revert_pr` | `opened`, `reused`       | in `execute_actions`, once for each revert PR opened or reused                                                       |

**Run.** `--instance-id pipeline`.

```bash
faire metrics lifecycle --event started --metric e2e_culprit_finder.run --instance-id pipeline "${FLAGS[@]}"
faire metrics lifecycle --event completed --metric e2e_culprit_finder.run --instance-id pipeline \
  --outcome <passed|failed|timed_out> [--reason <reason> --message "<detail>"] "${FLAGS[@]}"
```

The outcome says whether the pipeline did its job, not whether it found a culprit:

| Run result                                                                                   | `--outcome` | `--reason` and `--message`                   |
| -------------------------------------------------------------------------------------------- | ----------- | -------------------------------------------- |
| `notify` reported, whatever the verdict (`revert`, `re-jail`, `follow-up`, `recovered`, ...) | `passed`    | none                                         |
| A stage errored, or any bucket ended `incomplete`                                            | `failed`    | `execution_error` and the failing stage      |
| Production without the required tools or access                                              | `failed`    | `invalid_context` and the missing capability |
| The run's deadline expired                                                                   | `timed_out` | `execution_error` and the deadline           |

Always add `--message "action=<revert|re-jail|follow-up|none> planned_actions=<n> revert_prs=<n>"`,
where `action` is the strongest action in the run (`revert`, then `re-jail`, then `follow-up`,
else `none` for `recovered`, `no-real-failures` and `error`).

**Bucket.** `--scope-id <bucket_slug> --instance-id bucket:<bucket_slug>`, one pair per scoped
bucket. A `sandbox_startup` run has no buckets, so it emits no bucket metric.

```bash
faire metrics lifecycle --event generated --metric e2e_culprit_finder.bucket \
  --scope-id "<bucket_slug>" --instance-id "bucket:<bucket_slug>" "${FLAGS[@]}"
faire metrics lifecycle --event completed --metric e2e_culprit_finder.bucket \
  --scope-id "<bucket_slug>" --instance-id "bucket:<bucket_slug>" \
  --tag action=<revert|re-jail|follow-up|incomplete> [--message "<follow_up_reason or error>"] "${FLAGS[@]}"
```

`action` is the bucket's final action after critique and gates. A bucket with no valid result is
`incomplete`. A run that stops before `resolve_action_plan` leaves its buckets open; `notify`
completes each as `incomplete`, so every `generated` bucket has a `completed`. A run with
`started` and no `completed` means the run died, which is why `notify` emits on every path.

**Revert PR.** `--scope-id <commit_sha> --instance-id revert_pr:<commit_sha>`, once for each
revert entry whose PR `execute_actions` opens or reuses. There is one revert entry per distinct
culprit `commit_sha`, so a PR that covers several buckets counts once, and a `sandbox_startup` run,
which has no buckets, is covered too. Use the first 12 characters of the SHA. The message is the PR
URL, so the log has one line per PR.

```bash
faire metrics lifecycle --event <opened|reused> --metric e2e_culprit_finder.revert_pr \
  --scope-id "<commit_sha>" --instance-id "revert_pr:<commit_sha>" \
  --message "<PR URL>" "${FLAGS[@]}"
```

`bucket` `completed` with `action=revert` is the planned revert. It is emitted before any PR is
opened, so compare it with `revert_pr` to see planned reverts that never opened. The pipeline does
not emit whether a PR was later merged or closed. Keep credentials, tokens and other sensitive
values out of metrics.
