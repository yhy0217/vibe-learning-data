---
name: e2e-culprit-finder-evidence-scoring
description: >
  Ranks culprit commits, determines revert eligibility and critiques High/Med findings.
  Use when an investigation has commit diffs and failure evidence, or when the orchestrator
  reaches critique_culprit_verdict.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: 8c2d1f06-1a4b-4e2c-9f7a-2b6d5c9e0a31
  version: 7
---

# E2E Evidence Scoring

Rank the commits in the failure window and decide whether one can be reverted. Base the ranking on
the failure mechanism and the diffs. Never use point totals, numeric thresholds, file path, code
area, change type or failure type as a gate.

## Inputs

- `code-map.json`: each test's `suspects` (tier 1) and `dependencies` (tier 2).
- `failure-buckets.json` and the failure artifacts.
- The commits in the window with their files and timestamps: `commitHistory` from
  `e2e:fetch_test_bisect_context`, plus `git log`.
- `datadog-log-evidence.json`, when present. It supports a ranking but never justifies a revert on
  its own. Use its `service`, `error_class` and `dependency_log_evidence[]` for the log-correlation
  signal.
- If you only have a commit investigation file: rank from the diffs it inspected. Keep any
  concrete SHA marked `CULPRIT` or `likely` at its confidence unless contradicted, then apply
  "Eligibility".

## Mechanism first

Before ruling out any commit:

1. Write the expected vs actual state, and the code path that could produce it.
2. For each plausible commit, say why its diff could or could not cause it. Include `skip` commits:
   a `skip` CI status is not evidence of safety.
3. Check the full window, not just the pass-anchor range, before calling the culprit unlocalized.
   If no commit is High or Med, set `regression_suspected=true` and
   `recommended_route="escalate_regression"`. Do not call it infra solely because no commit was found.

If `commitHistory` has no `pass`, query `datadog:aggregate_datadog_ci_test_events` for
`status:pass` by `@git.commit.sha` (lookback 3d, 14d, 30d). A pass found this way only sets the
order to inspect. It never excludes a candidate.

## Look back 20 commits from the latest green

A regression can make a test flaky before it fails, so the last pass can sit after the culprit.

1. Inspect from the last pass to the first failure.
2. Then inspect the 20 first-parent commits before the last pass, newest first, in each repo in
   scope: `git rev-list --first-parent -n 20 <last_pass_sha>`.
   For recurring failures, record the newest green before `evidence_commit` as the pass anchor,
   but start the range at the newest pass before the first failure. Inspect through
   `evidence_commit` (the bad SHA), plus 20 commits before that earlier pass; exclude later greens.
3. Treat a pass that needed a retry (`flaky`) as a failure, not green.
4. A commit in the extra 20 still needs a diff that explains the mechanism.
5. Put the last green SHA, the range and any flaky-pass commit in `evidence`.

For a project bucket (`scope: project`), the first failure is the project's first failed run and the
last pass is the newest pass before it (`project_regression` in `intake-lookups.json`). A pass
between later failures is not an anchor. When `last_passed_run` is null (the window is unanchored),
inspect the 20 first-parent commits before the first failed run's commit and say in `evidence` that
the window is unanchored.

For infrastructure repos, use their own known-good and bad deployed SHAs, never app SHAs.
If no good infra SHA is known, inspect the commit/deploy window without claiming an infra bisect.

Stop once a High or Med culprit is found, cross-repo sanity does not block it, and "Eligibility" is
met. Record the commits you did not inspect as `uninspected_tail_count` and
`uninspected_tail_reason`. Resume only if new evidence contradicts the culprit or sanity blocks it.

## Revert gates

Each gate is defined once. The gates below run while ranking. The gates that run later, at
`resolve_action_plan`, are in `e2e-culprit-finder-revert` ("Gates"). A blocked High or Med
candidate becomes `follow-up` and names the gate.

### Eligibility

Revert only when all of these hold:

- You have a concrete SHA.
- Confidence is High or Med, and `revert_basis="commit_score"`.
- Only one commit explains the failure. Require reliable bisect data for app commits, or a
  verified rollout boundary for infrastructure commits.
- `revert_allowed` is not false.

Never revert on Low confidence or on a low commit score alone. Keep no allow or deny lists by path,
area, change or failure type. A real regression you cannot localize is not reverted: set
`regression_suspected=true` for human follow-up. A missing culprit is a data-quality gap, not a
reason to revert a weak suspect. The `infra` label alone neither allows nor blocks a revert.
For an infrastructure commit, require an opened diff that explains this bucket's failure and
proof that the change reached the affected environment before the failure.

### Later passes are not exoneration

The sandbox is flaky. A candidate can pass sometimes, even on its own commit, and fail consistently
only a few commits later.

- A pass never excludes a candidate and never sets a lower bound that cuts it from the suspect
  range.
- Only a failure with the same signature before the candidate (or before the first in-window
  failure) counts against it. That rules out a weak suspect, unless its diff explains a later
  behavior change the earlier failure lacked.
- A later pass, mixed history or green build never blocks a High/Med culprit whose diff explains the
  failure. At most it lowers High to Med, never below Med. It weighs fully only against a weak
  suspect.
- The one pass that counts is a pass explained by a landed change (`e2e-culprit-finder-revert`,
  "Recovery (policy)").

### Cross-repo

On `main`, "Cross-repo sanity" below must return `revert_gate="pass"`.
A culprit in the other app repo is a follow-up. A proven infrastructure commit may be reverted
in `crafting-terraform` or `platform-config`, using `infra_commit_revert`.

Smoke does not run this gate. For smoke, `repo` is `all`; a `frontend-culprit`,
`backend-culprit` or proven `infra-culprit` is revert-eligible in its own repo. `resolve_repos` may set `repo_type` to
`frontend` only as a checkout default — do not use that default to scope smoke reverts.

### Systemic wave

This applies even without infra evidence. Check whether this signature (test id or title, failure
class, expected vs actual) already matches 2+ different, unrelated commits blamed today (not one
stack or PR chain). Look in today's `e2e-auto-revert` PRs (`gh pr list`, today's date) and in
same-day finder runs. If it does, it is one shared root cause:

- Open no per-commit revert.
- Set `revert_allowed=false`, `recommended_route="human_follow_up"`, `action.type: "follow-up"` and
  `action.reason: "systemic-wave"`.
- Name the blamed commits and PRs in `action.reasoning`.

### test-needs-update

`test-needs-update` never blocks a revert. Which of the two cases below you are in decides the
action.

**A stale test left by the culprit's own change is a revert.** The shipped change is intentional,
but the failing assertion is a locator, test id, page object or expectation that the change
invalidated. Main E2E stays red until someone acts, and the diff explains the failure. Reverting
fixes it and tells the author. So treat it like any other High or Med culprit:

- Choose `revert`. Never choose `follow-up`, whether the change is intentional, flag-gated, shipped
  to design, still works for a real user or already has an open fix PR.
- Set `action.failure_nature="intended_change"`.
- Set `action.test_update_needed` to `<repo>:<path>:<line>` of the stale page object or spec (often
  in another repo than the culprit), the stale locator or assertion, and a fix that passes with the
  behavior both on and off. The revert PR body turns it into a recovery plan
  (`e2e-culprit-finder-revert`, "PR body").

If the target is unreachable or inert for a real user, it is a product regression. Revert it with
the usual `failure_nature` (`side_effect`) and no `test_update_needed`.

**A test that is broken with no commit to blame is a follow-up.** There is nothing to revert. Use
`follow-up` with `action.reason="test-needs-update"` when all of these hold:

- The failing request or log shows the test's own setup or expectation is wrong. For example, it
  picks a date that is already in the past once the UTC day rolls over.
- Several unrelated consecutive commits fail the same way.
- No in-window diff touches that path. (A diff that does touch it is a normal candidate.)

In `action.reasoning`, give the error, the last passing and first failing run (start times and
SHAs) and what the test does wrong. Label what you inferred. `execute_actions` files the ticket
(`e2e-culprit-finder-revert`, "Follow-up ticket").

## Score the commits

1. **Timeline:** a commit can be the culprit only if it is an ancestor of (or equal to) the test's
   bad SHA. For each failure signature, drop commits newer than its first observed failure.
   Inspect later commits through `evidence_commit` for different signatures, not as causes of
   earlier failures. The bad SHA is intake's `evidence_commit`, never a
   newer green `latest_run`. An untested `requested_commit` is neither a pass nor a failure.
   Infrastructure repos have separate histories:
   verify their deployed version and deployment time instead of comparing ancestry with an app SHA.
2. **Observed failure:** record `observed_failure`: expected and actual state, the prior action,
   the rendered UI or route, and API or error clues. A deterministic rendered state that differs
   from expected is product-behavior evidence, not infra.
3. **Pre-filter:** keep commits whose diffs plausibly affect the mechanism, whatever their `skip`
   status. Also keep:
   - any commit touching a `dependency_log_evidence[]` handler, even if `code-map.json` misses it;
   - config, flag and settings commits that can affect the mechanism;
   - `skip` commits whose PR title or files match the failing surface.

   A title or file match keeps a commit in scope but is not evidence.

4. **Evidence signals** for each kept commit:
   - Direct test or setup: a changed E2E test or helper in the failing suite that changes the
     failing assertion or setup.
   - Frontend harness: a frontend commit changing specs, page objects or helpers that can produce
     the observed action or timeout. Check these diffs before any infra conclusion.
   - Code path: changed production files match mapped paths, components or endpoints (including a
     tier 2 hit on `dependencies`), and the diff shows a plausible mechanism. A route or name match
     alone is not enough. A diff that removes, hides, renames or restyles the element, test id,
     route or copy the failing test asserts on is direct evidence, even when the change is
     intentional ("test-needs-update").
   - Settings path: a traced enabled or disabled branch that could produce the failure.
   - Log correlation: the diff touches a handler whose service and error class match the Datadog
     evidence, however many hops upstream. It only corroborates diff evidence.
   - Asset-fetch anomaly: an unchanged content hash across every commit considered contradicts each
     as the culprit. Use the same-asset check in `e2e-culprit-finder-environment-context`
     ("Affirmative infra evidence").
5. **Cross-test pattern:** note whether tests share a first-failure SHA, component or endpoint
   (`correlation_level`). If tests split into 2+ first-failure-SHA groups, set
   `multi_culprit_detected` and lower single-commit confidence. In a project bucket the tests first
   fail in different runs by nature: that split alone sets nothing. Look for one shared error,
   endpoint, setting or experiment across them, and rank commits against the project's first
   failed run.
6. **Confidence:**
   - **High:** direct code or diff evidence explains the mechanism, nothing material contradicts it,
     and either tests agree or several independent signals point at it. A direct E2E test or setup
     change can qualify alone.
   - **Med:** direct code or diff evidence plausibly explains it, with weaker correlation or some
     uncertainty. A tier 2-only hit is Med unless corroborated.
   - **Low:** everything else: a route or name match only, broad ownership, log-only evidence or
     unsafe localization.
7. **Settings flags:** trace with `setting-code-mapping`. First resolve the flag's value for this
   run with `settings-environment-map`. A flag that resolved OFF cannot be the culprit. A flag whose
   behavior explains the failing state is direct evidence (`change_kind=feature_change`,
   revert-eligible). Record `flag_state_verified`.
8. **Infra:** set `infra_flakiness_or_failure=true` only on affirmative infra evidence.
   Score a proven infrastructure commit like other commits; an outage or nearby deploy alone
   does not justify a revert.

## Decide and write

Rank only this bucket's tests (`failure_bucket_test_ids`). Do not rebuild the grouping.

- A High or Med commit-score culprit that the gates allow gets `verdict=REVERT`.
- A suspect that is Low, lacks direct code or diff evidence, or can't be safely localized stays in
  the ranking with `revert_allowed=false`, `regression_suspected=true` and
  `recommended_route="human_follow_up"`.
- A suspect blocked by a gate gets `revert_allowed=false`, `recommended_route="human_follow_up"` and
  its `action.reason`.
- Never turn a localized culprit into "no culprit".

Write `ranked.json` in the bucket's scratch directory (`<artifacts_path>/debug/<bucket_slug>/`) with:

- `revert_allowed`, `regression_suspected`, `recommended_route`
- `scored_commits[]`: each with `commit_sha`, `confidence`, `flag_state_verified`
- `revert_plan[]`: each with `cluster_id`, `change_kind`, `revert_basis="commit_score"`, `verdict`,
  and, for a stale test left by the culprit, `failure_nature` and `test_update_needed`
  ("test-needs-update")
- `failure_mechanism`
- `product_correlation_summary`: every commit considered, and why it aligned, contradicted or was
  unrelated
- `failure_explanation`

## Cross-repo sanity (main only)

A failure in one repo can come from another repo. This check permits a revert in the triggering
app repo or a proven infrastructure culprit's repo. Run it after reading every in-window candidate in
the triggering repo (`repo_type`, `frontend` or `backend`).

**Needs:** `failure-analysis.json` (the failure signature), the bucket's first failure and
`bucket.tests[].commitHistory`, `repo_type`, and the diffs you read. If any of the first three is
missing, see `unknown` below.

On `main`, open a revert in `repo_type`, or in a proven infrastructure culprit's own repo.
Strong diff evidence in the other app repo produces a follow-up for that repo. A nearby commit,
or one that owns a route or loosely matches the name or signature, is not a culprit.

### Steps

Go in this order and stop at the first step that decides it. Do not loop between repos.

1. **Triggering repo.** A commit in `repo_type` with strong, localized diff evidence is the
   culprit, even if the same signature also shows up in the other repo. Outcome
   `triggering_repo_revert`.
2. **Proven infrastructure commit.** If an opened infrastructure diff explains this bucket's
   failure, confidence is High or Med, and its deployment preceded the failure in the affected
   environment, use `infra_commit_revert`. Keep the normal eligibility and action-plan gates.
3. **No strong culprit: check the other repo.** Call `e2e:fetch_e2e_results` with `repo` set to the
   other repo, `branch: "main"` and no `commit`. Compare `failed[]`, `flaky[]`,
   `summary.projects[]` and `flakyErrorAnalysis[]` with the signature and this bucket's project.
   - A match on signature **and** project: outcome `other_repo_follow_up`. A name or title match
     alone is not a match.
   - A tool error, or no `summary.projects[]` entry for the project, is inconclusive, not a pass.
     Record `other_repo_checked: true`, `signals: []`, and continue.
4. **Infra without a proven commit.** Needs affirmative evidence (`e2e-culprit-finder-environment-context`). The same
   signature in both repos is not enough. For a candidate framed as shared deploy tooling (rollout
   mechanics, CI config, `platform-config`, infrastructure as code), you also need a symptom in this
   bucket's own artifacts (timeout, connection error, 5xx, DNS) that the candidate's mechanism
   produces. With that evidence: outcome `infra_follow_up`.
5. **Otherwise** outcome `unlocalized_regression`.

Two rules apply throughout:

- **History.** A same-signature failure before the candidate (or before the first in-window failure)
  counts against a weak suspect, unless its diff directly explains a later behavior change the
  earlier failure lacked. Later passes and chronology follow "Later passes are not exoneration" and
  "Score the commits" step 1. A weak suspect may still go to a re-jail or human follow-up.
- **Project mismatch.** A PR that ran only a narrower E2E project explains why CI missed it. It is
  not evidence for a revert.

### Outcome and gate

Each outcome's `revert_gate` (`pass`, `block` or `unknown`) and follow-up reason are in
`contracts/verdicts.md` ("Cross-repo outcome").

On `block`, set `revert_allowed=false` in `ranked.json` and follow the outcome. For app-repo candidates, also block when
direct localized diff evidence in the triggering repo does not settle any of these: a same-signature
prior failure, a same-signature latest-main failure in the other repo, a weak name or signature
overlap in the other repo, a strong other-repo-only culprit, or a failure that comes after the first
failure in time. A later pass or mixed pass-and-fail history blocks only a weak suspect.

**`unknown`:** use it only when a required input is missing. It is not a softer `block`. Choose no
outcome, make the bucket `follow-up` / `investigation-incomplete`, and name the missing input in
`action.reasoning`.

### Output

Write `cross_repo_history_sanity` into `ranked.json` in the bucket's scratch directory
(`<artifacts_path>/debug/<bucket_slug>/`). Never put it in `result-<bucket_slug>.json`.

```json
{
  "checked": true,
  "triggering_repo": "frontend|backend",
  "triggering_repo_assessment": "strong_culprit|weak_suspect|no_culprit",
  "other_repo_checked": true,
  "signals": [],
  "contradictions": [],
  "outcome": "triggering_repo_revert|infra_commit_revert|other_repo_follow_up|infra_follow_up|unlocalized_regression",
  "revert_gate": "pass|block|unknown",
  "reason": "short explanation"
}
```

## critique_culprit_verdict

The orchestrator reviews the written finding (`investigation-result.json` or
`result-<bucket_slug>.json`) in-process. Read `action.reasoning` and `root_cause` only to see what
is claimed, then check each claim yourself.
It covers only `action.type: "revert"` with High or Med confidence. Pass everything else through
unchanged.

**1. Re-verify the evidence.** Do not trust `datadog-log-evidence.json` or `failure-analysis.json`
as written.

1. Take `validation_token` from the finding. If it is missing, set `narrows_to:
"token_unavailable"` and go to the rubric.
2. Re-run the test-token queries yourself (`e2e-culprit-finder-code-context`, "Request-level
   evidence", step 3). Confirm the failing test, timing and error, and the failing service's logs
   (one hop into its dependencies if its own logs are clean).
3. Compare with the candidate commit's diff and set `narrows_to` to `candidate`, `elsewhere` or
   `inconclusive`. `elsewhere` counts against the candidate under Simplicity.

**2. Rubric** (mechanism first, no point totals):

- **Simplicity:** would an unrelated infrastructure incident, a recent jail removal
  (the worker's "Recent jail removal") or a test that is broken with no commit to blame
  (`test-needs-update`, second case) explain this better than the candidate? A test the
  candidate's own change left stale is the candidate, never a better explanation.
  The candidate itself causing an infrastructure failure is not an alternative explanation.
- **Evidence sufficiency:** apply "Score the commits" step 6 (Confidence). A log correlation or
  title match alone never clears Med. A later pass is not counter-evidence ("Later passes are not
  exoneration").
- **Feasibility:** would reverting it fix the tests, and is it an intentional fix of an earlier
  bug that the revert would bring back? A change that is intentional but left a test stale is not
  that: it stays a `revert` with `failure_nature="intended_change"` and `test_update_needed`
  ("test-needs-update", first case). Never `downgrade` or `override` for that alone. Neither is
  an unmerged fix PR (`e2e-culprit-finder-revert`, "Open fix PRs"). Flag, but do not re-decide,
  any `e2e-culprit-finder-revert` "Gates" block you notice.

**3. Verdict.** Choose `confirmed`, `downgraded` or `overridden`. Each one's effect on the finding
and the `narrows_to` values are in `contracts/verdicts.md` ("Critique verdict").

**4. Output.** Rewrite the finding file in place and add `action.critique` (`verdict`,
`narrows_to`, `rubric` with `simplicity`, `evidence_sufficiency` and `feasibility`, and
`reasoning`), as `contracts/bucket-result.schema.json` defines it. Never invent a culprit or raise
confidence. Never touch `commit_sha`, `touched_files` or `culprit_pr_or_commit_url`.
