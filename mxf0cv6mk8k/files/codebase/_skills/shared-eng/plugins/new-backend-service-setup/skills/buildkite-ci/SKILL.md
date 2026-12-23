---
name: buildkite-ci
description: >-
  Set up a new backend service's Buildkite CI and eventually make it a required
  check. Part of New Service Setup. Use whenever a new service needs CI wired
  up — phrases like "set up CI for <service>", "create the buildkite pipeline",
  "make CI mandatory for <service>", "get <service>'s tests running as a
  required check". This skill is RE-ENTRANT: it runs in two phases separated by
  a soak period, so it may stop partway and be resumed days later — that gap is
  expected, not an error.
metadata:
  product_area: INFRA
  id: 587cca64-0ecd-4d0e-a251-f99304145935
  version: 1
---

# Buildkite CI

Get the service's CI running and eventually required. This is two phases with a
deliberate **1–2 day soak** between them — long enough for CI to prove stable
and for other developers to rebase onto the new project. Because a skill can't
sleep for two days, this skill is **re-entrant**: it detects which phase applies
from live state, does that phase, and if CI isn't yet stable it stops cleanly and
asks to be re-run later. The gate is a **real check** (query CI history), never a
timer.

## Tools / integrations needed

GitHub (platform-configs PRs), Spacelift (spacelift-cicd apply confirms), Datadog
CI (to check the pipeline's green history for the soak gate), and the Buildkite UI
(to confirm the pipeline appears).

This skill's work is entirely in `platform-configs`. If no checkout is reachable,
**stop and tell the user** — don't clone it. A missing repo means the environment
isn't set up for this work, and a bare clone has no Spacelift/terraform context,
so it fails later and further from the cause. Ask them to point at the existing
path. (Reading one file to answer a state check doesn't need a checkout — use
GitHub file fetch.) If the driver passed you a path, use that.

## Input

- `service_name` — confirmed service name.
- CI agent regions — two regions, supplied by the user or inferred by inspecting
  a sibling service's existing `env.<sibling>.yaml` `agent_clusters` (don't invent
  them).
- A service emoji — ask the user to pick one (options:
  <https://github.com/buildkite/emojis>). If they have no preference, suggest one
  that fits the service name and confirm it; don't silently invent one.

## Prerequisite

The `backend` project directory and its ECR repo entry
(`platform-configs/infra/terraform/platform/docker-repos/ecr.tf`) must already
exist — the pipeline builds that project and pushes to that ECR repo. The ECR PR
in particular should be merged before phase 1 (CI has nowhere to push
otherwise).

## State check first (which phase are we in?)

Probe live state and route:

1. Does an `env.<service_name>.yaml` exist in `git-repo-backend-apps`, and is the
   service in `internal_workspaces` in the spacelift-cicd `projects.yaml`?
   - **Neither** → **Phase 1**.
   - **Exactly one** (yaml exists but the service isn't in `projects.yaml`, or
     vice versa) → a partially-landed or conflicted Phase 1. Don't proceed to
     Phase 1 (you'd duplicate the half that exists) and don't treat it as done.
     Report which half is missing and stop.
2. **Config present but the pipelines don't exist in Buildkite yet?** This is the
   post-merge / pre-apply state: the Phase 1 PR merged, so the config entries
   exist, but the spacelift-cicd (`tools2`, production) apply is still **awaiting
   a manual Confirm**, so the pipelines haven't been created. Don't fall through
   to the green-history check (there are no builds to judge). Report
   `awaiting-spacelift-confirm`, tell the user to confirm the Phase 1 apply in
   Spacelift, and stop.
3. Pipelines exist in Buildkite. **Check the override state _before_ judging on a
   red — the right action for a red pipeline depends on whether it's still in test
   mode or was already promoted.** Are the `publish_commit_status` /
   `trigger_pipeline_action` overrides still present?
   - **Overrides present (still test mode / soaking):** is CI **consistently
     green** over the last 1–2 days (see "Judging consistently green" below)?
     - Not consistently green yet → **classify the reds before just waiting**:
       is it the **same** failure (build error, missing target, invalid pipeline
       config) recurring across most/all builds regardless of which PR? That's
       **deterministic** — more soak time won't fix it; report what's broken (the
       recurring error) and stop. Only genuinely intermittent, PR-specific reds
       are the normal "soak still in progress" case
       → stop and ask to resume once more time has passed.
     - Consistently green → **Phase 2**.
   - **Overrides gone (already promoted to required):** not a further phase —
     Phase 2 already finished this skill's active work. This branch exists only
     so the skill diagnoses state correctly instead of misreading a required
     pipeline as still needing setup; it never takes action here beyond
     reporting.
     - CI required + consistently green → **already satisfied**, stop.
     - CI **not** consistently green → **don't assume early promotion** — a
       pipeline that was correctly promoted long ago can also regress later (a
       new flaky test, an infra incident, a breaking change on `main`). Get two
       dates: when the overrides were removed (the merged PR / Spacelift apply)
       and when CI started failing. Was there ever a sustained green stretch
       between them?
       - **No green stretch — red from (about) the moment it was promoted** →
         it was promoted before the soak proved anything, and a flaky pipeline
         may **already be blocking backend PRs**. Warn the user it was promoted
         early, and advise either re-adding the overrides (back to test mode) or
         monitoring CI closely until it stabilizes.
       - **Green for a sustained stretch after promotion, red only recently** →
         this is a **regression on an already-required pipeline**, not this
         skill's early-promotion case. Don't suggest reverting to test mode —
         that hides a real regression from a check everyone already relies on.
         Report it as a CI health issue for the team to investigate/fix, same as
         any other required check going red.

       ("Sustained" ≈ at least the 1–2 day soak window this skill is built
       around; if the stretch is shorter or you can't tell, treat it as the
       early-promotion case — the safer read.) Either way: stop, don't touch the
       config yourself.

### Judging "consistently green"

Don't eyeball a single build or your own PR — assess the **pipeline's
reliability across many real PRs**. Two views:

- **Buildkite** (`https://buildkite.com/faire`) — the service's pipeline →
  Builds list, all branches (not just yours), over the last 1–2 days. Each
  service has three pipelines: `dev/backend/<service>`,
  `merge-queue/backend/<service>`, `main/backend/<service>`. The URL slug is the
  name with `/` → `-`, so the direct link is
  `https://buildkite.com/faire/main-backend-<service>` (e.g.
  [main-backend-orders](https://buildkite.com/faire/main-backend-orders)). Watch
  the `main/backend/<service>` pipeline for the post-merge green signal.
- **Datadog CI → Pipeline Executions** — filter by pipeline name to get the
  green-rate across everyone's PRs, then group by `@ci.status`:

  ```text
  @git.repository.id_v2:"github.com/faire/backend" @ci.pipeline.name:*<service_name>*
  ```

  URL:
  `https://app.datadoghq.com/ci/pipeline-executions?query=%40git.repository.id_v2%3A%22github.com%2Ffaire%2Fbackend%22%20%40ci.pipeline.name%3A%2A<service_name>%2A`
  (build the link from this query — don't trust a saved deep link). Buildkite
  pipeline names are
  `dev/backend/<service>`, `merge-queue/backend/<service>`,
  `main/backend/<service>`.

Ready when **all** hold:

- **Enough sample:** a couple dozen builds spanning **several different
  PRs/authors**, not 5 builds off one branch.
- **Every red traces to that PR's own code** (a test the diff actually broke).
  The blocker is **infra/flake** failures — OOM, timeout, agent/cluster/setup
  errors, or builds that pass on a plain re-run with no code change.
- **No recurring/systematic flake:** a single isolated infra blip is fine
  (runners die occasionally); the **same** infra failure hitting multiple
  _unrelated_ PRs is not — fix it before promoting.
- **`main` is green:** post-merge `main_pipeline` builds pass, confirming it's
  solid on integrated code, not just on branches.

If any fail → stay in Phase 1: report what's still flaky and ask to resume later.
It's a judgment call, but the bar is "the only reds are genuine code failures,
and `main` is green" — not literally zero flakes ever.

Search for an existing open PR and continue it rather than duplicating.

## Phase 1 — create pipeline in test mode

In `platform-configs` (example PR `#22311`):

1. Add `env.<service_name>.yaml` in
   `infra/terraform/platform/git-repo-backend-apps` (model on
   `env.shipping.yaml`): pick an emoji; under `env_vars` set
   `TEST_DISTRIBUTION_NUM_WORKERS: 1` and `ALWAYS_BUILD_DOCKER: "true"`; set
   `agent_clusters` for `dev_pipeline`, `merge_queue_pipeline`, and
   `main_pipeline` to the two CI regions from the input (or copied from a sibling
   service's `agent_clusters`).
2. **Keep the pipeline non-required (test mode)** — include the
   `publish_commit_status` and `trigger_pipeline_action` overrides in the
   pipeline config so the new, not-yet-stable pipeline is **not** a required
   check. This is the whole point of test mode: it lets CI run and soak without
   blocking backend PRs. Phase 2 removes exactly these overrides to promote it to
   required. If you skip this, the pipeline can land as required immediately —
   skipping the soak and potentially blocking every backend PR while the new
   service's CI is still flaky. For the exact override block, copy from any
   sibling `env.<sibling>.yaml` that **still has both overrides present** (i.e. a
   service that hasn't been promoted yet) — grep the
   `git-repo-backend-apps` dir for `publish_commit_status` to find one. If every
   sibling has already been promoted, use example PR `#22311`, which added them.
3. Add the service to `internal_workspaces` for `git-repo-backend-apps` in the
   spacelift-cicd `projects.yaml`.
4. Get the PR approved and **applied in Spacelift** — the pipelines then appear
   in Buildkite.

Then **stop**: tell the user CI is live in test mode and to re-run this skill in
1–2 days once builds are consistently green. This is a normal pause, not a
failure.

## Phase 2 — make CI mandatory

Only once CI is verified stable:

1. Confirm CI meets the "Judging consistently green" bar above (sample across
   many PRs, reds only from PRs' own code, no recurring flake, `main` green).
2. Remove the `publish_commit_status` and `trigger_pipeline_action` overrides
   from the pipeline config so it becomes a required check (example PR `#20346`).
3. Apply via Spacelift.

**How "required" actually works — and what you almost never need to touch.**
The `backend` repo's branch protection (the
`github_repository_ruleset "backend_main"` in `platform-configs`'s
`infra/terraform/platform/git-repo-backend/repo.tf`) has **one** Buildkite
required check for the whole monorepo — `buildkite/dev-backend-trigger` — which
fans out to a per-service build/test step. The file even comments that "requiring
individual status checks would require a separate rule for each service." So a
service isn't gated by making its _own_ status individually required; it's gated
through that shared trigger. The test-mode overrides are exactly what keep the
new service's builds **out** of the trigger's blocking result during the soak
(`trigger_pipeline_action: async` fires it without waiting;
`publish_commit_status: false` hides its status). Removing them (steps 2–3) makes
the service's build participate in — and block through — the already-required
trigger. That's why you do **not** add a per-service `required_check` entry:
override removal alone is sufficient. Add an explicit
`required_check { context = "buildkite/…-backend-<service>" }` block to
`backend_main` **only** in the rare case a service needs an always-blocking gate
beyond the shared trigger (a `platform-configs` PR applied via Spacelift like any
other).

## Human action / pause points

- **PR review + merge** — this skill opens the `platform-configs` PR but doesn't
  merge it. Surface the link and tell the user it needs review + merge; nothing
  below happens until it lands.
- **The soak** — phase 1 ends with a hand-back to the user for 1–2 days. Re-entry
  resumes at phase 2.
- **Spacelift confirm** — the spacelift-cicd stack is `tools2` (production), so
  both the phase-1 and phase-2 applies pause for a **manual Confirm in
  Spacelift**. Two applies across the two phases = two confirms.

## Completion — what to report

- **Create Buildkite pipeline in test mode** → satisfied when the pipeline exists
  in Buildkite (phase 1 applied).
- **Make CI mandatory** → satisfied when the overrides are removed and applied
  (phase 2).

Report `phase-1-done-soaking`, `awaiting-spacelift-confirm`, or `done`.

## Verify (postcondition)

Re-run the phase router. Done only when the pipeline is a required check
(overrides gone, applied) — confirm via the pipeline config and a required-check
status on a recent PR, not just a merged config change.
