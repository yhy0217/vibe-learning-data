locals {
  ignored_jobs_filter = length(var.ignored_jobs) > 0 ? "AND resource_name NOT IN (${join(",", var.ignored_jobs)})" : ""

  minimum_job_errors   = 5
  minimum_job_hits     = 50
  minimum_event_errors = 5
  minimum_event_hits   = 50

  # Denominator for abort rate monitoring.
  # `retry` and `not_ready` are left out because those jobs are retried.
  job_terminal_states = "(job_run.state:done OR job_run.state:aborted OR job_run.state:skipped)"
}

resource "datadog_monitor" "error_rate_for_job_handling" {
  name = "[${module.common_local_vars.region_title}] Critical error rate for job handling across service ${local.worker_service_name}"
  type = "query alert"

  message = <<EOF
Error rate for job handling for ${local.worker_service_name} in region ${local.region} is high.

To investigate:
1. Check [#deploys-production](https://faire-wholesale.slack.com/archives/C87RKLBMH) for recent deploys.
2. Identify which job queues are failing (look at `resource_name` / queue name):
   - [Job error rates by queue (APM)](https://faire.datadoghq.com/apm/services/${local.worker_service_name}/operations/message.handler/resources?env=${var.environment}&hostGroup=${local.region})
   - [Job error traces](https://faire.datadoghq.com/apm/traces?query=%40_top_level%3A1%20env%3A${var.environment}%20region%3A${local.region}%20service%3A${local.worker_service_name}%20operation_name%3Amessage.handler%20status%3Aerror&cols=core_service%2Ccore_resource_name%2Clog_duration&historicalData=true&messageDisplay=inline&sort=desc&start={{eval "last_triggered_at_epoch-30*60*1000"}}&end={{last_triggered_at_epoch}}&paused=true)
   - [Job error logs](https://faire.datadoghq.com/logs?query=status%3Aerror%20env%3A${var.environment}%20region%3A${local.region}%20service%3A${local.worker_service_name}&cols=host%2Cservice&index=&messageDisplay=inline&stream_sort=time%2Cdesc&viz=stream&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false)
   - [Job error metrics by queue](https://faire.datadoghq.com/metric/explorer?exp_metric=faire.message.handler.hits&exp_agg=sum&exp_row_type=metric&exp_group=resource_name&exp_scope=env%3A${var.environment}%2Cregion%3A${local.region}%2Cservice%3A${local.worker_service_name}%2Cerror%3Atrue%2C%21error_type%3Atransient&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&paused=true)
3. Check the [APM service overview](https://faire.datadoghq.com/apm/entity/service%3A${local.worker_service_name}?env=${var.environment}&hostGroup=${local.region}&operationName=message.handler&paused=false) for dependencies and downstream errors.
4. Check the [SQS Job Queue dashboard](https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?tpl_var_service%5B0%5D=${local.name}&tpl_var_environment%5B0%5D=${var.environment}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) for queue backlogs.
5. Check the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&live=true) to rule out GC pauses.

Transient retry errors (`error_type:transient`) are excluded from this alert. If failures look like retries on a flaky dependency, check whether jobs are still in RETRY backoff before muting.

You can adjust this threshold [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}).
${lookup(local.extra_messages, "error_rate_for_job_handling", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "sum(last_10m):cutoff_min(default_zero(sum:faire.message.handler.hits{env:${var.environment} AND region:${local.region} ${local.ignored_jobs_filter} AND error:true AND NOT error_type:transient AND service:${local.worker_service_name}}.as_count()), ${local.minimum_job_errors}) / cutoff_min(default_zero(sum:faire.message.handler.hits{env:${var.environment} AND region:${local.region} ${local.ignored_jobs_filter} AND service:${local.worker_service_name}}.as_count()), ${local.minimum_job_hits}) > ${var.job_error_rate_threshold}"

  monitor_thresholds {
    critical = var.job_error_rate_threshold
  }

  tags = local.tags
}

resource "datadog_monitor" "job_delay" {
  for_each = local.pillar_equivalent_monitors_enabled ? {
    "critical" : 14400, # 4 hours
    # "normal", "low", "extra_low" : Intentionally not monitored for delay.
  } : {}

  name = "[${module.common_local_vars.region_title}] [${upper(each.key)}] Job delay is high for {{name.name}}"
  type = "query alert"

  message = <<EOF
The ${local.worker_service_name} service cannot process jobs from the job queue {{name.name}} fast enough in region ${local.region}.

To investigate:
1. Check the [SQS Job Queue dashboard](https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?tpl_var_service%5B0%5D=${local.name}&tpl_var_environment%5B0%5D=${var.environment}&tpl_var_name%5B0%5D={{name.name}}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) for visible message count, oldest-message age, enqueue vs delete rate, and consumer count.
2. Check [#deploys-production](https://faire-wholesale.slack.com/archives/C87RKLBMH) for recent deploys.
3. Check the [APM service overview](https://faire.datadoghq.com/apm/entity/service%3A${local.worker_service_name}?env=${var.environment}&hostGroup=${local.region}&operationName=message.handler&paused=false) for slow or failing job handlers.
4. Check the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&live=true) to rule out GC pauses.

You may need to scale consumers to deal with a backlog of jobs.
[Runbook](https://www.notion.so/faire/Scaling-Job-Queues-176fec2c84964a53875debe37f9e7bb6)
Remember to change the consumer count in code as well.

If this queue is not important, change the job priority in code so it is no longer `critical`.

You can adjust this threshold [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}).
${lookup(local.extra_messages, "job_delay", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "max(last_1h):default_zero(avg:aws.sqs.approximate_age_of_oldest_message{environment:${var.environment},job_priority:critical,service:${local.name},region:${local.region},is_deadletter:false} by {name}) > ${each.value}"

  monitor_thresholds {
    critical = each.value
  }

  notify_no_data      = false
  new_group_delay     = 86400 # 24 hours. New jobs may be created and take time to settle down
  require_full_window = false # Recommended for sparse metrics

  tags = local.tags
}

resource "datadog_monitor" "per_job_critical_abort_rate" {
  # Don't create the monitor for the service if the threshold is set to 1 - this is functionally opting out.
  # Also skip when monolith pages this signal from backend-pillar instead.
  count = local.pillar_equivalent_monitors_enabled && var.job_error_rate_threshold < 1 ? 1 : 0

  name = "[${module.common_local_vars.region_title}] Critical job {{resource_name.name}} is aborting runs in ${local.worker_service_name}"
  type = "query alert"

  message = <<EOF
The critical job {{resource_name.name}} on ${local.worker_service_name} in region ${local.region} is aborting a high percentage of the time. This includes both unretryable aborts, and aborts caused by retryable errors reaching maxRetries and being sent to the DLQ.

- The job has at least ${local.minimum_job_hits} resolved runs in the last 10 minutes
- The job has at least ${local.minimum_job_errors} aborts in the last 10 minutes

To investigate:
1. Check [#deploys-production](https://faire-wholesale.slack.com/archives/C87RKLBMH) for recent deploys.
2. Look at the failures for this specific job:
   - [Job error traces](https://faire.datadoghq.com/apm/traces?query=%40_top_level%3A1%20env%3A${var.environment}%20region%3A${local.region}%20service%3A${local.worker_service_name}%20operation_name%3Amessage.handler%20status%3Aerror%20resource_name%3A{{resource_name.name}}&cols=core_service%2Ccore_resource_name%2Clog_duration&historicalData=true&messageDisplay=inline&sort=desc&start={{eval "last_triggered_at_epoch-7*24*60*60*1000"}}&end={{last_triggered_at_epoch}}&paused=true)
   - [Job error logs](https://faire.datadoghq.com/logs?query=status%3Aerror%20env%3A${var.environment}%20region%3A${local.region}%20service%3A${local.worker_service_name}%20%40queue%3A{{resource_name.name}}&cols=host%2Cservice&index=&messageDisplay=inline&stream_sort=time%2Cdesc&viz=stream&from_ts={{eval "last_triggered_at_epoch-7*24*60*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false)
   - [Job error rates by queue (APM)](https://faire.datadoghq.com/apm/services/${local.worker_service_name}/operations/message.handler/resources?env=${var.environment}&hostGroup=${local.region})
3. Check the [SQS Job Queue dashboard](https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?tpl_var_service%5B0%5D=${local.name}&tpl_var_environment%5B0%5D=${var.environment}&tpl_var_name={{resource_name.name}}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) for a backlog on this queue.
4. Once the cause is fixed, replay any dead lettered messages so the dropped work is not lost: https://www.notion.so/faire/Replay-SQS-DLQ-dead-letter-queue-messages-a9392e4406c24ffb8635c0a9a48e331b

This job pages because it is tagged `CRITICAL` `JobPriority` in code. If this job does not deserve a page, lower its `JobPriority`.

To stop it paging without changing code, [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}) you can raise `job_error_rate_threshold`, or add the job to `ignored_jobs`, but make sure you have a very strong reason for doing so (a critical job probably shouldn't be ignored).
${lookup(local.extra_messages, "per_job_critical_abort_rate", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "sum(last_10m):cutoff_min(sum:faire.message.handler.hits{env:${var.environment} AND region:${local.region} AND job_priority:critical ${local.ignored_jobs_filter} AND job_run.state:aborted AND service:${local.worker_service_name}} by {resource_name}.as_count(), ${local.minimum_job_errors}) / cutoff_min(sum:faire.message.handler.hits{env:${var.environment} AND region:${local.region} AND job_priority:critical ${local.ignored_jobs_filter} AND ${local.job_terminal_states} AND service:${local.worker_service_name}} by {resource_name}.as_count(), ${local.minimum_job_hits}) > ${var.job_error_rate_threshold}"

  monitor_thresholds {
    critical = var.job_error_rate_threshold
  }

  new_group_delay     = 86400 # 24 hours. New jobs are created often and take time to settle down
  require_full_window = false # Recommended for sparse per-job metrics

  # Most common cause of no_data is the monitor being below the volume cutoff, so we don't want to
  # page. Timeout to eventually clear the alert in case of a spike in traffic that alerts, and then
  # traffic goes back down and never clears.
  on_missing_data = "show_no_data"
  timeout_h       = 1

  tags = local.tags
}

resource "datadog_monitor" "event_consumption_delay" {
  for_each = local.pillar_equivalent_monitors_enabled ? {
    "critical" : 600000, # 10 minutes
    "normal" : 3600000,  # 1 hour
    "low" : 43200000,    # 12 hours"
    # "extra_low" : Intentionally not monitored for delay.
  } : {}

  name = "[${module.common_local_vars.region_title}] [${upper(each.key)}] Event consumption delay is high for {{streamname.name}}"
  type = "query alert"

  message = <<EOF
**Warning:** By default, events expire after 24hr; in other words, we'd start to lose events and may require backfills when delay is over 24hr.

This can be related to DB contention, long GC pauses, etc. in your service (the consumer) in region ${local.region}:
1. Check for GC pause events on the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&live=true).
2. Check the [APM](https://faire.datadoghq.com/apm/entity/service%3A${local.worker_service_name}?env=${var.environment}&hostGroup=${local.region}&paused=false) for the affected service.
3. Look for changes in query times. This can be done by going to the [Service Catalog](https://faire.datadoghq.com/services?env=%2A&hostGroup=us-east-1&lens=Performance&page=1&sort=-fave%2C-requestRate) and looking up the appropriate sql service. For example, Search would be search.mysql

Alternatively, this can be caused by an influx of new events on the producer side:
1. Check the [Events dashboard](https://faire.datadoghq.com/dashboard/gsu-das-xw4/events?tpl_var_region%5B0%5D=${local.region}&tpl_var_streamname%5B0%5D={{streamname.name}}&tpl_var_consuming_service%5B0%5D=${local.worker_service_name}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) to see which service the events are published from, and when the delay started to increase.
2. Check https://backfila.production.faire.team/app/ to see if any backfill from the publisher matches the latency increase time. If you find any, you can increase **Sleep between batches (ms)** to reduce the production rate or pause it.
3. Scale up first: increase the number of threads on the consumer side via [KAFKA_THREAD_POOL_SIZE](https://www.notion.so/faire/Kafka-Confluent-6d4b51f2e9d94389b6d63ac192a9d564?pvs=4#811a9a21e6c24a48ae16b86766dbae3f).
4. If threads alone aren't enough, consider adding more partitions. Note: partition count can only be increased, and can never decrease. More partitions incur more overhead within Kafka, so keeping the count low is advisable. However, the default partition count is 1, which is often too low. Follow [this runbook](https://www.notion.so/faire/Terraform-Kafka-Topics-38c9309f028f436898de5ef930858461) to increase the partition count.
5. Only then consider batch size: raise `EVENT_BATCH_SIZE_OVERRIDE` if your consumer's specific implementation runs more efficiently on larger batches, or lower it if a large batch is causing cascading failures.
6. You can use the setting `KAFKA_EXCLUDED_TOPICS` to exclude these events from the consumer immediately.

${lookup(local.extra_messages, "event_consumption_delay", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  # Use `avg` over the evaluation window so we alert on sustained elevated
  # delay without requiring every point to stay above threshold (`min`), and
  # without firing on a single spike (`max`). Critical alerts use a shorter
  # window so we page sooner on user-facing impact.
  #
  # `.fill(last, 60)` bridges brief reporting gaps (pod restarts, deploys) with
  # the last known value for up to 60s. Without it, `default_zero` would fill a
  # gap with 0 and drag the windowed average down, delaying or suppressing the
  # alert.
  query = "avg(last_${each.key == "critical" ? "15m" : "30m"}):default_zero(faire.event.consumer.delay_since_publish{env:${var.environment},faire.priority:${each.key},region:${local.region},service:${local.worker_service_name}} by {streamname}.fill(last, 60)) > ${each.value}"

  monitor_thresholds {
    critical = each.value
  }

  notify_no_data      = false
  new_group_delay     = 86400 # 24 hours. Log streams are created often and take time to settle down
  require_full_window = false # Recommended for sparse metrics

  tags = local.tags
}

resource "datadog_monitor" "transient_task_failures" {
  name = "[${module.common_local_vars.region_title}] Sustained high rate of tasks failing due to transient errors"
  type = "query alert"

  message = <<EOF
Normally we do not alert when tasks errors are classified as transient, but there is currently a sustained high rate of these errors, which suggests that they may actually not be transient.
(Note: This is for region ${local.region})

Some steps for diagnosing the cause of these errors:

- Check the [task error traces](https://faire.datadoghq.com/apm/traces?query=%40_top_level%3A1%20env%3Aproduction%20region%3A${local.region}%20service%3A${local.worker_service_name}%20operation_name%3Atask.run%20status%3Aerror&cols=core_service%2Ccore_resource_name%2Clog_duration%2Clog_http.method%2Clog_http.status_code&historicalData=true&messageDisplay=inline&sort=desc&start={{eval "last_triggered_at_epoch-30*60*1000"}}&end={{last_triggered_at_epoch}}&paused=true).
- Check the [APM service overview](https://faire.datadoghq.com/apm/entity/service%3A${local.worker_service_name}?env=${var.environment}&hostGroup=${local.region}&paused=false) for ${local.worker_service_name}.
- Check the [task error logs](https://faire.datadoghq.com/logs?query=status%3Aerror%20%40source%3Acom.faire.tasks.TaskRunner%20env%3Aproduction%20region%3A${local.region}%20service%3A${local.worker_service_name}&cols=host%2Cservice&index=&messageDisplay=inline&stream_sort=time%2Cdesc&viz=stream&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false).
- Check the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&live=true) to rule out GC pauses.
- Query the failing tasks in MySQL: `select * from task_runs where shutdown_at is not null or error_at is not null order by started_at desc limit 100`
${lookup(local.extra_messages, "transient_task_failures", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "sum(last_30m):sum:faire.task.run.hits{env:${var.environment},region:${local.region},error:true,error.faire.is_transient:true,service:${local.worker_service_name}}.as_count() / sum:faire.task.run.hits{env:${var.environment},region:${local.region},service:${local.worker_service_name}}.as_count() > 0.10"

  include_tags     = true
  notify_no_data   = false
  evaluation_delay = 60

  monitor_thresholds {
    critical          = "0.10"
    critical_recovery = "0.09"
  }

  tags = local.tags
}

resource "datadog_monitor" "error_rate_for_event_consumption" {
  name = "[${module.common_local_vars.region_title}] Error rate for event consumers is high"
  type = "query alert"

  message = <<EOF
Error rate for event consumers for ${local.worker_service_name} in region ${local.region} is high.

## Impact

Slice by stream name to identify which events are failing. Use this to assess the customer impact.

1. Group by `resource_name` (this is the stream name) on [event process failures](https://faire.datadoghq.com/metric/explorer?exp_metric=trace.event.process.errors&exp_agg=sum&exp_row_type=metric&exp_group=resource_name&exp_scope=env%3A${var.environment}%2Cregion%3A${local.region}%2Cservice%3A${local.worker_service_name}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&paused=true).
2. Open the [Events dashboard](https://faire.datadoghq.com/dashboard/gsu-das-xw4/events?tpl_var_env%5B0%5D=${var.environment}&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) and filter to the failing stream(s). Look at failed consumes, delay since publish, and whether retries are climbing.
3. Check [event process error traces](https://faire.datadoghq.com/apm/traces?query=%40_top_level%3A1%20env%3A${var.environment}%20region%3A${local.region}%20service%3A${local.worker_service_name}%20operation_name%3Aevent.process%20status%3Aerror&cols=core_service%2Ccore_resource_name%2Clog_duration&historicalData=true&messageDisplay=inline&sort=desc&start={{eval "last_triggered_at_epoch-30*60*1000"}}&end={{last_triggered_at_epoch}}&paused=true) (`resource_name` is the stream).

## Investigate

1. Check [#deploys-production](https://faire-wholesale.slack.com/archives/C87RKLBMH) for recent deploys.
2. Check the [APM](https://faire.datadoghq.com/apm/services/${local.worker_service_name}/operations/event.process/resources?env=${var.environment}&hostGroup=${local.region}) for errors and traces. Filter to your impacted stream name(s).
3. Check the [SQS Job Queue dashboard](https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?tpl_var_service%5B0%5D=${local.name}&tpl_var_environment%5B0%5D=${var.environment}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) for this service. Failed events often land on retry queues (for example `kinesis-event-retry`) and can back up there.
4. Check the streaming dashboard that applies to this service:
   - Kafka: [Kafka Event Streaming](https://faire.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming?tpl_var_env%5B0%5D=${var.environment}&tpl_var_service%5B0%5D=${local.worker_service_name}&tpl_var_region%5B0%5D=${local.region}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) (lag, poll/fetch size, batch size, failed batches).
   - Kinesis: the **Kinesis** group on the [Events dashboard](https://faire.datadoghq.com/dashboard/gsu-das-xw4/events?tpl_var_env%5B0%5D=${var.environment}&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false), or the [AWS Kinesis](https://faire.datadoghq.com/screen/integration/76/aws-kinesis) integration dashboard (iterator age, GetRecords latency, throughput exceeded).
5. Check the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.worker_service_name}&live=true) to rule out garbage collection (GC) pauses.

### Increase in volume of events

1. Check the [Events dashboard](https://faire.datadoghq.com/dashboard/gsu-das-xw4/events?tpl_var_env%5B0%5D=${var.environment}&tpl_var_region%5B0%5D=${local.region}&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) and filter to the failing stream(s). Look at the "Published - Consumed" to identify which service is publishing the events.
2. Dive into the publishing service to identify why they've had an increase in events. 
  - If you don't own this service, page in the relevant oncall
  - Sources of events can include customer actions, feature changes (check settings and deploys), backfills, jobs, retries, and offline Airflow pipelines.

### Increase in size of event batches

A large batch on one stream can time out, trigger GC, and cascade into more failures for that stream.

1. On the Events dashboard (or Kafka Event Streaming), compare **Batch size** (`faire.event.consumer.batch_size` and `faire.event.consumer.batch_size_bytes`) for the failing `streamname` against other streams and against the period before the alert. Also check **Consuming Duration Per Batch** (`faire.event.consumer.process_batch.duration`).
2. For Kafka, check `faire.event.kafka.failed_batch_count` for the same stream.
3. If max batch size/bytes and batch duration jump together with errors and GC pauses on that stream, the batch is too large.

If this is the case, lower the per-stream batch size with `EVENT_BATCH_SIZE_OVERRIDE`.

You can adjust this threshold [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}).
${lookup(local.extra_messages, "error_rate_for_event_consumption", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "sum(last_10m):cutoff_min(default_zero(sum:trace.event.process.errors{env:${var.environment},region:${local.region},service:${local.worker_service_name}}.as_count()), ${local.minimum_event_errors}) / cutoff_min(default_zero(sum:trace.event.process.hits{env:${var.environment},region:${local.region},service:${local.worker_service_name}}.as_count()), ${local.minimum_event_hits}) > ${var.event_consumer_error_rate_threshold}"

  monitor_thresholds {
    critical = var.event_consumer_error_rate_threshold
  }

  tags = local.tags
}
