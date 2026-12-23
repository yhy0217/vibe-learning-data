---
name: swarm-backend
disable-model-invocation: true
description: >
  Apply Faire/backend-specific setup, validation, and merge gates when running /swarm for
  migrations, mechanical refactors, or other bulk changes. Use for Backend swarm planning,
  pilots, and batch PRs.
metadata:
  product_area: AI_TOOLS
  id: ecaf0aa3-e2c3-493d-95dc-dd62e506a1d4
  version: 1
---

# Run a swarm in Faire/backend

Follow the shared `/swarm` workflow except where this skill says otherwise. Backend workers
start from `green` but target `main` for PRs and can use the readiness and approval exceptions below.

## Backend defaults

- **Use the right refs.** Fetch `origin/green` and branch workers from it per
  [AGENTS.md](../../../AGENTS.md). Use freshly fetched `origin/main` as the branch point
  only if a target file has landed on `main` but not `green`. For independent swarm PRs,
  always set `base_branch: "main"`, regardless of branch point.
- **Settle SOX scope once.** Use planning or the pilot to confirm whether `faire-compliance/sox`
  is required, then record the decision in the batch brief. If the check is advisory
  (`isRequired: false`, as seen on `pure-refactor` PRs), don't request SOX reviews on each PR.
- Follow [run-bazel](../run-bazel/SKILL.md): build touched packages, run their Detekt targets,
  and run relevant targeted unit or component tests. A filtered `bazel test` can exit 0 without
  running any tests; verify a non-zero executed count for each intended target in its `test.xml`.
- Check the current PR head for required checks; they can vary by diff.
- For PRs subject to SOX review dismissal, avoid discretionary pushes after human approval.
  SOX-exempt changes can retain approvals. After a fix push, check the review state and
  request re-approval only if it was dismissed and is still required.
- An active [FSR waiver](../../../.fsr.yml) of human approvals on the current head
  satisfies `/swarm`'s default approval gate, whether from `pure-refactor` or another waiver.
  Honor any explicit owner requirement for human approval and all other required gates.

## Optional: pure-refactor batches

- **Check whether `pure-refactor` fits.** If the [checker](../../../tools/pure-refactor-check/README.md)
  already covers the rewrite and the PRs qualify under [FSR](../../../.fsr.yml), use `pure-refactor`
  on the pilot. If the rewrite qualifies but isn't covered yet, add a checker rule in a separate PR.
  Backtest it on representative diffs, including a candidate pilot, and verify it rejects behavior
  changes; there's no need to test every batch unit up front. Land the rule and any foundation
  helpers on `main` before opening the pilot PRs, since CI uses the checker from `origin/main`.
  Confirm the label and checks on the pilot before fan-out. For ineligible changes, use normal review.
- **Let workers mark proven refactors ready.** Once the pilot validates that the checker covers
  the rewrite, set `owner_reviews_first: false` for eligible `pure-refactor` batches. This
  supersedes the shared `/swarm` default (`owner_reviews_first: true`) for those batches:
  workers mark their own PRs ready for review after local checks and `pure-refactor-check` pass.
  This changes who marks the PR ready, not its merge requirements.
- Before applying `pure-refactor`, run the local checker against the PR target's merge base, even
  when the branch started from `green`. Refresh `origin/main` if it is stale:

  ```bash
  bazel run //tools/pure-refactor-check -- HEAD --merge-base origin/main
  ```

- On eligible ready PRs, `pure-refactor` plus a passing `dev-backend-pure-refactor-check`
  enables the automated approval path. Address actionable Faire Review findings and get
  `@faire-review[bot]` approval on the current head; a push requires fresh approval.
  [FSR](../../../.fsr.yml) excludes agent instruction and skill changes from this waiver.
  When eligible, `@faire-pr-bot-backend-app[bot]` can rubber-stamp the PR, clearing
  `Fairely specific requirements` and `Service Boundary` (which reports “Approvals waived by FSR”).
  Verify the waiver on the pilot; never apply `fsr` or `merge-without-fsr` without explicit owner
  confirmation.
