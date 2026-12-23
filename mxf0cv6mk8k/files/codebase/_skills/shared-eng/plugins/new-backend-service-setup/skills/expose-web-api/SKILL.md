---
name: expose-web-api
description: >-
  Expose a new backend service's endpoints and protos through web-api, using
  api-dumper, and route the new endpoints in ingress-edge if needed. Part of New
  Service Setup. Use whenever a running service's endpoints need to
  be reachable via web-api — phrases like "expose <service>'s endpoints",
  "hook <service> up to web-api", "route <service> endpoints", "run api-dumper
  for <service>", "make <service>'s protos available externally". Requires the
  service to already be deployed and running — `provision-infra` +
  `release-tool-onboard` plus an actual first deploy triggered via release-tool
  (onboarding alone doesn't mean it's deployed) — so there's a live target to
  route to.
metadata:
  product_area: INFRA
  id: 6cb0c3ea-7648-4d55-b306-04a3bbcf2eae
  version: 1
---

# Expose Web API

Make the service's endpoints and protos reachable through web-api. This is done
via the backend repo's **api-dumper** tooling, plus (if the endpoints are new
routes) an `ingress-edge` change in `platform-configs` to point them at the
service.

## Tools / integrations needed

GitHub (`backend` api-dumper PR + optional `platform-configs` ingress PR),
Spacelift (only if `ingress-edge` changes — production confirm), and HTTP access
(curl) to verify an endpoint is reachable.

Step 1 (api-dumper wiring) needs a working `backend` checkout — it runs
`bazel build //:generate_web_api_all`, so a bare clone is not enough. The
optional ingress routing (Step 2) needs a `platform-configs` checkout.

**If a repo you need is missing, stop and tell the user which one and why** —
don't clone it. A missing repo means the environment isn't set up for this work,
and cloning hides that until it fails somewhere worse. Ask them to point at the
existing path or set the repo up first. If the driver passed you paths, use
those.

## Input

- `service_name` — confirmed service name.
- The endpoints/protos to expose.

## Prerequisite

The service must be **deployed and running** — not just deployable. Verify both:

1. Both the service's `platform-configs` deployment directory
   (`infra/terraform/<pillar>/<service_name>/`) and its release-tool config
   (`infra/terraform/engineering/release-tool-configs/tools2-projects/<service_name>.yml`
   with `deployment_type: FAIRE_RELEASE`) exist. Note that the config existing
   only means the service is _selectable_ in release-tool — that is **not** the
   same as having been deployed.
2. A first deploy has actually been **triggered and confirmed successful** via
   the release-tool UI (a manual step; no skill does this automatically).

web-api routes traffic to a live target and api-dumper reflects the running
service's contract, so both matter. If either isn't true — the service isn't
onboarded yet, or it's onboarded but has never actually been deployed — say so
and stop; don't proceed on the assumption that "release-tool-onboard done"
implies "deployed."

**This step is optional.** If the service exposes nothing through web-api by
design — e.g. a worker-only service, or one called only internally by other
services over gRPC — there's nothing to do: report `n/a` and **tell the user
it's being skipped and why**, then stop. Don't open an empty PR. Never skip
silently — a no-op should always be surfaced so the user sees the deliberate
decision.

## Repos touched

| Repo               | Change                                                                                     |
| ------------------ | ------------------------------------------------------------------------------------------ |
| `backend`          | api-dumper wiring (follow `api-dumper/README.md`)                                          |
| `platform-configs` | Route new endpoints in `infra/terraform/platform/ingress-edge/k8s.tf` (only if new routes) |

## State check first (idempotency)

- Already dumped? Grep `//web-api/BUILD.bazel` for `web_api_dump_<service_name>`,
  and the root `BUILD.bazel`'s `generate_web_api_all` target for
  `//web-api:web_api_dump_<service_name>`. Both must be present.
- If new routes were needed, does `ingress-edge/k8s.tf` already route them to the
  service? Grep that file (in `platform-configs`) for the service name.

If both are already true, report `already satisfied` and stop (don't open a no-op
PR). Otherwise do only what's missing; continue any open PR rather than
duplicating.

## Steps

1. Follow the backend repo's [`api-dumper/README.md`](https://github.com/Faire/backend/blob/main/api-dumper/README.md)
   to expose the service's endpoints and protos via web-api. The README is the
   source of truth; concretely the `backend` wiring is:
   - **Register a dump target in `//web-api/BUILD.bazel`** (intentionally in the
     `//web-api` package, _not_ the service's own package — this keeps a proto
     change from fanning bazel-diff impact out to all services):

     ```bazel
     web_api_service(
         name = "web_api_dump_<service>",
         testonly = True,
         runtime = "//<service>/src/main/kotlin:<service>",
         visibility = ["//:__pkg__"],
     )
     ```

     placed alphabetically among the existing entries.

   - **Make the service's main library visible to `//web-api`** — read the
     `visibility` attribute on the service's main library target. If it already
     contains `"//visibility:public"` or `"//web-api:__pkg__"`, nothing to do;
     otherwise append `"//web-api:__pkg__"` (the default from `new_project.py` is
     service-root-only, so this usually **is** needed).
   - **Register it in the aggregate** — add `"//web-api:web_api_dump_<service>"`
     to the `services` list of the `generate_web_api_all` target in the root
     `BUILD.bazel`.
   - **`@Subdomain` caveat** — only add `@Subdomain(...)` to a WebAction if it
     should be served off a dedicated subdomain. Adding it to a previously
     subdomain-less endpoint is a **breaking change for frontend builds** on the
     next web-api pull — coordinate with frontend first.
   - Validate: `bazel build //:generate_web_api_all` succeeds and includes the new
     service's spec.

2. If the new endpoints need routing, add them to the service in
   `infra/terraform/platform/ingress-edge/k8s.tf` in `platform-configs`. Don't
   invent the HCL: read two or three adjacent service entries in that file and
   match their shape (it's Gateway API — `HTTPRoute` / `TrafficPolicy` resources —
   and has been migrated before, so the live file is the only reliable reference).
   If nothing in the file resembles what this service needs, stop and ask the user
   for the intended hostname/path and target port rather than guessing at a
   production ingress config.

## Human action / pause points

- **PR review + merge** — this skill opens PRs (the `backend` api-dumper one,
  and the `platform-configs` ingress one if Step 2 applies) but doesn't merge
  them. Surface the links and tell the user they need review + merge.
- **`ingress-edge` is a production stack.** If you change `k8s.tf`, the merge
  triggers a Spacelift run whose **production workspace pauses for a manual
  Confirm**. Tell the user concretely: "Once the ingress-edge PR merges, a
  Spacelift run pauses at the production workspace — open the ingress-edge stack,
  review the plan, click Confirm, and let me know when it shows Applied." Then
  wait for that before reporting done. If no routing change was needed (api-dumper
  only), there's no Spacelift confirm.

## Completion — what to report

- **Expose endpoints & protos via web-api** → satisfied when the endpoints are
  served via web-api (and any ingress route applied). Report
  `pr-open`, `awaiting-spacelift-confirm`, or `done`.

## Verify (postcondition)

Confirm the endpoints are actually reachable through web-api — not just that the
config merged. Hit one endpoint through web-api (e.g. `curl
https://web-api.<env>.faire.com/<endpoint-path>`) and confirm a non-5xx response;
if you have HTTP tool access, make the request directly and report the status
code. If neither is possible, tell the user to hit one endpoint and report back
before marking the step done.
