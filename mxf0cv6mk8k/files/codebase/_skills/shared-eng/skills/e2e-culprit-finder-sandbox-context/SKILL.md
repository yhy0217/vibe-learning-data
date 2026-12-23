---
name: e2e-culprit-finder-sandbox-context
description: >
  Investigates an E2E sandbox startup failure and its likely introducing change.
  Use when intake returns failure_type: sandbox_startup with a named sandbox; not for
  failures from tests that ran.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: 3f8d6b52-91c4-4a7e-b2d5-6c0e4a1f7d93
  version: 6
---

# E2E Sandbox Startup Context

A sandbox that never became ready has no test, no bucket and no Test Tracker run. This skill is
the investigate stage for it: one in-process investigation that writes one finding to
`<artifacts_path>/investigation-result.json`, per `contracts/investigation-result.schema.json`.
Slack posts are defined only in the orchestrator's
[notifications reference](../e2e-culprit-finder-orchestrator/references/notifications.md).

Inputs, from intake (`workflow`): `sandbox_id`, `heartbeat` (a Sandman payload), `datadog_logs_url`
and `trigger_from` (the Buildkite build that failed to get a sandbox). Without `sandbox_id`, write a
`follow-up` / `investigation-incomplete` finding that says so.

## Evidence, in priority order

1. `heartbeat`: failed services (`payload.probes`) and their versions
   (`payload.versions.services`). Its `created_at` (else `payload.lifecycle.last_updated_at`)
   scopes the window under "What changed?".
2. Deploy logs in S3. Look here first, with the `aws` CLI (bucket `faire-us-east-1-crafting-logs`).
   The namespace is `faire-sandbox-<sandbox_id>`; if it has no logs, try
   `faire-sandbox-<sandbox_name>-<sandbox_id>`.

   ```bash
   aws s3 ls s3://faire-us-east-1-crafting-logs/deploy-logs/<namespace>/
   aws s3 ls --recursive s3://faire-us-east-1-crafting-logs/terraform-logs/error/<namespace>/
   aws s3 cp s3://faire-us-east-1-crafting-logs/<key> <artifacts_path>/deploy-log/<file>
   ```

   - Download the 3 newest `*_terraform.*.log` files and the 5 newest `deploy*.log` files.
   - No files in either namespace, or `aws` fails or is missing: record that gap in `evidence`,
     go to Datadog, and do not retry.

   Read the terraform logs first: the real stack trace, stronger than Datadog because a deploy
   that never finishes may emit no runtime log line. They can be multiple MB of noise:
   `grep -in "error" <file>` and read about 10 lines around each match, not just "failed with exit
   code 1". Check more than one terraform log per namespace; per-service and `common` files can
   differ. Then read the deploy logs (deploy.sh narration: `RESUMING_FROM_POOL`, retries) in full.

3. Datadog logs for the namespace (`env:crafting kube_namespace:faire-sandbox-<sandbox_id>`, or
   `datadog_logs_url`) in the window. Zero results alone do not prove pods never started:
   confirm startup state with the heartbeat and deploy logs. A dependent probe whose upstream was
   never deployed can surface a raw `SSLCertVerificationError` or connection-refused; treat that in
   1 or 3 as unconfirmed until the terraform or deploy logs show the upstream's own deploy failed.

A failed fetch or query is a gap to record in `evidence`, never a guess.

## Investigation flow

A commit is the culprit only when its diff explains the failure. An incident can identify the
same offending commit; verify its diff rather than treating the incident as a separate cause.
Work in order. `action_type: "revert"` only for a concrete High/Med commit;
everything else (unknown repo, no proven commit, or an incident without a proven commit) is `"follow-up"`, because a
startup failure has no test to re-jail.

### 1. Reproducing, or a one-off?

Check other `faire-sandbox-*` namespaces (`datadog:get_datadog_logs`) and sibling E2E pipelines
(Buildkite builds in the same window across `e2e-*` slugs) for the same failed services or error
class, whatever the repo or commit. List builds with `Buildkite:list_builds` in the Lead Agent
runtime and `buildkite:get_pipeline_build_status` in CI. Several unrelated sandboxes failing
identically suggest a shared cause, which can still be one infrastructure commit; verify its diff
and rollout. One sandbox with many failed datastores is not a cross-sandbox pattern.

For the aggregate view, read the E2E lease outcomes and `cs create` attempts in
[lease outcomes](references/lease-outcomes.md). A high share of failed leases (more than half in the
last 30 minutes, with at least 6) only suggests a shared cause: confirm the same failed services or
error class across those sandboxes, then verify a candidate commit's diff in step 3.

### 2. Known incident?

Where your runtime can read Slack, search for the failing services plus "incident" or "pagerduty",
including the owning team's oncall-alerts channel and the `infra-escalation` channel
([channel IDs](../e2e-culprit-finder-orchestrator/references/slack-channels.md)). Without a Slack read tool (the CI
workflow has none) the check was not done: say so in `evidence`, never "no incident". Per
`e2e-culprit-finder-environment-context` ("Affirmative infra evidence"), "no code culprit" is never
infra evidence; you need a positive signal such as `ImagePullBackOff` / `ErrImagePull` or a registry
or image-cache 5xx (Kuik `kube-image-keeper`, OCIR).

A resolved incident, or a cross-sandbox match, can explain the failure without identifying a commit.
In that case, set `suspected_change.repo: "unknown"`, `sha: null`, `confidence: "unknown"`,
cite the incident or sandboxes (link or ID, resolution time) in `evidence`, name no commit, and
write `root_cause` as one sentence (for example `"Registry cache 5xx during window, resolved at
<time>"`).
If the incident names a candidate commit, verify it in step 3; the incident link alone is not proof.

### 3. What changed?

If 1-2 do not explain it, or identify a candidate commit: scope the window to the heartbeat timestamp `-30m` / `+5m` (else the
last 24h) and check backend, frontend, `crafting-terraform` and `platform-config`
(`e2e-culprit-finder-environment-context`, "Repo access"). `suspected_change.repo` is one enum
value: `frontend`, `backend`, `crafting-terraform`, `platform-config` or `unknown`, never joined.
Name `crafting-terraform` or `platform-config` only when a diff you opened explains the failure (a
log-string match is a hypothesis). `confidence` is `"unknown"` whenever `sha` is `null`.

Classify `buildkite_cross_repo_signal` from sibling pipeline health: frontend-only suspects
frontend; backend-only, backend; both-shared, `platform-config` or `crafting-terraform` unless logs
localize to one app repo; unknown, do not guess. If failed service versions point at one frontend
SHA shared across several `web-*` services, inspect it first, but call it the culprit only when its
diff explains the logs. Pool-resume behavior (`RESUMING_FROM_POOL` then "nothing to do") is out of
scope: say so.

Recovery is not this skill's job: `resolve_action_plan` applies the "Recovery" gate in
`e2e-culprit-finder-revert` before any revert PR opens.

## Confidence

No cross-test correlation exists for a single sandbox: calibrate from evidence strength.

- **High**: a terraform stack trace names the failing resource or mechanism AND a diff you opened
  in the suspected commit explains it (renamed or removed resource, bad image tag, changed value
  matching the log).
- **Med**: the same direct terraform evidence but the diff only plausibly explains it, or the only
  corroboration is deploy.sh's narration.
- **Low**: everything else: a bare `grep -i error` hit, a log string or commit description that
  only sounds related, Datadog-only evidence, or any `crafting-terraform` / `platform-config`
  suspicion without an opened diff. Low is never revert-eligible (`follow-up`).

## Output

Write `<artifacts_path>/investigation-result.json` on every path, including `follow-up`:
`action_type` (`revert` or `follow-up`), `failure_class: "infra"`, `follow_up_reason` when
`follow-up` (`infra` for an incident or infra change, else `inconclusive` or
`investigation-incomplete`; see `contracts/verdicts.md`), `confidence` (`High`, `Med`, `Low`,
`unknown`), `suspected_change` (`repo`, `sha`, `author`), `root_cause`, `evidence` (short bullets,
for example `"faire-web: ImagePullBackOff, evidence: <link>"`), `buildkite_cross_repo_signal` and
`failed_services` (service-name strings). There is no `test_tracker_run_id`.

`critique_culprit_verdict` critiques a High/Med revert as for any bucket.
`resolve_action_plan` builds the plan from this file
(`e2e-culprit-finder-revert`, "resolve_action_plan"): it links the triggering Buildkite build and allows
`crafting-terraform` and `platform-config` as revert repos.
