---
name: service-health-check
description: >-
  Weekly performance, reliability, and cost review of a backend service and the datastores it owns, for
  every service enabled in references/services/. Reads Datadog over the last 7 days, finds issues no
  existing monitor covers (caches, SQL, DynamoDB, JVM and executors, errors and warnings, log/APM/metric
  cost, resource requests and autoscaling), judges whether each one is real and worth fixing, routes it to
  the owning team with a reasoned priority, and files or updates Linear tickets with a stable fingerprint.
  Small, fully specified fixes get the `run-rca` label so Fab auto-fixes them. Measures what each fix
  gained (endpoint latency and errors, datastore load, compute, cost) and stops on any tool failure. Use
  for the scheduled health check, or when asked to "audit <service> health", "find <service> perf/cost issues", or to
  dry-run the check. Supports `mode=dry-run` (report only, default) and `mode=live` (writes to Linear).
metadata:
  id: 1bd3aa03-47e8-41e5-89f8-9bc6da690dd3
  version: 4
  product_area: OBSERVABILITY
---

# Weekly Service Health Check

Keep the bar for a service by catching slow-burning performance, reliability, and cost issues that
real-time monitors do not page on, and getting each one to the people (or agent) who can fix it. This
is not a monitor: thresholds only nominate candidates, and an engineer's judgment decides what becomes
a ticket.

## Inputs

- `service`: a service name from [references/services/](references/services/), or `all` (default) for
  every file with `enabled: true`. Each service gets its own report and its own ticket caps.
- `mode`: `dry-run` (default) or `live`. Dry-run never writes to Linear; it produces the report and the
  draft ticket bodies. Live mode creates, comments on, or reopens Linear issues in the
  service's health project, and posts the run summary as a project update.
- `window`: defaults to the last 7 days, compared against the 7 days before it.

## References

- [services.md](references/services.md): the service file format and the datastore types.
- [checks.md](references/checks.md): what to query, thresholds, and known root causes.
- [triage.md](references/triage.md): is it real, is a ticket worth it, confidence, and priority.
- [ownership.md](references/ownership.md): owner resolution.
- [auto-fix.md](references/auto-fix.md): when a ticket gets `run-rca`, so Fab auto-fixes it.
- [impact.md](references/impact.md): measuring what each fix gained after it deployed.
- [ticket-template.md](references/ticket-template.md): ticket, comment, and report templates.

## Required tools

The run needs every one of these, in dry-run and live mode alike. It never runs degraded: when one is
missing or failing, it stops.

- **Datadog:** `execute_code` with metrics, logs on the Flex tier, spans, Error Tracking, and profiling.
- **Linear:** reading issues, comments, and projects; in live mode, writing them.
- **GitHub:** checkouts of Faire/backend and Faire/platform-configs, and an authenticated `gh api`
  (commits, compare, code and issue search).

**Preflight**, before any check: make one call per capability. A metric query and a Flex log count for
`{services}` that must return data, a span aggregate, an Error Tracking search, a profiling call,
`list_issues(label: "service-health-check", limit: 1)` and `get_project` on the service's
`linear_project`, a file read in each checkout, `gh api "repos/Faire/backend/commits?per_page=1"`, and
one `gh api -X GET search/issues` call. Any error, authentication or permission failure, missing tool,
or empty result where data must exist fails the preflight.

**Stop rule.** When the preflight fails, or a tool fails later in the run (an error that persists after
two retries with backoff, an authentication or permission error, a missing connector or tool), stop at
once:

- Make no further issue writes (create, comment, reopen, label), and never post the weekly summary for
  a partial run. The stop notice below is the only Linear write allowed after a stop.
- Reply with "Run stopped": the tool, the call, the error, the step reached, and in live mode every
  Linear write already made (the next run deduplicates them by fingerprint).
- In live mode, if Linear still works, post a project update that says only "Weekly health check
  stopped: <tool> failed at <step> (<error>). No summary this week.", with the previous update's health.

Not tool failures:

- A wrong query (syntax, an attribute or metric name): fix it and run it again.
- A GitHub 404 or 422 for a SHA, ref, or path that does not exist: that is an answer about the data.
- A check that does not apply (a datastore type with no implemented section, a metric the service does
  not emit, a check in `checks.disabled`): report it under "Not covered" and continue.

## Scope rules

- **Performance, reliability, and cost only.** Incidents that already recovered (outages, error bursts,
  permission or configuration failures that stopped before the run) are out of scope; teams create
  monitors for those when needed. A failure that is still happening when the run executes (seen in the
  last 24 hours) is in scope as a reliability finding, even if it started as an incident.
- **Never duplicate an existing monitor.** Do not check endpoint error rate, endpoint latency/SLA, job or
  event delay and errors, Jetty request queueing, crash loops, Redis CPU/memory/network, CRDB disk, or
  DynamoDB "near max capacity" (owned by `datadog_service_monitors`, `dynamodb_autoscaling_policy`,
  `faire_redis_cluster`, `cockroachdb_cluster` in platform-configs), nor anything monitored in the
  service's `terraform_project`. Read its monitors at the start of each run.
- Production only (`env:production`). Prerelease and staging are never checked.
- Only datastores the service **owns** (listed in its service file). Never improvise checks for a
  datastore type checks.md does not implement.
- **One ticket per entity** (cache, query, logger, executor, table, Error Tracking issue). Group entities
  into one ticket only when they share the same root cause in the same code and the same owner.

## Workflow

Run these steps for each enabled service.

1. **Load.** Read the service file, derive the values in [services.md](references/services.md)
   "Derived at run time", and read the service's monitors. Run Datadog skill discovery (`datadog/code-exec`,
   metrics, logs, profiling, error tracking). Use `execute_code` for every Datadog read so one script can
   run many queries and return only the reduced result. Run the preflight ("Required tools").
2. **Collect.** Run every applicable check in [checks.md](references/checks.md) for the current and the
   previous window, grouped per area into one script. Use `Promise.allSettled` so one failure does not
   hide the others, then handle every rejected query per "Required tools".
3. **Nominate.** Apply thresholds and materiality gates; compute week-over-week deltas and daily series.
4. **Investigate** each candidate: open the emitting code, read it, and find the root cause. Record the
   file path and line, what you verified, and what you infer. Translate the numbers into impact
   (requests/s to a backend, GB/week, CPU cores, DB time, failed or degraded requests).
5. **Triage** per [triage.md](references/triage.md): real, worth a ticket, confidence, and priority.
   Anything that does not qualify goes to "observed, not filed" with the reason.
6. **Own.** Resolve the owner per [ownership.md](references/ownership.md).
7. **Auto-fix?** Decide per [auto-fix.md](references/auto-fix.md) whether the ticket gets `run-rca`;
   if yes, write the "Suggested fix" section.
8. **Deduplicate** against Linear by fingerprint (see "Ticket lifecycle").
9. **Measure fixes** per [impact.md](references/impact.md).
10. **Rank and cap.** Rank new findings by priority, then impact. Keep at most
    `checks.max_new_tickets_per_category` per check category and at most `checks.max_new_tickets_per_team`
    per owning team; when a team is over its cap, its highest-ranked findings across all categories win.
    The rest are "queued" and are filed in a later run if they still qualify. Comments on existing tickets
    do not count toward either cap, and neither do tickets filed in the `default_owner` team only because
    their owner is uncertain (they still count toward the category cap).
11. **Act** (live mode only): create, comment, or reopen per the lifecycle rules, and post the
    "Measured impact" comments. New tickets follow [ticket-template.md](references/ticket-template.md),
    including `run-rca` at creation.
12. **Calibrate.** For each check, count its tickets over the last 90 days by outcome (Done and measured,
    Won't Do, open). A check with at least 4 tickets and more than 50% Won't Do gets a threshold or rule
    change proposed in the report, quoting the teams' Won't Do reasons. A check with many measured fixes
    and a growing queue is a candidate for a higher cap. Never change thresholds silently: propose the
    edit to [checks.md](references/checks.md).
13. **Report.** Write the run report, including any check bugs or artifacts found, and send it to the
    requester. In live mode, also post the weekly project update to the service's `linear_project`
    (`save_status_update`). Templates for both are in [ticket-template.md](references/ticket-template.md).

## Ticket lifecycle

- **Fingerprint:** `shc:<service>:<check-id>:<entity>`, lowercase, where entity is the stable identifier
  (cache name, executor name, table name, logger class, query fingerprint or `Queries.kt` method, Error
  Tracking issue ID). Put it on its own line in the description.
  - The check-id is the check the ticket is filed on, because reopening and fix measurement re-run
    that check's threshold. When investigation moves a finding to another signal (a statement nominated
    for DB time that turns out to fail on every run), re-fingerprint it with the check that now applies.
  - Every ticket has its own fingerprint. If two findings produce the same one, they are one ticket, or
    the entity is too coarse: narrow it (the calling method rather than the table).
- **Project:** one Linear project per service (`linear_project` in the service file), holding every
  ticket the check files. Each ticket still lives in its owning team. Before filing into a team the
  project does not include yet, add that team (`save_project(addTeams: [...])`). Change nothing else on
  the project. If a person moves a ticket out of the project, leave it there; the Lookup still finds it.
- **Lookup:** list every `service-health-check` issue, all pages, including archived ones
  (`list_issues(label: "service-health-check", includeArchived: true)`), and match the `Fingerprint:`
  lines in their descriptions exactly.
  Linear's `query` search is fuzzy and misses tickets, so never dedupe on it alone. Also match on the
  entity (`shc:<service>:` plus the entity, across check-ids) and search the entity name:
  - An open ticket from another check on the same entity (a C2 cost finding on a logger an F2 ticket
    already covers, an E9 timeout on an F1 issue) gets this check's numbers in its weekly comment
    instead of a new ticket.
  - A Won't Do/Canceled ticket from another check on the same entity: file only when this check measures
    a different problem than the team's reason covers (a cost the team did not weigh, for example).
    Otherwise do not file; list it under "observed, not filed" with the closed ticket.
  - A human-filed ticket about the same issue: see below.
- **Human-filed ticket exists:** still file the check's own ticket in the project, so every finding is
  tracked in one place, and relate the two (`save_issue(relatedTo: ["<KEY>"])`). Say in Related what
  state the human ticket is in. When it already has a fix in progress, lower the priority one level
  (triage.md). Never comment on, edit, or close the human ticket.
- **Open ticket exists:** add one weekly comment with this week's numbers, the delta from last week, and
  the Datadog link, every week until the ticket is Done or Won't Do/Canceled. Keep commenting when the
  signal is improving but still over threshold; the trend goes in the comment. Do not change priority,
  assignee, delegate, or status.
- **Ticket is Done/Resolved:** evaluate the check using only data after the fix deployed, or after the
  day the signal stopped when no fix was found ([impact.md](references/impact.md) section 1), else after
  the close date.
  Reopen (move to the team's unstarted state) only when at least 3 full days of that data exist and,
  scaled to a weekly rate, it still exceeds the threshold. The reopen comment states the numbers at
  close, the numbers since, and why it still qualifies. With fewer than 3 days, wait.
- **Fix measurement:** measure the fix per [impact.md](references/impact.md) and, when the signal is
  below threshold, post one "Measured impact" comment. That comment, or a "Verified fixed" comment from
  earlier versions of this skill, is the marker when it was posted after the ticket's latest move to
  Done: later runs do not comment again, and evaluate the ticket only on data after it, reopening it
  under the same rules if the signal comes back. A ticket reopened and fixed again is measured again.
- **Ticket is Won't Do/Canceled:** respect the team's decision; do not comment or reopen. This is how a
  team marks a finding as expected: move the ticket to Won't Do with a one-line reason. Another check on
  the same entity files only under the Lookup rule above.
- **No ticket:** create one in the owner's team and the service's project (subject to the caps).

## Guardrails

- Write to Linear only in `mode=live`. Never write to Datadog.
- Never claim a root cause you did not verify in code; label inferences as such.
- Never report a gain you did not measure.
- Never assign individuals or set a delegate.
- The run report goes only in the reply to the requester and, in live mode, the project update. Never
  create a Notion page, doc, or other file for it.
