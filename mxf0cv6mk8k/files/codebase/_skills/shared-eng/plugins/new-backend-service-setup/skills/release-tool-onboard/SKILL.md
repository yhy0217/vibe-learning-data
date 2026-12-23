---
name: release-tool-onboard
description: >-
  Onboard a new backend service to release-tool so it can be deployed, setting
  deployment_type FAIRE_RELEASE in its release-tool project config. Part of New
  Service Setup. Use whenever a provisioned service needs to become
  deployable — phrases like "onboard <service> to release-tool", "enable deploys
  for <service>", "add <service> to release-tool", "make <service> shippable",
  "set up FAIRE_RELEASE for <service>". Separate from provision-infra:
  infra makes the service exist, this makes it deployable, and it applies via a
  different Spacelift stack (tools2) with its own confirm.
metadata:
  product_area: INFRA
  id: 396cba55-236a-4fd0-a8a9-3e7b2db78c6e
  version: 1
---

# Release-Tool Onboard

Wire the service into Faire's deploy system so new versions can be shipped.
Without this, the infra from `provision-infra` exists but there's no way
to roll out builds to it.

## Tools / integrations needed

GitHub (platform-configs PR), Spacelift (`release-tool`/`tools2` apply confirm),
and the release-tool UI (to verify the service is selectable).

This skill's work is entirely in `platform-configs`. If no checkout is reachable,
**stop and tell the user** — don't clone it. A missing repo means the environment
isn't set up for this work, and a bare clone has no Spacelift/terraform context,
so it fails later and further from the cause. Ask them to point at the existing
path. (Reading one file to answer a state check doesn't need a checkout — use
GitHub file fetch.) If the driver passed you a path, use that.

## Input

- `service_name` — confirmed service name.

## Prerequisite

The service's `platform-configs` deployment directory
(`infra/terraform/<pillar>/<service_name>/`) must already exist — release-tool
deploys the rollouts it defines, so there's nothing to onboard without it. If
it's absent, stop and tell the user to run `provision-infra` first.

## Repo touched

`platform-configs` — the release-tool project config at
`infra/terraform/engineering/release-tool-configs/tools2-projects/<service_name>.yml`,
plus the onboarding steps from the release-tool onboarding guide. Example PR:
`Faire/platform-configs#43416`.

## State check first (idempotency)

- Does
  `infra/terraform/engineering/release-tool-configs/tools2-projects/<service_name>.yml`
  exist with `deployment_type: FAIRE_RELEASE`?
- Has the `release-tool` Spacelift stack applied the change?
- Does the service actually appear in release-tool? This is the observable proxy
  for "onboarding complete" — the three checkable conditions are: the YAML exists
  with `deployment_type: FAIRE_RELEASE`, its PR is merged, and the `release-tool`
  stack shows Applied. Treat those as the minimum bar; if the Notion onboarding
  guide is reachable and lists more, check those too.

Do only what's missing; continue any open PR.

## Steps

Key steps (self-sufficient summary — see the
[release-tool onboarding guide](https://app.notion.com/p/a33c523db3ea4120af0d37c45ad4e5b7#28351f82444f43d58685be48667f204f)
for full detail, and follow it if these have drifted):

1. Create the project config
   `infra/terraform/engineering/release-tool-configs/tools2-projects/<service_name>.yml`
   The file is more than one key. Read **two or three** siblings in that
   directory (e.g. `orders.yml`, `agent-dojo.yml`) to see which fields are
   structural versus service-specific, then write a new file from that pattern —
   don't copy one verbatim, or you'll inherit its custom checks/environments.
   Fields to fill: `project_name`, `repo_info` (`repo_owner: faire`,
   `repo_name: backend`), `service_name`, `trunk_branch_name`, `checks`
   (`require_one_of` the service's Buildkite check names, e.g.
   `buildkite/main-backend-<service>`), `rollout_names`,
   `project_environments`, and `auto_release_configs`.

   **`rollout_names` must match what `provision-infra` actually
   created** — release-tool won't deploy a rollout that doesn't exist. Look them
   up in the service's `platform-configs` deployment dir (the `faire_misk_app` /
   rollout config) rather than assuming. The default web/worker split yields
   `<service>-web` / `<service>-worker`, but a service that opted out of the
   split has a single rollout named for the service. If you can't find them,
   stop and ask — don't fall back to the default pattern on a guess.

2. Set `deployment_type: FAIRE_RELEASE` in it (services use the Faire Release
   deployment type).
3. Open a PR against `platform-configs` and complete any remaining
   onboarding-guide steps.

## Human action / pause points

- **PR review + merge** — this skill opens the `platform-configs` PR but doesn't
  merge it. Surface the link and tell the user it needs review + merge; nothing
  below happens until it lands.
- **`release-tool` is a `tools2` (production) Spacelift stack.** After merge the
  run **pauses for a manual Confirm in Spacelift**. Pause and instruct the user to
  confirm the run; resume only once the `release-tool` stack status shows
  **Applied** (not Planning/Failed) — ask them to share the run status or confirm
  it directly.

## Completion — what to report

- **Enable deployments (add to release-tool)** → satisfied when the config
  exists, onboarding is done, and the `release-tool` stack has applied.
  Report `pr-open`, `awaiting-spacelift-confirm`, or `done`.

## Verify (postcondition)

Confirm the service is actually selectable/deployable in release-tool — not just
that the YAML merged. This is a web UI you almost certainly can't reach, so don't
burn a step trying: **ask the user** to open release-tool, look for
`<service_name>` in the project/service list, and confirm it's there. Don't report
`done` until they do.

Note this verifies the service is **deployable**, not that it has been deployed —
a first deploy is a separate manual action (see the `driver` skill, and
`expose-web-api`'s prerequisite).
