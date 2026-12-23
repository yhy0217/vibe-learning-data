---
name: observability
description: >-
  Wire a new backend service into observability: add it to the Datadog log index
  rule, and (optionally) export service-specific Prometheus metrics to Datadog.
  Part of New Service Setup. Use whenever a new service's
  logs or custom metrics need to flow into Datadog — phrases like "add <service>
  to the datadog log rule", "get <service>'s logs into datadog", "set up
  observability for <service>", "export <service> prometheus metrics",
  "add custom metrics for <service>". Post-deploy and non-blocking for launch,
  but needed before the service is trusted in production.
metadata:
  product_area: INFRA
  id: 962a5590-3c67-472a-92d2-bd0503683036
  version: 1
---

# Service Observability

Get the service's telemetry into Datadog. Two parts, both in `platform-configs`:
the **log index rule** (required so the service's logs are indexed) and
**Prometheus metrics** (default metrics already flow; only custom metrics need
work). These are post-deploy — logs and metrics only exist once the service runs.

## Tools / integrations needed

GitHub (platform-configs PRs), Datadog (to confirm the bare name/`service` tag and
verify logs/metrics land), and Spacelift to confirm both applies land — the
log-index one runs on the platform stack and is applied **by the platform on-duty
engineer, not you**; the custom-metrics one runs on the **service's own** stack.
You wait on both; you only trigger the second.

This skill's work is entirely in `platform-configs`. If no checkout is reachable,
**stop and tell the user** — don't clone it. A missing repo means the environment
isn't set up for this work, and a bare clone has no Spacelift/terraform context,
so it fails later and further from the cause. Ask them to point at the existing
path. (Reading one file to answer a state check doesn't need a checkout — use
GitHub file fetch.) If the driver passed you a path, use that.

## Input

- `service_name` — confirmed service name. For `local.sources` you need the
  **bare name**: the value of the service's Datadog `service` tag — the service
  name as it appears in the deploy, without any `faire-` prefix or `_web` /
  `_worker` suffix (for most services this is just the service name itself).
  Don't guess the transform — confirm it by checking the existing entries in
  `local.sources` for the naming pattern, or the service's `service:` tag on a
  log line in Datadog.
- Optional: custom Prometheus metric names to export.

## Repo touched

`platform-configs`:

- `infra/terraform/platform/datadog-log-indexes/main.tf` (`local.sources`)
- `infra/terraform/modules/faire_app_instance/rollout_rollout.tf`
  (`prometheus_metrics_by_service`) — only for custom metrics.

The log-index change is a single list entry — add the bare name to
`local.sources`, keeping the list alphabetically sorted to match the file:

```hcl
  sources = [
    ...
    "<bare-service-name>",
    ...
  ]
```

(Read the live file —
`infra/terraform/platform/datadog-log-indexes/main.tf` in `Faire/platform-configs`
— to see the current list and confirm sort order before editing, rather than
relying on a past PR's diff. `#43420` is one example of this change if you want a
worked reference.)

## State check first (idempotency)

- Is the bare service name present in `local.sources` in `datadog-log-indexes/main.tf`?
- If custom metrics are needed, are they listed under the service in
  `prometheus_metrics_by_service`?

Do only what's missing; continue any open PR.

## Steps

### 0. Confirm the bare name (do this before touching any file)

Verify the bare name by either (a) checking existing entries in `local.sources`
for the naming pattern, or (b) finding a live log line in Datadog Logs filtered by
the service and reading its `service:` tag. Do not proceed on a guessed name — a
mismatch silently breaks log indexing with **no error**, and it's the #1 failure
mode here.

**Pin the target service, don't substitute a lookalike.** Confirm the bare name
_of the service this task is about_. If a similarly-named service already exists
in Datadog (e.g. task says `widgets` but a `widget-server` is deployed), do **not**
silently retarget the existing one — that's a different service with a different
runtime and owner. Confirm with the requester which service is meant before
proceeding.

### 1. Datadog log index (required)

Add the confirmed bare name to `local.sources` in
`infra/terraform/platform/datadog-log-indexes/main.tf`.

### 2. Prometheus metrics (optional)

This part is **optional** — if the service has no custom metrics to export (most
don't), it's a no-op: report this part `n/a`, **tell the user you're skipping it
and why**, and move on. The log index in step 1 is still required regardless.

When custom metrics _are_ needed: this assumes a **Misk** service — first confirm
it is one by checking the service's own module in the `backend` repo for a
`FaireMiskApplication` / `MiskApplication` entry point (typically
`<service>/src/main/kotlin/com/faire/<service>/<Service>App.kt`, the `main()` that
`java_binary`'s `main_class` points at). Misk services already expose the embedded
Prometheus server (`:9090`) and default metrics scrape into Datadog automatically,
so most need nothing here. If the service is **not** Misk, don't assume defaults
flow — flag it to the engineer.

Two things are required for a custom metric, and both must be present or the
metric is silently invisible in Datadog:

1. **Emit it from code** (`backend` repo). The Terraform allow-list only scrapes
   metrics the service already publishes on `:9090/metrics`; it does not create
   them. `FaireMiskServiceModule` auto-installs `PrometheusMetricsServiceModule`
   for prod/staging/sandbox, binding a Micrometer `MeterRegistry` you inject and
   use:

   ```kotlin
   @Inject private lateinit var meterRegistry: MeterRegistry
   // ...
   meterRegistry.counter("<service>_<metric>_count", *tags).increment()
   DistributionSummary.builder("<service>_<metric>_ms").register(meterRegistry).record(v)
   ```

   Keep tags low-cardinality (no user IDs) to protect custom-metric billing. See
   `core/core-webserver/.../load_shedding/limiter/MicrometerMetricsRegistry.kt` for
   the reference pattern. (There is also a newer `BaseMetric`/OpenTelemetry path in
   `core/core-observability` that ships directly to Datadog, bypassing Prometheus —
   use Micrometer only when you specifically want the Prometheus-scrape path.)

2. **Allow-list it** (`platform-configs`). Add the exact emitted metric name(s) —
   including any Prometheus suffixes like `_count`/`_sum` — to the service's entry
   in `prometheus_metrics_by_service` in the `faire_app_instance` module. Names
   must match what `:9090/metrics` actually serves, or the scrape returns nothing.

## Human action / pause points

- **PR review + merge** — this skill opens the `platform-configs` PR(s) but
  doesn't merge them. Surface the links and tell the user they need review +
  merge before the applies below can happen.
- **Log index PR** — get the **platform on-duty engineer to apply the PR** (this
  is their Spacelift apply). Pause and hand off; resume only after the apply
  completes successfully (a green apply on the platform Spacelift stack, or
  explicit confirmation in the PR/Slack thread) before moving to Verify.
- **Prometheus** — if you touch `faire_app_instance`, open a PR in
  `platform-configs`, get it merged, then the change rolls out through the
  service's **own** Spacelift stack (not the platform on-duty stack). Confirm the
  production apply(s) there — one per production workspace, same gate as
  `provision-infra`. Don't mark the Prometheus-metrics step done until it
  applies.

## Completion — what to report

- **Add to Datadog log rule** → satisfied when `local.sources` contains the name
  and the PR applied.
- **Prometheus metrics (optional)** → satisfied (or `n/a` if no custom metrics
  needed).

Report `pr-open`, `awaiting-on-duty-apply`, or `done`.

## Verify (postcondition)

Confirm telemetry actually flows — not just that the config merged:

- **Logs**: in [Datadog Logs](https://app.datadoghq.com/logs), filter by
  `service:<service_name>` and confirm at least one log line lands in the index
  named after the source. If nothing appears within ~10 minutes of the Spacelift
  apply, re-check that the bare name in `local.sources` exactly matches the
  service's log `service` tag (the #1 cause of silent misconfiguration here).
- **Custom metrics** (if configured): in the Datadog Metrics Explorer, query
  `<metric_name>{service:<service_name>}` and confirm a non-zero series returns.
