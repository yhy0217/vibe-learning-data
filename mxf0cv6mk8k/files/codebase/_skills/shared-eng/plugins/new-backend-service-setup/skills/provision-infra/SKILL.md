---
name: provision-infra
description: >-
  Provision a new backend service's infrastructure in `platform-configs`: the
  service directory that creates its deployment (web/worker pods per env) plus
  supporting AWS resources, wired to Faire Release. Part of New Service Setup.
  Use whenever a service's code skeleton exists and it now needs
  real infra to deploy onto — phrases like "provision infra for <service>",
  "create the platform-configs service", "set up the deployment for <service>",
  "get <service> deployable", "create service in platform-configs". This skill is
  DB-agnostic — it does NOT configure
  MySQL/RDS sharing (use `database-setup`) or release-tool onboarding (use
  `release-tool-onboard`); it creates the deployment scaffolding those depend on.
metadata:
  product_area: INFRA
  id: f2ca0161-3134-476f-9800-c3da4a9e097d
  version: 1
---

# Provision Service Infra

Create the service's platform-configs directory: the deployment (web + worker
components across environments), the Spacelift wiring so those stacks plan and
apply, and any always-needed AWS resources. After this lands, the service exists
as real infrastructure — it's the difference between "code in a repo" and "a
thing that can run in the cloud."

Keep this skill **DB-agnostic**. Database choice is a branch handled by
`database-setup` (fresh MySQL vs. sharing an existing MySQL — the monolith's), so a service that
needs neither still uses this skill unchanged. Release-tool onboarding is a
separate concern (`release-tool-onboard`) because it applies via a different
Spacelift stack with its own confirm gate.

## Tools / integrations needed

GitHub (platform-configs PR) and Spacelift (to confirm the production stack
applies). No Linear or Datadog needed here.

This skill's work is entirely in `platform-configs`. If no checkout is reachable,
**stop and tell the user** — don't clone it. A missing repo means the environment
isn't set up for this work, and a bare clone has no Spacelift/terraform context,
so it fails later and further from the cause. Ask them to point at the existing
path. (Reading one file to answer a state check doesn't need a checkout — use
GitHub file fetch.) If the driver passed you a path, use that.

## Input

- `service_name` — confirmed service name (must match `backend/<service_name>/`).
- Owning **pillar** and **pod / product_area** (needed for `common_local_vars`
  and the pillar's Spacelift `projects.yaml`). Ask once if not supplied.

## Prerequisite

`backend/<service_name>/` and the service's ECR repo entry must already exist —
the deployment references the service and pulls its image, so provisioning before
the code/ECR exist is pointless. If absent, tell the user to run
`scaffold` first.

## Repo touched

`platform-configs` — a new service directory under the owning pillar (copy an
existing sibling and customize), plus edits to `common_local_vars` and the
pillar's Spacelift `projects.yaml`.

Example PRs: `Faire/platform-configs#43223` (service dir), `#43222`
(`common_local_vars`). Adding your own RDS (if needed) is `#6088` — but that's
`database-setup`'s job, not this skill's.

## State check first (idempotency)

Probe before acting; do only what's missing:

1. Does the service's platform-configs directory exist (copied + customized)?
2. Is the pod/product_area present in `common_local_vars` (and `module_version`
   bumped)?
3. Is `.terraform.lock.hcl` present?
4. Is `.opentofu-version` present?
5. Do `.opentofu-version`, `required_version` in `main.tf`, and
   `terraform_version` in the pillar `projects.yaml` all match? (These three map
   to distinct remediation steps below.)
6. Is the project listed in the pillar's Spacelift `projects.yaml`?
7. Is `deployment_type = "release"` set in `app.tf`?
8. Have the stacks actually **applied** (not just merged)?

Search `platform-configs` for an existing open PR for this service before opening
one (e.g. `repo:Faire/platform-configs is:pr is:open <service_name>`, or by branch
name) and continue it rather than duplicating. If you instead find a **merged** PR
but the stacks haven't applied, the work is already landed — skip ahead to the
Spacelift confirm rather than re-doing it.

## Steps

Create the service dir by copying an existing sibling in the same pillar and
customizing. In dependency order:

1. **`common_local_vars`** — if the pod/product_area is new, add it and bump
   `module_version` first (other modules consume it). Example `#43222`.
2. **Service directory** — deployment config; keep the default **web/worker
   split** unless there's a strong reason not to. Redis and other extras only if
   truly needed — keep the first commit minimal.
3. **Lockfile** — generate `.terraform.lock.hcl` by running, from the repo root:

   ```bash
   cd <service-dir> && tofu init -backend=false && \
     tofu providers lock -platform=linux_amd64 -platform=darwin_arm64
   ```

   Commit the generated file. Both platforms are required — omitting one causes
   plan failures on the other architecture. If this exits non-zero (no `tofu`
   binary, provider-registry auth failure), don't retry blindly: surface the error
   and ask `#platform-task-requests` to run `tf init` for the service instead.

4. **`.opentofu-version`** — use the `terraform_version` already in the pillar's
   `projects.yaml` as the canonical value, and set `.opentofu-version` and
   `required_version` in `main.tf` to match it exactly. Mismatches cause plan
   failures.
5. **Pillar Spacelift `projects.yaml`** — add the project with its
   `preproduction_workspaces` / `production_workspaces` so Spacelift creates and
   plans the stacks, e.g.:

   ```yaml
   <service_name>:
     preproduction_workspaces: [staging2, prerelease]
     production_workspaces: [production]
     owner: <pillar>
     terraform_version: <version>
   ```

6. **`deployment_type = "release"`** in `app.tf` (Faire Release).

## Human action / pause points — READ THIS

**PR review + merge first.** This skill opens the `platform-configs` PR but
doesn't merge it — surface the link and tell the user it needs review + merge.
Everything below only starts once it lands.

Merging the PR is **not** the finish line either. Spacelift applies per stack, and
the gate depends on workspace type:

- **preproduction / internal** workspaces → **autodeploy** on merge, no action.
- **production** workspaces → the run **pauses for a manual "Confirm" in
  Spacelift**, and requires preproduction to apply first. A multi-region service
  (e.g. `production` + `production_eu-central-1`) pauses **once per production
  workspace** — expect more than one confirm.

So after merge: **pause and instruct the user to confirm each production run in
Spacelift**, then verify the applies landed before reporting done. This is the
main human gate in the whole flow — do not skip or assume it happened.

## Completion — what to report

- **Create service in platform-configs** → satisfied
  only when the PR is merged **and** all production stacks have applied
  (confirmed in Spacelift). Report `pr-open`, `awaiting-spacelift-confirm`, or
  `done` accordingly, with the PR link and which stacks still need confirming.

## Verify (postcondition)

Re-run the state check, and specifically confirm the service's Spacelift stacks
show a successful apply in every environment — a merged PR with an unconfirmed
production run is **not** done. If a production stack is still awaiting confirm,
stay in `awaiting-spacelift-confirm`.
