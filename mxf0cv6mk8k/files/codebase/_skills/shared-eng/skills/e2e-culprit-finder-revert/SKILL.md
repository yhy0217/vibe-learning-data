---
name: e2e-culprit-finder-revert
description: >
  Plans and executes evidence-backed E2E reverts, re-jails and eligible follow-up tickets.
  Use when the orchestrator reaches resolve_action_plan or execute_actions after investigation;
  not during intake or evidence collection.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: 75494428-309d-428a-b241-3231f5874088
  version: 8
---

# E2E Revert

This skill covers `resolve_action_plan` and `execute_actions`. It reverts only High or Med
confidence culprits found by commit scoring. The gates below and
`e2e-culprit-finder-evidence-scoring` ("Revert gates") decide whether a revert is allowed. This
skill carries it out. Slack posts are in the orchestrator's
[notifications reference](../e2e-culprit-finder-orchestrator/references/notifications.md).

## PR requirements

Any revert PR must follow [PR requirements](references/pr-requirements.md).

## Gates

A candidate gets here only after the investigation-time gates in
`e2e-culprit-finder-evidence-scoring`. Apply the gates below in order.

- A block turns the High or Med candidate into a `follow-up` that names the gate. On the plan
  entry, set `status: "blocked"`, `revertPr: null` and a `failure_reason`.
- Critique runs in `critique_culprit_verdict`. The plan gates (Recovery, Prior rejection, Open
  related revert and Existing PR for the SHA) run once in `resolve_action_plan`, on the built
  plan. Freshness runs in `execute_actions`, just before branching. Mode applies in both stages.
- `execute_actions` acts only on `planned` entries.
- A stale test is not a gate. A culprit whose intentional change left an E2E test stale
  (`test_update_needed` is set) is planned and opened like any other revert. Never skip, block,
  downgrade or turn it into a follow-up or a ticket for that reason. The PR body tells the author
  ("PR body").
- An open fix PR is not a gate. Record open PRs that mention the culprit as `open_fix_prs` and link
  them in the PR body.

### Critique

Run `e2e-culprit-finder-evidence-scoring` ("critique_culprit_verdict") on the written finding
only. Apply its verdict as `contracts/verdicts.md` ("Critique verdict") defines it. A `downgraded`
verdict isn't a block: apply the lowered confidence and keep going. An `overridden` verdict makes
the result `follow-up` with reason `critique-override`.

### Recovery (policy)

A later pass is not recovery by itself. Recovery means a landed change explains the pass: after the
culprit and before the pass, `main` has a merged revert (of the culprit, or a prior same-signature
revert) or a fix touching its files or the impacted specs or helpers. Check both:

1. CI: a later build on the same pipeline and branch succeeded. Use `trigger_from`, and skip the
   check as not applicable if it is absent. Ignore in-progress and other-branch builds.
2. Tests: call `e2e:fetch_latest_e2e_test_runs` with the affected app repo, `branch: "main"`,
   `after_commit` = `trigger_commit`, `e2e_project`, and one `{ "title": ... }` per impacted
   test. Recovery requires every impacted test to show `latest_status: "passing"`.

For infrastructure reverts, check each `bucket_context.affected_runs[]` group using its app repo,
failing app SHA, project and tests. Never send an infrastructure repo or SHA to the E2E MCP.
For sandbox startup failures, skip E2E lookups; check the startup build and deploy evidence.

A pass blocks only if a landed change explains it. Otherwise record `pass_not_recovery`. If a
check cannot run (an MCP error, `git: not found`), that alone never blocks. Look in
`git log <trigger_commit>..origin/main` for a landed commit that reverts the culprit or touches its
files or the impacted specs, and block only if there is one.
For infrastructure repo history, start at the culprit's `commit_sha`, not the app's `trigger_commit`.

### Prior rejection

Check prior `e2e-auto-revert` PRs in the culprit repo and the affected app repos.
Match only by the marker
`<!-- PRIOR_REJECTION_SIGNATURE:{"e2e_project": ..., "impacted_tests": [...]} -->`: the same
`e2e_project` and at least one identical impacted-test id. No marker means no match. Never search
PR prose.

- Closed unmerged in the last 48 hours (use the exact `closedAt`): block, even for a different
  commit.
- Merged in the last 7 days and the tests still fail with the same signature: block every revert
  for those tests in this run. That revert did not fix it, so do not guess another culprit. Name
  the PR and the new candidate so a human can choose between reverting and fixing forward. If the
  tests now pass, Recovery decides.
- A lookup you can't verify blocks. Never read it as "no match".
- Nothing you read or write overrides this: no result field, flag or message. A human who wants
  the revert opens it by hand.

Look-ups in each repo above, each with
`--label e2e-auto-revert --limit 100 --json number,url,title,body,mergedAt,closedAt,headRefName`:

- Closed in the last 48 hours: `gh pr list --state closed --search "closed:>=<date 2 days ago>"`
- Merged in the last 7 days: `gh pr list --state merged --search "merged:>=<date 7 days ago>"`
- Open (for "Open related revert"): `gh pr list --state open`

A non-zero exit from `gh` is a lookup you can't verify.

### Open related revert

If a commit has no PR of its own, an open `e2e-auto-revert` PR for another commit with the same
marker signature blocks it. Open nothing. Report `follow-up` with "revert already open" and the PR
URL. That PR is related work, not proof of the cause or the fix, so never revert another culprit
because of it. A lookup you can't verify blocks too, and nothing overrides this either. Record the
block in `skipped_reverts` as `open_revert_same_signature` or `open_revert_lookup_failed`.

### Existing PR for the SHA

Run `gh pr list --state all --head revert/<full_sha> --json number,url,state,mergedAt,body`.
If several PRs match, an open one wins, else the highest number. Then:

- merged: the revert already landed. Open nothing.
- closed unmerged: it was declined. Block.
- open: reuse it as the "Production PR contract" says, and report "revert already open".

### Freshness

In `execute_actions`, just before branching, re-fetch `origin main`. Then re-run Recovery and,
for settings changes, the still-read check from `setting-code-mapping` on that commit. Open nothing only if either finds a
landed fix or `still_read_on_main: false`. A failed lookup is not a reason to stop.

### Mode

Only `production` acts. In `local`, `shadow` and `test`, entries stay `dry_run`: change no branch,
PR, reviewer, label or re-jail entry, and print `would open revert/<sha>` for each.

### Reporting a block

In `action.reasoning` for a blocked High or Med culprit, say whether the commit looks like an
intentional fix for an earlier bug or an accidental change. A human then knows whether to revert
once unblocked or to fix forward. Link every open related revert.

## resolve_action_plan

Build and validate the plan in `<artifacts_path>`, then apply its gates.
Do not open PRs or change jail status here; `execute_actions` does that.
If a step fails, record the error so `notify` can report it.

### 1. Read the findings

- `main` and `smoke`: every `result-*.json`. Skip a file that is not valid JSON or has no
  `action.type`, and count it in `invalid_result_count`.
- `sandbox_startup`, or `main` and `smoke` with no usable result file: use
  `investigation-result.json`.
- No usable finding at all: write the plan with `investigation_missing: true`, empty lists and
  zero counts, and go to `notify`.

### 2. Write `deduped-results.json`

Group the findings by `action.type`:

- `revert_commits[]`: one entry per distinct `action.commit_sha`: `commit_sha`, `confidence`
  (the highest among its buckets) and `tests` (the union).
- `re_jail_tests[]`: one entry per `re-jail` bucket: `bucket_slug`, `label`, `reason`, `tests`.
- `followups[]`: each `follow-up` result, copied as it is.

Add `result_count` (usable findings) and `invalid_result_count`. The shape is
`contracts/deduped-results.schema.json`.

### 3. Write `revert-dispatch-plan.json`

Top level: `mode`, `repo`, `repo_to_bisect_path` (the repo that contains the culprit),
`trigger_from`, `trigger_commit`, `e2e_project`, `e2e_report_url`, `investigation_missing`,
`revert_entries`, `re_jail_entries`, `skipped_reverts`, `revert_count`, `re_jail_count`.

- **Revert entry**, only for a concrete SHA with High or Med confidence (for smoke, only suspects
  classified `frontend-culprit`, `backend-culprit`, `infra-culprit` or `main-already-failing`): `commit_sha`,
  `confidence`, `culprit_author`, `failure_bucket_label`, `impacted_tests`, `e2e_report_url`,
  `status`, `revertPr`, `failure_reason`, `bucket_context`, `open_fix_prs`, and the bucket's
  `failure_nature` and `test_update_needed` when set, copied as they are so the PR body can show
  them.
  - For smoke, `backend-culprit` uses `resolved.repo_backend_path`; `frontend-culprit` uses
    `resolved.repo_test_code_path`. Copy that selected path to the plan's
    `repo_to_bisect_path`; do not use the `frontend` default for a backend culprit.
    For `infra-culprit`, use `resolved.infra_repo_paths.crafting_terraform` or `.platform_config`
    for the proven culprit repo.
  - `status` starts as `planned` in `production` and `dry_run` in every other mode.
  - Subject to the scoring and cross-repo gates, all failure types can revert a proven commit
    in `frontend`, `backend`, `crafting-terraform` or `platform-config`. Use that repo's checkout and remote.
    For infrastructure reverts with failing tests, save `bucket_context.affected_runs[]` groups:
    `{repo, trigger_commit, trigger_from, e2e_project, tests}` for each affected app run.
    Keep separate groups when app repos, SHAs or projects differ.
  - `e2e_report_url`: for `main` and `smoke`, the "Test results" link in the notifications reference ("Run report").
    For `sandbox_startup`, the triggering Buildkite build (`trigger_from`).
- **Re-jail entry**, one per `re_jail_tests[]` item: `tests` (exact suite, method, project, group),
  `reason`, `status` (`planned`, or `dry_run` outside production).
- **`skipped_reverts[]`**: `{commit_sha, reason}` for a candidate dropped without an entry, for
  example `previously_declined` when a human closed an earlier revert PR for it.

### 4. Schema check

`summarize_run_outcome.py` reads these files tolerantly, so a wrong shape undercounts metrics
instead of crashing. Before gates or `execute_actions`, validate both files. Resolve the validator
from the shared-eng checkout recorded by intake; the caller's current directory is irrelevant:

```bash
shared_eng_path="<resolved.shared_eng_path>"
validator="$shared_eng_path/faire-agentic-workflows/e2e-ops/scripts/validate_plan_files.py"
if [ ! -f "$validator" ]; then
  echo "validator not found: $validator" >&2
  validation_status=2
elif python3 "$validator" --artifacts-path "<artifacts_path>"; then
  validation_status=0
else
  validation_status=$?
fi
```

Exit `0` passes. Exit `1` means the files failed schema validation: rewrite them once to match
`contracts/deduped-results.schema.json` and `contracts/revert-dispatch-plan.schema.json`, then run
the same absolute command once more. If that check also exits `1`, set
`investigation_missing: true`, empty lists and zero counts on the plan, skip `execute_actions`,
and go to `notify`.

Exit `2` or higher, including a missing validator or Python invocation error, is a tool error, not
bad JSON. Do not rewrite or replace the plan and do not set `investigation_missing`. Record the
command, exit status and stderr, skip `execute_actions`, and go to `notify` with a run error.

### 5. Apply the gates

Apply the plan gates ("Gates"), in order, to every `planned` entry, only after the schema check
passed. For Recovery, a block sets
`status: "blocked"`, `revertPr: null` and one of these `failure_reason` values:

Require the landed fix or revert from "Recovery (policy)". A later green build or passing test alone is not a block.

- CI: `"Skipped auto-revert: a later build on the same pipeline already succeeded."` plus the
  build URL.
- Tests: `"Skipped auto-revert: impacted tests are passing in newer main E2E run artifacts."`
- Landed fix: `"Skipped auto-revert: <sha> may have fixed it."` plus the commit URL.
- A same-signature revert merged in the last 7 days and the tests still fail:
  `"Skipped auto-revert: a same-signature revert already merged in the last 7 days and the
impacted tests still fail; the real cause may be outside the triggering repo."` plus the earlier
  PR URL.

Attach the Tests-check response to the entry as `latest_test_runs_check`; use
`{"status": "lookup_failed", "reason": "<exact error>"}` when it cannot complete, or
`pass_not_recovery` for a pass with no explaining landed change. Create no branches or PRs in this
stage. Leave re-jail entries alone.

## execute_actions

Act only on `planned` entries and leave `blocked` ones alone. Do the three parts below in order,
and write every outcome back into `revert-dispatch-plan.json`.

### Open the revert PRs

In production, for each `planned` revert entry, follow "Production PR contract". Record
`revertPr`, `status` (`completed`, or `failed` with a `failure_reason`) and `pr_already_existed`.
A failure on one entry never stops the next.

When every entry is done, set `unresolved_revert_count` to the number of entries with no `revertPr`
that are not `blocked`, `failed` or `completed`. Report it and go on. Do not retry.

### Re-jail

For each eligible `re-jail` entry, in production, call `e2e:add_test_to_flaky_jail` with the exact
suite, method, project and group, and a reason backed by evidence. Group only matching variants.
Record `status: completed` or `failed`, the ticket and any MCP error on the entry. An
"already jailed" response counts as success only with a compatible ticket. Never retry with a
guessed identity.

### Follow-up ticket

In production, for each `followups[]` bucket in `deduped-results.json` whose `action.reason` is
`test-needs-update` (the only ticketed reason), file one ticket for the pod that owns the test.
That reason means no commit is to blame. A stale test left by a culprit is a revert, not a
follow-up, and gets no ticket: its revert PR tells the author. Other modes report the
recommendation and file nothing.

1. **Owner.** Call `e2e:get_e2e_test_ownership` with the exact `testSuite`, `testMethod` and
   `project` of the bucket's first test. Map `owningPod` to a Linear team with
   `linear:list_teams`. If the owner is unknown or no team matches, it is never guessed: file
   nothing and record `status: skipped` with the reason.
2. **Reuse.** Call `linear:list_issues` for an open issue on that team that matches the test
   title. If one matches, record `status: reused`. Add no comment and no second ticket.
3. **File.** Otherwise call `linear:save_issue` on that team, titled
   `E2E test needs an update: "<test title>"`. Keep the description short:
   - the test, project and error;
   - why the test is stale and not a commit;
   - the last passing and first failing run (time, SHA, Test Tracker link);
   - the findings report.

   Label what you inferred. Set no priority above the team default, no assignee and no label you
   did not look up.

4. **Record.** Write `<artifacts_path>/follow-up-tickets.json`: a list of
   `{"bucket_slug", "status": "created|reused|skipped|failed", "ticket_url", "reason"}`. A Linear
   error is `status: failed`. It never fails the run or blocks the report.

### Revert output

Always write this JSON:

```json
{ "reverts": [{ "original": "<sha or null>", "revertPr": "<url or null>" }] }
```

## Production PR contract

Every revert PR follows this one contract. Work in a throwaway worktree so the shared checkout is
untouched, and remove it when done.

1. **Duplicate check.** `git ls-remote --heads origin revert/<full_sha>` and
   `gh pr list --state open --head revert/<full_sha> --json number,url`.
   - If an open PR exists, reuse it only if its head matches a fresh
     `git revert --no-commit <full_sha>` from the same base, or its body declares the
     manual-conflict resolution. Otherwise push a corrective commit. Reuse it without a corrective
     commit when its head differs from a fresh revert only by a person's later commits (for
     example, they narrowed a setting change); never restore what they removed.
   - For app repos, before reporting an open PR as the resolved culprit, check its own e2e branch build
     (`dev-<repo_type>-e2e-<e2e_project>` checks). If the impacted tests still fail there with the
     same signature, it does not fix the regression: report a follow-up that names that PR.
   - For infrastructure repos, use that repo's own CI checks. Do not invent an app E2E pipeline.
2. **Revert.**

   ```bash
   git -C <repo_to_bisect_path> fetch origin main
   git -C <repo_to_bisect_path> worktree add --detach <tmp_dir> origin/main
   cd <tmp_dir> && git revert --no-commit <full_sha>
   ```

   - "nothing to commit" or an empty revert: the culprit is already reverted. Set
     `status: "blocked"`, `failure_reason: "No-op revert (culprit already reverted in main)"`.
   - A conflict: follow "Non-clean revert".
   - `git diff --cached --check` reports problems: go on, and put the output in `review_attention`.

3. **Branch and push.**
   ```bash
   git checkout -b revert/<full_sha>
   git commit --no-verify -m 'Revert "<original commit subject>"'
   git push -u origin revert/<full_sha>
   ```
   `--no-verify` stops a formatter from rewriting unrelated lines.
4. **Open the PR as a draft**, with the "PR body" below:
   `gh pr create --draft --base main --head revert/<full_sha> --title 'Revert "<original commit subject>"' --body-file <body.md>`.
   On a rate-limit error, wait 30 seconds and retry up to twice. If GitHub says the hourly quota
   resets in more than a minute, stop and set `failure_reason` to say so.
5. **PR requirements.** Ensure the PR, new or reused, follows [PR requirements](references/pr-requirements.md).
6. **Reused PR.** Add a `/poke` comment with `gh pr comment <pr> --body "/poke"`. If its body still
   says `Report pending — will update` and `e2e_report_url` is now known, replace that line with
   the URL. If its diff no longer matches its body (for example, a person narrowed it), update the
   body to describe the current diff and keep their notes.
7. **Clean up.** `git -C <repo_to_bisect_path> worktree remove --force <tmp_dir>`.
8. **Final PR check.** As the last step before returning the PR outcome, run the final check in [PR requirements](references/pr-requirements.md#final-check). Include its results and gaps in the existing report.

### Non-clean revert

If `git revert --no-commit` reports a conflict, resolve the conflicts to the smallest faithful
revert and continue from step 3. Add this line to the PR body: `Extra reviewer attention
requested: deterministic git revert did not apply cleanly; the LLM resolved conflicts
in-profile.` Set `review_attention` to `"LLM resolved a non-clean revert; reviewers should inspect
the conflict resolution carefully."` If you can't resolve the conflicts with confidence, leave the
entry `failed` with a clear `failure_reason`.

### PR body

Write the body in this order. Keep `culprit_reasoning` (the bucket's `action.reasoning`) to about
100 words, with no build-by-build detail or quoted errors. Describe what this PR's diff changes, not
only what the culprit did. For a setting, name the environment the failing E2E tests read and each
production or segment value the diff also changes, and call out any change the failing tests do not
need. When the culprit touches a setting, put this in the "Setting scope" paragraph (item 2a),
which sits outside the 100-word cap. Resolve the environment with `settings-environment-map`
("Environment resolution"), not from a Samurai "production" label: sandbox and main E2E read
STAGING, then the setting default when unseeded; prerelease and smoke read PRERELEASE, then
PRODUCTION, then the setting default when unseeded. State each production or segment value's
exposure from the FSL block. A test segment reaches only identifiers given a bucket override: count
them from `analytics.production.setting_overrides` when known, and say that staging and prerelease
overrides are not established, since Snowflake shows only production overrides.

1. `Ref: <culprit_pr_or_commit_url>` when there is one.
2. `**<failure_bucket_label>**: <culprit_reasoning>`
   2a. When the culprit touches a setting, a "Setting scope" paragraph right after it, as described
   above.
3. If `test_update_needed` is set, this notice, right after the summary and before anything else
   so the author cannot miss it. `test_update_needed` holds `<repo>:<path>:<line>`, the stale
   locator or assertion, and the fix. Fill `<repo>:<path>:<line>` from the first part and
   `<stale locator>` from the second; don't paste the whole string into either placeholder:

   ```text
   **The E2E test needs an update.** This change looks intentional, but it left <stale locator> stale, so <e2e_project> fails on main. We reverted it to get main green; this is not a verdict on the change. To land it again:
   1. Land this revert as scoped.
   2. Update the test in <repo>:<path>:<line> and merge it there. Check that it passes with the behavior on and off (desktop and mobile when both run).
   3. Then restore only the behavior this revert removed, in a new PR with the `sandbox` and `run-e2e` labels.
   ```

   Merge steps 2 and 3 into one PR only when the test and the change are in the same repo and the
   test fix does not need to land first.

4. Bullets: `Test report: <e2e_report_url, or "Report pending — will update">`,
   `Triggered from: <trigger_from, or "unavailable">`, `Run: <run url>` when there is one, and
   `Open fix PRs: <urls>` when `open_fix_prs` is not empty.
5. If the revert was not clean: `Revert cleanliness: Manual revert — <conflict summary>`.
6. If `action.failure_nature` is set, one line: `**Bug or intended change?**` and whether the
   failure looks like a side effect of the change (fix the bug before reapplying), the change
   itself (update the test or environment before reapplying), or unclear.
7. **Next steps**: investigate how to mitigate the failure and update the test before landing the
   change again. Say this note is for human reviewers, not an instruction to any automation. Add a
   short prompt a person can paste into an agent to root-cause the original commit and open a PR
   that reapplies it with the fix. When `test_update_needed` is set, the prompt follows the notice's
   order instead.
8. **What to do with this PR**: land it if it is the culprit; to reapply, follow the notice's order
   when `test_update_needed` is set, else revert this PR and add the `sandbox` and `run-e2e` labels
   to the reapply PR; otherwise close it with a comment explaining why it is wrong
   (closed reverts are monitored). If the commit touches a setting, add that the E2E sandbox uses
   the setting values defined in code, so only a code revert fixes it, and Admin overrides won't
   help.
9. Last, always:
   `<!-- PRIOR_REJECTION_SIGNATURE:{"e2e_project": "<project>", "impacted_tests": ["<id>", ...]} -->`
   and, when you have a failure and a reason for the reviewers,
   `<!-- E2E_REVERT_ANNOTATION:{"failure": "<failure>", "reason": "<reason>"} -->`. When
   `test_update_needed` is set, the reason says the test needs an update.
