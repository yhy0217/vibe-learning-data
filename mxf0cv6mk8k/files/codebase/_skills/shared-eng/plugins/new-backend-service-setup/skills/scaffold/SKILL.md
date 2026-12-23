---
name: scaffold
description: >-
  Scaffold a brand-new backend service: create the barebones code project in the
  `backend` repo (Bazel targets) and its ECR docker
  repository in `platform-configs`. This is the first executable step of the New
  Service Setup process (the ECR repo and the barebones service). Use this
  whenever someone is standing up a NEW service and needs the initial code
  skeleton and image repository to exist — phrases like "scaffold the <name>
  service", "create the barebones service", "bootstrap a new backend service",
  or "create the initial code skeleton for <name>". Do NOT use when the service
  directory already exists and the user only wants CI or infra (use `buildkite-ci`
  or `provision-infra`), nor for adding a sub-project to an existing
  service (that's `create-service-project` in the backend repo alone) — use this
  only for a net-new top-level service that also needs an ECR repo.
metadata:
  product_area: INFRA
  id: 6d55de11-163e-4ba4-95b0-2b26a8a61216
  version: 1
---

# Scaffold Service

Create the two things a new service needs before CI can build and push an image:
its **code skeleton** in `backend` and its **ECR docker repository** in
`platform-configs`. This is the first executable skill in the New Service Setup
flow; everything downstream (CI, deploy, DB, release) depends on these existing.

This skill is a thin wrapper. The heavy lifting for the code skeleton already
lives in the backend repo's `create-service-project` skill — do not
reimplement it. This skill's value is (a) driving that skill for a _top-level_
service, and (b) adding the ECR repo that lives in a different repo entirely.

## Tools / integrations needed

GitHub (opens PRs in `backend` and `platform-configs`) and the `create-service-project`
skill (it runs `new_project.py` / Bazel), which lives in a `Faire/backend`
checkout. No Spacelift, Linear, or Datadog needed here.

This skill's work spans two repos, neither of which is guaranteed to already be
checked out:

- **Step 1 (backend code skeleton)** needs a `backend` checkout with
  `create-service-project` available and working — it runs `new_project.py` and
  Bazel, so a bare clone is not enough (no Bazel cache, no toolchain).
- **Step 2 (ECR repo)** needs a `platform-configs` checkout.

**If a repo you need is missing, stop that step and tell the user which repo and
why** — don't clone it. Do whichever step you can and report the other as blocked
on the missing checkout; the two steps are independent PRs in different repos.
A missing repo means the environment isn't set up for this work, and cloning
hides that until it fails somewhere worse. Ask them to point at the existing
path or set the repo up first. If the driver passed you paths, use those.

## Input

- `service_name` — the confirmed, permanent service name. Hard **16-character
  limit** (downstream SQS queue / database name limits). The `backend` project
  directory must match this name exactly.

If invoked directly (not by the driver) and `service_name` wasn't provided, ask
for it once and confirm the 16-char limit before doing anything. Never invent a
name. If invoked by the driver, it passes `service_name` — don't re-ask.

## Repos touched

| Repo               | Change                                                     | Why                          |
| ------------------ | ---------------------------------------------------------- | ---------------------------- |
| `backend`          | New top-level project dir                                  | The service's code skeleton  |
| `platform-configs` | Add repo to `infra/terraform/platform/docker-repos/ecr.tf` | Where CI pushes built images |

## State check first (idempotency)

This skill can be re-run at any time and must converge, not duplicate. Before
doing any work, probe the real world and only act on what's missing:

0. **Name-collision check (do this first).** Confirm the name isn't already taken
   by an unrelated resource before scaffolding — a collision means the name needs
   rethinking, not a merge conflict to fight. Check for: an existing
   `backend/<service_name>/` owned by a different effort, an unrelated
   `platform-configs/infra/terraform/**/<service_name>/` directory (e.g. the
   global `infra/terraform/platform/misc/` resources dir is a real example that
   collides with a service literally named `misc`), an existing Buildkite pipeline
   or ECR repo, or another service/Slack channel of that name. The repo checks are
   greps/GitHub-search over `backend` and `platform-configs` (the ECR entry lives
   in `docker-repos/ecr.tf`, pipelines in `git-repo-backend-apps/env.*.yaml`).
   Slack channels aren't reachable this way — if you have no Slack access, say
   which checks you couldn't run and ask the user to confirm those, rather than
   silently treating them as clear. If anything collides, stop and surface it to
   the user rather than proceeding.
1. **Backend project** — does `backend/<service_name>/` exist, and does its
   `src/main/kotlin/BUILD.bazel` have a `faire_service_image` target (not just
   the bare `kt_jvm_library_with_faire_plugins` stub `new_project.py` leaves
   behind)? A dir with only the stub is **not** done — the image target, app
   entry point, and module are still missing.
2. **ECR repo** — does `platform-configs/infra/terraform/platform/docker-repos/ecr.tf`
   contain a `"backend/<service_name>"` entry in the `repos` map?

If both are already true, report "already satisfied" and stop. If some are
true, do only the missing pieces. Also check for an **open PR** for this service
in either repo (search by branch/title); if one exists, surface its URL and note
which pieces it already covers. To continue it: check out that branch and add the
missing changes as a **new commit**, then push — never amend, rebase, or
force-push commits already on it. The two repos are separate PRs; don't mix
`backend` and `platform-configs` changes onto one branch. If the branch belongs to
someone else, ask the user whether to push to it or open your own PR instead of
pushing to it unasked.

## Steps

### 1. Backend code skeleton (in the `backend` repo)

Invoke the **`create-service-project`** skill (via the Skill tool, in the
`backend` checkout) for a top-level service, passing `service_name`. It runs
`scripts/new_project.py <service_name>` to create the source dirs and Bazel
`BUILD.bazel` stubs, coordinates `service-layout` for placement, and validates
with `run-bazel`. Do not reimplement those steps here; defer to it.

`new_project.py` only produces an empty `kt_jvm_library_with_faire_plugins`
target and source dirs — **not a buildable, deployable container**. Buildkite
and `provision-infra` both expect a real image target to exist, so you
must add the following yourself in the same PR (model on the reference PR
below, e.g. `agent-dojo`'s `src/main/kotlin/BUILD.bazel`):

- **ProductArea** — every service must map to a valid `ProductArea`. Check
  `protos/protos-backend-logging/src/main/proto/faire/logging/product_area.proto`
  for an existing entry that fits; only if none does, add a new one in the same PR
  (see example PR below). Don't skip this — the service's `product_area_default`
  must reference a real enum value. **If the name doesn't clearly map to one
  entry** (or several could fit), ask the user which team/pod owns the service and
  pick from that — don't guess, and don't leave `product_area_default = "TODO"`.
  A new entry also needs an owning `pod`, which is the same question.
- **App entry point** — a `fun main(args: Array<String>)` that calls
  `FaireMiskApplication(ProductArea.<X>, createAppModule(::<Service>AppModule, <SERVICE>_APP_NAME)).run(args)`.
- **Module class** — a `KAbstractModule` installing `ConfigModule` and
  `FaireMiskServiceModule` at minimum (add persistence/task-persistence modules
  once `database-setup` runs).
- **Config class + resources** — a `Config` data class plus
  `<service>-common.yaml` / `-development.yaml` / `-testing.yaml` resources.
  Copy `agent-dojo`'s (the reference PR below) and rename. Ports are **not**
  per-service — each service runs in its own pod, so use the standard
  `port: 8080` / `health_port: 8008` in `-common.yaml`, and `0` in
  `-testing.yaml` so parallel tests don't collide. Don't hunt for an "unused"
  port.
- **`BUILD.bazel` additions** in `src/main/kotlin/BUILD.bazel`: a `java_binary`
  target (`main_class` pointing at the entry point) and a `faire_service_image`
  target (`service_name = "<service_name>"`) — this OCI image target is what CI
  actually builds and pushes; without it there's nothing for `buildkite-ci` to
  push into the ECR repo from step 2.
- **Detekt wiring** — a `<service>_detekt_main` macro call and an empty
  `config/detekt-baseline.xml`, copied from a sibling.

Example PR (created by following this exact step):
`Faire/backend#279575` (`agent-dojo`) — adds the barebones service, the
`ProductArea` entry, and all of the above (app entry point, module, config,
image target, detekt wiring).

### 2. ECR docker repository (in the `platform-configs` repo)

Add `"backend/<service_name>"` to the `repos` map in
`infra/terraform/platform/docker-repos/ecr.tf`, placed alphabetically, using the
standard 30-day lifecycle rule that sibling backend services use:

```hcl
"backend/<service_name>" = { lifecycle_rules = local.keep_30_days_of_images_rules }
```

Example PR: `Faire/platform-configs#42856` (single-line addition).

## Human action / pause points

- **PR review + merge.** Both changes go through normal PRs. Open them, then this
  skill's job for the local change is done — surface the PR links and note that
  CI (`buildkite-ci`) needs the ECR repo to exist before it can push an image, so
  the ECR PR should land first.
- **No Spacelift confirm needed here.** The `docker-repos` change applies without
  a manual production gate; the backend change is code, not infra.

## Completion — what to report

When done (or resumed to done), report which **project issues** this skill
satisfied so the driver can mark them:

- **Create ECR docker repository** → satisfied when the `ecr.tf` entry exists
  (PR merged).
- **Create barebones service** → satisfied when `backend/<service_name>/`
  exists (PR merged).

Report each as `satisfied` / `pr-open` / `not-started` with the PR link, so the
driver reconciles both issues even though it invoked one skill.

## Verify (postcondition)

Re-run the state check. The skill is done only when: the backend dir exists
with a real `faire_service_image` target (not just the bare stub), and `ecr.tf`
contains `backend/<service_name>`. If any PR is still open (not merged), report
`pr-open` rather than `done` — a merged PR is the real signal, not an opened
one.
