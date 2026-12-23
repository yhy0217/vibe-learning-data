# new-backend-service-setup

Stand up a brand-new backend service end to end.

**Backend (Misk/Kotlin) services only.** Every step assumes the `backend`
monorepo's conventions — Bazel targets, `faire_service_image`, Hibernate
persistence, api-dumper, the `backend` Buildkite pipelines. There's no frontend
or Node-service path here.

Start with the **driver** — it sequences everything, reads live state to decide
what's next, and stops cleanly at each human or Spacelift gate. Or invoke any
sub-skill directly when you only need that one step (just CI, just the DB).

## Skills

- **driver** — orchestrates the whole flow. Works with or without a Linear
  project. Stateless and resumable: re-run it any time and it re-derives what's
  left from live state.
- **scaffold** — the barebones code project in `backend` (delegates to that
  repo's `create-service-project`) plus its ECR docker repo in
  `platform-configs`.
- **buildkite-ci** — creates the pipeline in test mode, then (after a 1–2 day
  soak proving CI is green) promotes it to a required check. Re-entrant across
  that gap.
- **provision-infra** — the `platform-configs` service directory that defines
  the deployment (web/worker pods per env) and its Spacelift wiring.
- **database-setup** — four mutually exclusive modes (fresh MySQL, share the
  monolith's MySQL, CockroachDB, DynamoDB), plus the one verified
  share-existing + CockroachDB combination for a monolith cutover. Skip it
  entirely if the service needs no database.
- **release-tool-onboard** — makes the service deployable via release-tool
  (`deployment_type: FAIRE_RELEASE`). Deployable is not the same as deployed.
- **observability** — the Datadog log index entry (required) and custom
  Prometheus metrics (optional).
- **expose-web-api** — api-dumper wiring so the service's endpoints and protos
  are reachable through web-api, plus ingress routing if the routes are new.

## Expected environment

The flow spans two repos: most steps work in `platform-configs`, and `scaffold`
/ `expose-web-api` also need `backend`. Run this where both are checked out. If
one is missing the skills stop and tell you rather than cloning it — a missing
repo usually means the environment isn't set up for this work, and a bare clone
has no Bazel cache, toolchain, or Spacelift context.

## Installation

### Claude Code

```bash
/plugin marketplace add faire/shared-eng
/plugin install new-backend-service-setup@faire-shared-eng
/reload-plugins
```

### Cursor

```bash
/add-plugin new-backend-service-setup
```
