# datadog-service-monitors

This module is our standard, minimal set of monitoring for faire_app services.
It's usually called from inside `faire_app`.

Coding standards:

- Check the [criteria for shared monitors](#criteria-for-shared-monitors) below.
- Announce in [#backend-on-call](https://faire-wholesale.slack.com/archives/C03NE5YJQSY) when adding a shared monitor.
- If your service is atypical (maybe it has no API), it's not a good candidate for using this module.
- Put any service-specific monitoring in your service folder instead.
- Aim for a highly curated, small set of monitors that never go off unless it's worth waking someone.
- Only monitor production.
- Create one monitor per service + region combination.
- Only use High Urgency alerts.

## Criteria for Shared Monitors

A good monitor indicates your service is impaired enough to cause an incident.
It should have adjustable thresholds, since each service is different.

Examples:

- Errors exceed threshold (SLO)
- Latency exceeds threshold (SLO)

## Unacceptable Monitors

This is not an appropriate place for monitors that indicate there are symptoms of a problem but no service impact.
These can contribute to alert fatigue - when we know an alert is probably not urgent we're conditioning ourselves to ignore our monitoring.

Examples:

- CPU is high
- Memory is high
- Containers restarted

Teams who would like a monitor such as these must opt in by creating monitors for just their service.

## Changelog

### v10.11.1

- `service_latency` now ignores datapoints with a request rate below 100 hits per 10 minutes (`cutoff_min` on `hits.as_rate()`), so low-traffic services/regions don't page on a few slow requests. Because the monitor uses `avg()`, the floor applies per datapoint rather than to the window's total hits like the error rate monitors.

### v10.11.0

- `service_crashloop` runbook now suggests checking JVM heap usage and cache growth, since startup OOMs are a common crashloop cause.

### v10.10.3

- `critical_endpoint_error_rate` and `service_error_rates` now recover at 75% of the alert threshold (e.g. alert at 5% → recover below 3.75%) to reduce alert/OK flapping near the boundary.

### v10.10.2

- `service_error_rates` now divides by `clamp_min(hits, 100)` instead of gating hits with `cutoff_min`, and still ignores windows with fewer than 10 errors (`cutoff_min`). This matches the canary checks' hits denominator and the Node service-wide monitor.

### v10.10.1

- `service_error_rates` (the service-wide critical error rate monitor) now requires at least 10 errors and 100 hits in the 10-minute window, matching `critical_endpoint_error_rate`'s minimum-traffic gate, so low-traffic services/regions don't flap on a handful of requests.

### v10.10.0

- Expand the `error_rate_for_event_consumption` runbook with an Impact section (slice by stream name), steps to identify oversized event batches, and links to the SQS Job Queue, Kafka Event Streaming, and Kinesis dashboards.

### v10.9.5

- Lower the CockroachDB disk usage paging threshold from 90% to 85%. The tools2-shared cluster went unreachable at ~89.5% usage without tripping the old threshold.

### v10.9.4

- Reorder the `event_consumption_delay` runbook to recommend scaling consumer threads first, then partitioning the topic, and only raising batch size when the consumer's implementation would run more efficiently on larger batches.

### v10.9.3

- Fix per-job abort-rate runbook log links to filter on `@queue` instead of `@resource_name`. Job logs do not carry a `resource_name` attribute.
- Point abort-rate log and trace runbook links at the 7 days before `last_triggered_at` instead of the default ~15m window.

### v10.9.2

- Raise the default `redis_cpu_threshold` from 50% to 70% (the horizontal-scaling danger line).

### v10.9.1

- Update worker leadership monitor log links to filter on `@lease.name:worker-leader-election` instead of the old `GlobalLockLeadershipMonitor` logger name.

### v10.9.0

- Add `monolith_distributed_monitor_mode` (default `false`). When `true`, skip `per_job_critical_abort_rate`, `job_delay`, `event_consumption_delay`, and `critical_endpoint_error_rate`.
- Remove `event_consumer_monitoring_enabled`, `job_delay_monitoring_enabled`, and `critical_endpoint_monitoring_enabled`. Use `monolith_distributed_monitor_mode` instead.

### v10.8.1

- Fix monitor runbook and documentation links to use the Faire Datadog subdomain (`faire.datadoghq.com`) instead of `app.datadoghq.com`.

### v10.8.0

- Add per-job abort rate monitor (`per_job_critical_abort_rate`) for jobs tagged `job_priority:critical`, alerting when `job_run.state:aborted` exceeds 5% (default) of resolved runs (`done` + `skipped` + `aborted`).
- Reuses the existing `job_error_rate_threshold` (default `0.05`); set it to `1` to opt out, which skips creating the monitor.
- `ignored_jobs` now excludes jobs from this monitor as well as from `error_rate_for_job_handling`.

### v10.7.0

- Switch job and event consumer error rate clamps to minimum errors + minimum hits over the last 10 minutes (5 errors and 50 hits/events), instead of minimum hits over the last hour.

### v10.6.1

- Correct the math for the clamp on job error rate and event consumer error rate.
- So it really looks for 100 requests / 1 hour like it says it should.

### v10.6.0

- Add critical job queue delay monitor (`job_delay`) using `aws.sqs.approximate_age_of_oldest_message` for queues tagged `job_priority:critical` (threshold 4 hours).
- Only `critical` priority is monitored; `normal`, `low`, and `extra_low` are intentionally excluded.
- Same monitoring as backend monolith, try to keep them in sync.

### v10.5.3

- Switch `event_consumption_delay` from `min` to `avg` over the evaluation window so brief zero/null blips no longer suppress alerts while still requiring sustained elevated delay (not a single spike).

### v10.5.2

- Expose `critical_endpoint_error_rate` to allow custom runbook.

### v10.5.1

- Improve the worker job error-rate monitor runbook with links to job error traces, logs, metrics, APM service overview, and the SQS Job Queue dashboard.

### v10.5.0

- Add `web_api_latency_aggregator` variable (default `avg`) to choose the aggregator for the web/api latency monitor (`avg`/`p50`/`p75`/`p90`/`p95`/`p99`).

### v10.4.1

- Add test_stacks to enable pre-merge localized proposed runs.

### v10.4.0

- Re-add ElastiCache engine CPU utilization monitor (`redis_cpu_high`), default threshold 50%.
- Re-expose `redis_memory_threshold` variable; default lowered from 95% to 85% to page earlier.
- Horizontal-scaling CPU risk guidance lives in the [Redis horizontal scaling runbook](https://www.notion.so/faire/Redis-Horizontal-Scaling-0311b5736f374e52a7ad30146e820a3e); monitor runbooks link there instead of inlining the warning.

### v10.3.0

- Remove oncall monitoring for SLO violation (it still reports monthly).

### v10.2.1

- `event_consumption_delay` monitor now aggregates with `min` over the evaluation window instead of `max`, so it only alerts when the consumption delay remains above threshold for the entire window (a sustained delay) rather than on a single elevated data point. Critical alerts use a 15-minute window; non-critical (normal/low) alerts use a 30-minute window. The metric is bridged with `.fill(last, 60)` so brief reporting gaps don't reset the `min` to zero via `default_zero`.

### v10.2.0

- Add opt-in `exclude_definitely_bot_from_api_monitors` variable (default false) that excludes Cloudflare `definitely_bot` traffic from the API error-rate monitors (numerator and denominator). Intended for bot-heavy edge services like web-proxy; no effect on services that don't set it.

### v10.1.2

- Add a 24-hour event expiration warning to the event consumption delay monitor runbook.

### v10.1.1

- Add region to the default SLO title.

### v10.1.0

- Ensure every API and worker monitor runbook links to both the APM service overview and the JVM GC dashboard. JVM GC links are scoped to the monitor's region via `tpl_var_region`.

### v10.0.2

- Update `mysql_writer_cpu` monitor to use `var.environment` instead of hard-coding "production".

### v10.0.1

- Switch Misk web API error-rate and latency monitors from `trace.servlet.request` to `faire.servlet.request` / `faire.servlet.request.hit` metrics.

### v10.0.0

- **BREAKING**: Remove unused `web_container_suffix` and `worker_container_suffix` overrides
- All Misk apps have a web-worker split now, simplifying things dramatically.

### v9.0.0

- **BREAKING**: Remove `primary_operation` input.
- Misk/JVM web monitors always use the `servlet.request` APM operation (same as the previous default).
- Python apps have their own monitors and don't use this module
- Node apps have their own monitors and don't use this module

### v8.4.1

- Update event consumption delay and event consumer error-rate runbooks to recommend lowering `EVENT_BATCH_SIZE_OVERRIDE` when oversized batches cause cascading consumer failures.

### v8.4.0

Adjust noise level of the per-critical endpoint monitor for backend.

### v8.3.3

- Add `@webhook-settings-monitors` and `settings-monitor:true` to the shared API error-rate and latency monitors so Misk services route settings monitor alerts consistently.

### v8.3.2

- Fix broken log link in worker leadership monitor SOP (use `@logger.name:com.faire.cluster.lock.redis.GlobalLockLeadershipMonitor`).

### v8.3.1

- Repair latency monitor calculation.

### v8.3.0

- Update worker job error-rate monitor to use `faire.message.handler.hits` and exclude `error_type:transient` from the error numerator to reduce retry-noise paging.

### v8.2.0

- Remove min request clamp on API error rate monitors.

### v8.1.3

- Minor cleanup with the tools cluster deletion.

### v8.1.2

- Critical endpoint error rate: use `on_missing_data = "show_no_data"` and `timeout_h = 1` so the monitor can auto-resolve when an endpoint has low or no traffic after an error spike, instead of staying triggered.

### v8.1.1

- Make the SLOs notify once on violation, not twice.
- Improve SLO monitor description and add link to Notion SLO docs

### v8.1.0

- Add a disk usage monitor for CRDB.

### v8.0.0

- Remove unused variables:

- `redis_memory_threshold`
- `redis_memory_monitoring_enabled`
- `web_api_min_request_threshold`

### v7.24.0

- Add recovery threshold to redis network exception monitor

### v7.23.1

- Allow standard monitoring for the tools2 environment.

### v7.23.0

- Make Redis network exception monitor threshold configurable.

### v7.22.1

- Fix v7.21.1 error, on_missing_data incompatible with notify_on_no_data.

### v7.22.0 [BROKEN]

- Use a less strict match for linking to recent Datadog logs, to avoid mismatched case in resource names.

### v7.21.1 [BROKEN]

- Prevent autoresolving on the "No worker leader detected" monitor

### v7.21.0

- Add alternative pod log access method via Datadog pod overview link in crashloop monitor runbook.

### v7.20.0

- Increase evaluation period from `last_5m` to `last_1h` in the event consumption delay monitor to decrease premature resolutions to incidents.

### v7.19.0

- Support tools2 environment. Bumped `common_local_vars` module to v6.96.0.

### v7.18.0

- Add Redis network exceptions monitor.

### v7.17.0

- Use `max` instead of `avg` for event consumption delay monitors, because we care about the most delayed shard.

### v7.16.0

- Add `redis_memory_monitoring_enabled` variable to allow disabling Redis memory monitoring per service

### v7.15.0

- Allow overriding service name, to support web proxy service.

### v7.14.2

- Minor bugfix: Added rounding to remove floating point error in slo_api description when error rate threshold is 1%.

### v7.14.1

- Minor bugfix: Use a different group by in Datadog to ensure the heartbeat for workers only runs on workers.

### v7.14.0

- Use `${var.environment}` instead of hardcoding `production` in the service error rate monitor

### v7.13.0

- Add `web_api_latency_threshold` option for customizing the `service_error_rates` monitor

### v7.12.3

- Add instruction for how to filter noise out of "service_crashloop" logs

### v7.12.2

- Add instructions in event_consumption_delay monitor playbook for increasing thread count on event consumer side

### v7.12.1

- Repair event consumption delay monitor.
- It's been broken since v7.3.0 I think.

### v7.12.0

- Extend evaluation window for endpoint monitors to 10m, same as services.

### v7.11.0

- Exclude all binlog replicas from the mysql monitor.

### v7.10.0

- Remove the Redis CPU monitor, as it does not meet the criteria for shared monitors.

### v7.9.0

Adjustments to SLOs:

- SLOs: Default to 99.9% target (up to 42 min downtime per month)
- SLOs: Default to 30d.
- SLOs: Can be turned off.
- SLOs: Notify (low urgency) when violated.

### v7.8.1

- Support default_zero in a few standard monitors that feed into SLOs, so we don't see unnescessary breached SLOs.

### v7.8.0

- Support the "tools" environment for standard monitoring

### v7.7.1

- Update service_startup_failure monitor_thresholds

### v7.7.0

- Update service_startup_failure to group by pod name and increase threshold, to reduce false positives

### v7.6.1

- Fix the query for the API error rate monitor to properly compare between fractions.

### v7.6.0

- Add a monitor for per critical endpoint error rate.
- This should resemble the backend critical endpoint monitor, which teams are already oncall for in monolith.

### v7.5.0

- Adjust Event Consumption monitoring by `faire.priority` settings.
- Set the variable `event_consumer_monitoring_enabled` to false to turn off the global monitor for backend monolith, where per-consumer ownership is distributed by pillar.
- "critical" event consumers now target a 10 minute SLO
- "normal" event consumers still target 1 hour
- "low" event consumers target 12 hours
- "ultra_low" event consumers are ignored

### v7.4.0

- Add a monitor for misk request queueing.

### v7.3.4

- Correct the service runbook for Event Consumption delay now that Kafka replaced Kinesis here.

### v7.3.3

- Fix the GitHub URL for adjust service-specific error threshold

### v7.3.2

- Add region to dashboard link in redis monitor

### v7.3.1

- Track module changes so we can set a Github Status Checks as required.

### v7.3.0

- Add `default_zero` to event delay since publish monitor.

### v7.2.1

- Fix the service startup monitor to count unique pods instead of number of error logs.

### v7.2.0

- Update monitor text to remove Shift, RIP

### v7.1.0

- Bump `common_local_vars` to 6.38.0 for better region title with emoji 🇪🇺🇺🇸

### v7.0.1

- Add more guidelines for the "startup failure" datadog monitor.

### v7.0.0

- tflint fixes.
- Remove unused variables.

### v6.0.3

- Use latest common_local_vars.
- Non functional change.

### v6.0.2

- Add more guidelines for the "Event consumption delay is high" monitor

### v6.0.1

- Add more investigation guidelines for "High latency across service" alert

### v6.0.0

- Change `web_worker_split_name` into two separate vars: `{web,worker}_container_suffix`.

### v5.9.0

- Add monitor for Redis database memory usage percentage.

### v5.8.0

- Make ignored jobs configurable rather than hardcoded to "clean-up-images".

### v5.7.0

- Allow configuring the primary operation used in various monitors.

### v5.6.0

- Add a monitor specific to crashloopbackoff, which indicates new containers cannot scale up.
- https://faire.datadoghq.com/notebook/7853018/analyze-crashloopbackoff-monitor

### v5.5.2

- Fix the path of the disclaimer text to support nested folders.

### v5.5.1

- Move the redis cpu monitor to the new `redis_group` tag.

### v5.5.0

- Add Redis engine CPU utilization monitor.

### v5.4.0

- Remove staging monitoring because it doesn't meet the criteria for oncall monitors above in the README.

### v5.3.1

- Adjust the threshold of the service startup failure monitor to be less sensitive.

### v5.3.0

- Add a special monitor for "table doesn't exist".

### v5.2.1

- Fix incorrect type in the service startup failure monitor.

### v5.2.0

- Add a service startup failure monitor.

### v5.1.2

- Improve runbook for datadog monitor alert "event consumption delay".

### v5.1.1

- Improve runbook for datadog monitor alert "MySQL writer CPU is High".

### v5.1.0

- Enable `"datadog_monitor" "service_latency"` having a per-service configuration of the latency monitor query time window via the `web_api_period_threshold` variable.

### v5.0.2

- Improve runbook and state actions clearer for datadog monitor alert "event consumption delay".

### v5.0.1

- "MySQL writer CPU is High" monitor updated to exclude binlog cluster.

### v5.0.0

- Full multi region support.
- No longer creates the pagerduty_service, faire_app is expected to do that.
- No longer creates the apdex parameters, faire_app is expected to do that.

### v4.0.1

- Working version of v4.0.0 release

### v4.0.0

- Support 24/7 oncall. Set `suppress_incidents_after_hours: true` to keep the current settings.

### v3.2.0

- Multi-region support.
- Currently, supports filtering monitoring for a service to a single region (e.g. us-east-1).
- True support for both us-east-1 and eu-central-1 monitors to co-exist coming in a future release.

### v3.1.1

- Tune event consumption delay monitor to avoid alerting for brief spikes in delay.

### v3.1.0

- Remove `status:5xx` filter on the standard endpoint error rate monitor to capture GRPC
  errors (which always use 200 status code). This may require adjustment of the threshold
  to match reality.

### v3.0.1

- Fix incorrect rollout link in worker leadership monitor

### v3.0.0

- Eliminate warning threshold for error rate while we prepare for 24/7 oncall.
- Most teams are not as familiar with warnings (low urgency alerts) and we are trying to be more opinionated about what goes here.

### v2.9.0

- Wording change in a few monitors.

### v2.8.0

- Upgrade pagerduty module.

### v2.7.0

- Upgrade pagerduty module.

### v2.6.0

- Do not enforce deadline on workers.

### v2.5.0

- Add an event consumer monitor for all service

### v2.4.2

- Add web-specific tag (e.g. `service:backend-web`) to SLOs so Datadog APM can associate it correctly.

### v2.4.1

- Bugfix.

### v2.4.0

- **BREAKING CHANGE**: Add a variable `web_api_default_deadline` to configure default request timeout for a service; the default is 10s (instead of 30s as defined in code).

### v2.3.1

- Fix bug where tags created a permanent state drift.
- Fix bug where the target and warning were flipped.

### v2.3.0

- Add a standardized API SLO based on the existing thresholds set for your service.

### v2.2.0

- Add a database CPU usage monitor.
- Configure the threshold for your service while upgrading.

### v2.1.0

- First version to fully support versioned modules.

### v2.0.0

- Eliminate the environment file override.

### v1.0.1

- Update README.

### v1.0.0

- Initial upload to Spacelift
