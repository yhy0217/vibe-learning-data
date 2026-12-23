# Measuring fix impact

Report what a fix gained for users, backends, and spend: faster endpoints, fewer failed requests, less
datastore load, fewer CPU cores, lower Datadog or AWS cost. A ticket's own counter (log lines, failed
decodes, cache misses) is the mechanism, not the gain: it comes after the gain, in parentheses.

## Which tickets

Every ticket the check filed for the service that is Done, has no marker for its current Done cycle
(SKILL.md "Fix measurement"), and whose after window (section 2) ended before the run started. A Done
ticket whose after window has not ended is "shipped, measured later", with its "Expected improvement"
marked `(est.)`.

## 1. Find the fix and when it reached production

- **Fix:** the merged PRs attached to the ticket in Linear, else
  `gh api -X GET search/issues -f q='<KEY> org:Faire is:pr is:merged'`, else the ticket's comments. A
  setting or flag change counts as a fix; its change time is the deploy time. Only a fix merged after the
  ticket's previous reopen counts for the current Done cycle; an earlier fix was already measured or
  failed.
- **No fix found:** the signal can stop without a change tied to the ticket (another team's change, a
  data or traffic shift). Take D as the day the signal dropped: a UTC day within the 14 days before the
  close where the 7 days ending on D, scaled to a week, are at or above the check's threshold, and every
  day after D, at least 3 of them, is below it as a daily rate. Measure from that D as from a deploy,
  and mark every gain `(cause not identified)`. When no such day exists, report
  "closed, fix not found" and do not measure.
- **Faire/backend deploy:** the first production `version` (the deployed SHA) containing the merge commit,
  on each Datadog service where the fixed code runs; when both `-web` and `-worker` run it, use the later
  deploy. List the service's versions from the merge to the run time with the time each first appeared,
  and take the earliest whose `gh api repos/Faire/backend/compare/<merge_sha>...<version>` status is
  `ahead` or `identical`. A 404 or 422 for one version means skip it; when none matches, report "deploy
  time not found" and do not measure.
- **Faire/platform-configs deploy:** the apply time: the first Datadog data point that shows the changed
  value (`kubernetes_state.hpa.min_replicas`, a monitor definition, an index exclusion taking effect).
  Without one, use merge time plus about 10 minutes only if that stays on the same UTC day; otherwise
  report "deploy time not verified" and do not measure yet.
- Several PRs for one ticket: use the last deploy. A fix reverted before its after window ends is
  reported as "reverted" and not measured; the lifecycle reopen rule applies, and a re-land is measured
  from its own deploy.

## 2. Windows

For a deploy on UTC day D:

- **After:** days D+1 and D+2. Measurable from 00:00 UTC on D+3.
- **Before:** the same two weekdays one week earlier, D-6 and D-5, so weekday traffic patterns match.
- Measure in the first run after the after window ends. Flex logs keep 15 days, and a weekly run can
  land up to D+9, when D-6 is at the edge of retention. For log-based numbers whose before window is not
  fully in Flex, use D-2 and D-1 instead and mark them `(different weekdays)`. Metrics keep the
  same-weekday window.
- Name any holiday or incident inside either window next to the numbers. Weekly thresholds and weekly
  units use the 2-day numbers scaled to 7 days.

## 3. What to measure

The ticket's own signal with the check's query, then every impact below that the fix can move. Skip an
impact only when the fix cannot plausibly move it, and say why in the run report.

| Impact         | What to report                                                                                      | Source                                                                                                                                        |
| -------------- | --------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| Latency        | p50, p95, p99 and requests/day of each affected endpoint                                            | The service's top-level trace metrics by `resource_name`, percentiles from the distribution metric                                            |
| Reliability    | Failed requests/day and error rate of each affected endpoint; exceptions/day; data that was missing | Top-level trace metrics (errors), Error Tracking, the ticket's signal                                                                         |
| Worker load    | Runtime, failures, and throughput of the affected jobs, consumers, or queues                        | The E and job metrics the ticket used                                                                                                         |
| Datastore load | Requests/s, DB time (s/day), consumed RCU/WCU, row-lock waits on the datastore the fix touches      | The B, D, H check queries; `trace.postgresql.query` for `{db_apm_service}`                                                                    |
| Compute        | CPU cores used (avg per pod × pods), allocation rate, GC pause time                                 | `kubernetes.cpu.usage.total`, profiling, JVM metrics, as in E and K                                                                           |
| Datadog cost   | Logs ingested GB/week and indexed events/week; APM ingested GB/week                                 | `datadog.estimated_usage.logs.ingested_bytes` / `ingested_events`, `datadog.estimated_usage.apm.ingested_bytes.by_tag`, scoped to the service |
| Infrastructure | Requested CPU cores and memory, replica counts, provisioned capacity                                | K check queries, Terraform values before and after                                                                                            |

- **Affected endpoints** (request-path fixes only): the root resources of at least 20 traces through
  the fixed span in the before window. Report the top 5 by request
  volume and count the rest. Worker and configuration fixes need no trace sample: measure the jobs,
  queues, or values they change.
- **Percent base:** give each gain as an absolute number and as a percentage of a named total a reader
  knows: the endpoint's p95, the service's log ingest, the cluster's DB time from this service, the
  service's CPU cores.
- **Dollars:** only from a sourced unit price (Datadog Cloud Cost Management for the AWS resource, or a
  price in the ticket), named. Otherwise usage units only.

## 4. Make the number honest

- **Volume:** compare the workload that drives each impact across the windows: endpoint requests for
  request-path impacts, job runs or messages for worker impacts. When it changed by more than 10%,
  normalize additive counts and load (errors, exceptions, datastore requests, DB time, log GB, CPU cores)
  per unit of that workload and scale to the after window's volume, marked `(normalized)`. Never
  normalize latency percentiles; note the volume or mix change next to them.
- **Noise:** a change smaller than the day-to-day range over the 7 days before the deploy day (max minus
  min, as a percentage of the mean) is "no measurable change", never a gain.
- **Attribution:** fixes that moved the same signal in overlapping windows are one group with one
  combined gain, listing every ticket and PR. When an unrelated deploy, incident, or traffic shift
  overlaps, say so and mark the gain `(likely)`.
- **Measured vs estimated:** a before/after of a metric is measured. A number derived from it (dollars,
  normalized gains, cores from CPU time) is marked `(est.)`, with the formula in the run report.

## 5. Record it

- Check the ticket's signal over the after window and over everything from D+1 to the run time, each
  scaled to a weekly rate. When both are below the check's threshold, post one "Measured impact" comment
  ([ticket-template.md](ticket-template.md)). Otherwise post nothing, so the days after the after window
  stay in the lifecycle reopen evaluation.
- The project update reports every "Measured impact" comment posted since the last weekly summary (not a
  "stopped" notice), with the numbers from the comments, so measurements from a run that stopped are
  reported by the next run that completes.
