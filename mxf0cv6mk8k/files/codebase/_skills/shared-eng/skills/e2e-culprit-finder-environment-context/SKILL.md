---
name: e2e-culprit-finder-environment-context
description: >
  Investigates E2E environment state and infrastructure changes with affirmative evidence.
  Use when a main or smoke investigation needs its required infrastructure scan, or when
  deploy, settings or transport evidence suggests an environment cause.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: 7c5de432-008f-4bbe-a782-0c00f5b624eb
  version: 4
---

# E2E Environment Context (sandbox, pre-release and infra)

Part 1 is how the environment behaves. Part 2 is the infra scan and when a failure may be labeled
infra; its output is `infra.json`.

## Part 1. Environment facts

### Two environments, two settings regimes

- **Sandbox** (main / PR E2E suites): an ephemeral environment per run, with one fixed backend
  build for the whole run and **staging setting values**.
- **Pre-release** (smoke tests): **production setting values**, unless a setting is explicitly
  overridden for the run.

### Conductor campaign state

Conductor Campaign Configs in code are the source of truth; check their recent changes first.
Admin overrides persist independently of commits, so check active overrides only when configs
don't explain the behavior (inspect the screenshot/DOM, then Conductor Admin). A mismatch is
environment follow-up, not a revert. Do not disable `Show active campaigns`, and don't use Admin to
set up or revive campaigns for E2E validation. For campaign changes, read
`conductor-campaign-config` in the backend repo.

### Shared pre-release infrastructure

Pre-release and `staging2` share the `backend_prerel` datastore and lease table, so a deployment to
either can affect both. For smoke failures with database contention, replication errors or missing
newly-created entities, inspect `staging2` deploy timing and diffs alongside pre-release before
calling the failure infra or unrelated config churn.

### Backend and configuration suspects

For main / PR E2E, a backend suspect is a commit inside the bisect window. Infra candidates come
from the Part 2 scan.

For smoke, the runtime is pre-release. Production setting values don't mean every production
configuration deployment reaches it: platform-config or crafting-terraform changes explain a smoke
failure only when their path, overlay or policy explicitly reaches pre-release (or `staging2`).
Never blame production-only, sandbox-only or unrelated-environment churn.

An application commit deployed to a shared sibling is not config churn. If its diff explains the
mechanism in pre-release, it is a candidate even outside the smoke run's commit window.

### Environment consistency: test-code SHA must match app-build SHA

A run pins the app to one commit (the bisect target, `commit_sha` / `culpritFinder.badSha`) and
separately checks out the E2E test code. If the two differ, a spec can assert on behavior the
deployed app never had, so a line-number or behavior diagnosis is not trustworthy. That is a
tooling/environment defect. The mismatch alone does not identify a commit.
Use follow-up unless an opened tooling diff and rollout evidence prove a culprit under the normal revert gates.

- **App-build SHA:** confirm via the Buildkite build for that SHA or the sandbox deploy log.
- **Test-code SHA:** the commit the E2E job's runner checked out for _this_ run, read from that
  job's own Buildkite build (`run.buildUrl`), not a fresh checkout of `main`.

### What an environment runs

For a smoke run or a merged revert, find what each side (frontend and backend) runs in the
environment the failing run used (pre-release for smoke; `staging2` where a step asks).

**Release tool, if you have it.** For a merged PR, call `get_pr_deployment_state` (`environment`
`PRERELEASE_US_EAST_1`, or `STAGING_US_EAST_1` for `staging2`). For what a service runs now, call
`get_deployed_commit`. It may not know the service or pre-release ("couldn't find the currently
deployed sha"): then use the logs. The CI workflow has no release-tool tools.

**Logs.** Read the environment's own logs (`datadog:get_datadog_logs`).

- **Frontend:** the service named by the failing project's `e2e-target-app` tag in its
  `project.json` in `Faire/frontend` (`retailer-e2e` is `web-retailer-server`, `brand-portal-e2e`
  is `web-brand-server`, `admin-e2e` is `admin-server`). When `repo` is `all` or the project is
  unknown, read the target app of each failed project.
- **Backend:** the service the failing requests hit, named by the failing tests' error and the
  test-token logs (`e2e-culprit-finder-code-context`, "Request-level evidence").

For each service, filter its logs to the environment and read the version it reports: the image is
tagged with the commit SHA, and the first log line carrying that version bounds when it started.
Return the SHA and that time per service. No version or no logs in the window means `unknown`:
report the gap, never fall back to the latest `main` or the other repo's SHA.

## Part 2. Infra scan and the infra label

Infra means an environment or transport problem: the sandbox failing to provision, the app not
coming up, DNS / connection errors, 5xx before the app loads, or dependency timeouts. Infra
findings need affirmative evidence. A proven offending commit can lead to a revert through
the normal scoring, critique and safety gates. Without a proven commit, use follow-up.
"No code culprit found" and "high-skip bisect window" are data-quality
statements, not infra evidence. Infra escalation goes to the `infra-escalation` channel
([Slack channels](../e2e-culprit-finder-orchestrator/references/slack-channels.md)).

**Breadth is the strongest signal.** A real infra issue is widespread: the same signature across
many tests, suites, projects or locales in the same window. An isolated failure (siblings pass) is
a test-specific regression when retry-stable, intermittent when not.

### Always run the scan

Run the scan contract over `crafting-terraform` and `platform-config` on every investigation, even
with a clear code culprit. Label the run **infra** only with affirmative environment evidence.
For a blamed infrastructure commit, verify its diff and rollout timing. If a concrete High/Med
commit is proven and all gates pass, choose
`revert`; otherwise choose `follow-up` with reason `infra`. A repo
that could not be scanned goes in `repos_skipped` and the reason is `investigation-incomplete`, not
`regression-unlocalized`.

### Affirmative infra evidence

At least one positive signal:

- A transport/network signature: connection refused, DNS, `Target … closed`, 5xx from the
  app/sandbox host, or timeouts before the app loads.
- A `network_error` / `auth_or_permission` failure class that blocks the app from rendering,
  especially across many tests, projects or locales.
- A failure window pointing at sandbox, service, routing, auth, settings or test-infra instability
  with corroborating evidence (not just the absence of a culprit).
- A runtime error implying missing or stale externally-provisioned state (a DB row, seeded setting,
  DynamoDB data, settings snapshot) while the app's own consistency checks (migrations, schema
  version, config checksum) are clean. Diff the crafting-terraform config or script that feeds that
  state into the sandbox for the window; a change to _where_ data is sourced (a bucket or path
  swap, a version bump) rarely reads as related. A log-string contradiction alone is a hypothesis.
- The same built asset (by content hash) failing across unrelated commits, specs, locales or roles
  with a mixed transport symptom (404, `ERR_ABORTED`, `ERR_BLOCKED_BY_ORB`, DNS). Confirm first by
  diffing a failing and a passing run's `trace.zip` network waterfall: did batch-sibling requests
  succeed, is there timing data (an instant abort rules out a timeout race), is the asset oversized
  for its batch.

### Not infra (route to regression follow-up instead)

- No High/Med culprit after scoring, or a high-skip or sparse bisect window: widen the suspects or
  escalate.
- A single deterministic assertion, navigation or click timeout where the page rendered, or a
  same-signature failure on every run, attempt and build.
- Frontend harness or test-bundle drift, or a cross-repo ownership mismatch
  (`regression-unlocalized` unless there is separate transport evidence).
- Frontend commits changing E2E specs, page objects or helpers: harness regression evidence (a
  scoring candidate), not infra.
- A same-host route/state mismatch, or a 401/403 on an auxiliary request after the app rendered
  and navigated: symptom context only when route or settings evidence points at code.

When no code change explains a failure, run the request-level evidence step in
`e2e-culprit-finder-code-context`, then the scan. Label infra only on affirmative evidence;
otherwise record "no code culprit; request/infra evidence inconclusive" and route to human
follow-up with the Datadog and trace links.

### Repo access

Use, in order:

1. `resolved.infra_repo_paths.crafting_terraform` and `.platform_config` when they identify local
   git repositories.
2. A git checkout named `crafting-terraform` / `platform-configs` beside `<shared-eng>`, under
   `/workspace`, `$HOME/faire` or `$HOME`.
3. `gh api` for the window's commits and diffs.

Use a local checkout only when it contains the required commits; otherwise use `gh api`. Mark a
repo skipped only when all three access paths fail.

### Scan contract

1. Derive the failure window from the latest-green and current commit timestamps, padded -30 min /
   +5 min (fallback: last 24 hours). Prefer the interval from the affected project's last passing
   run to the first failing attempt, from test-tracker times.
2. Scan `crafting-terraform` and `platform-config`; record access failures in `repos_skipped`.
3. Rank changed paths to decide which diffs to open first. These points only order the reading
   and never decide a culprit or a revert: +50 service or sandbox name match; +30 E2E/test-infra
   scope; +20 global blast-radius path; +10 per distinct scope category hit. For smoke, rank only
   paths whose
   overlays, targets or policies reach pre-release or `staging2`; record the excluded ones but
   never name them as a cause.
4. Pool-resume lifecycle behavior (warm-pool reuse, "nothing to do") is outside this contract; say
   so in `summary`.
5. For smoke with a shared sibling, correlate recent sibling deployments with the window. Add a
   sibling commit to the candidates only when its diff explains the mechanism; otherwise report the
   timing as context.

### Output

Write compact findings to the caller's infra output path (the worker uses
`<artifacts_path>/debug/<bucket_slug>/infra.json`):

```json
{
  "status": "ok",
  "time_window": { "start": "...", "end": "..." },
  "repos_scanned": ["crafting-terraform", "platform-config"],
  "repos_skipped": [],
  "suspects": [],
  "reverts": [{ "original": "suspect sha or PR URL", "revertPr": null }],
  "summary": "plain-English findings"
}
```

Keep `revertPr` null.
