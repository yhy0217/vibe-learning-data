locals {
  order_review_v2_queue_name = "order-review-v2"

  # Oldest-message age thresholds in seconds.
  order_review_v2_backlog_jira_threshold_seconds = 14400 # 4 hours
  order_review_v2_backlog_page_threshold_seconds = 28800 # 8 hours
  order_review_v2_runbook_url                    = "https://www.notion.so/faire/Order-Review-Job-Delayed-3a42efb5c25a80ec9da2d7b19add523f"
  order_review_v2_sqs_dashboard_url              = "https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?tpl_var_service=backend&tpl_var_environment=production&tpl_var_name%5B0%5D=${local.order_review_v2_queue_name}"
  order_review_v2_scaling_job_queues_runbook_url = "https://www.notion.so/faire/Scaling-Job-Queues-176fec2c84964a53875debe37f9e7bb6"
  order_review_v2_incident_postmortem_context    = <<-EOF
This monitor was added after [incident #1942 (order-review-v2 jobs delayed)|https://rootly.com/account/incidents/1942-order-review-v2-jobs-delayed].
The `order-review-v2` queue has `job_priority:normal`, so it is not covered by the backend-pillar critical job-delay monitor.
EOF
}

module "order_review_v2_job_backlog_jira" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.2.1"

  title                     = "order-review-v2 job backlog exceeds 4 hours"
  pod                       = module.common_local_vars.pods.shipping
  product_area              = "brand_orders"
  idempotence_key           = "order-review-v2-backlog-{{eval 'floor(last_triggered_at_epoch/(1000*60*60*24))'}}"
  priority                  = "P0"
  labels                    = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<-EOF
The `order-review-v2` SQS queue (`OrderReviewJobV2` / `com.faire.idv.OrderReviewJobHandler`) has a sustained backlog. Brands can be delayed from seeing incoming orders while IDV / order-review work is queued.

*Observed oldest-message age (seconds):* {{value}}
*Warning threshold:* ${local.order_review_v2_backlog_jira_threshold_seconds / 3600} hours
*Page threshold:* ${local.order_review_v2_backlog_page_threshold_seconds / 3600} hours

h2. Impact
* Brands are delayed from seeing incoming orders.
* Delay compounds during high-volume events (for example Market day / Insider traffic spikes).

h2. Triage
# Check the [SQS Job Queue dashboard|${local.order_review_v2_sqs_dashboard_url}&from_ts={{eval "last_triggered_at_epoch-2*60*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false] for visible message count, oldest-message age, enqueue vs delete rate, and consumer count.
# Check [#deploys-production|https://faire-wholesale.slack.com/archives/C87RKLBMH] for recent backend deploys.
# Check [#incidents|https://faire-wholesale.slack.com/archives/C010R4UCJ2H] and PagerDuty for related pages.
# Look for `SQS consumer exceeded timeout of 120 seconds [queue=order-review-v2]` warnings in backend-worker logs.

h2. Mitigation
# Increase `CONSUMER_COUNT_FOR_QUEUE_OVERRIDE` for `order-review-v2` and land the override in code. See [Scaling Job Queues runbook|${local.order_review_v2_scaling_job_queues_runbook_url}].
# If deletes are not outpacing sends, scale `backend-worker` capacity until oldest-message age falls below a few minutes.
# Confirm there is no backfill or republish amplifying the queue.

h2. Escalation
* If backlog exceeds ${local.order_review_v2_backlog_page_threshold_seconds / 3600} hours, value oncall is paged automatically.
* If customer impact is broad or worsening, start a major incident in Rootly.

[Order Review Job Delayed runbook|${local.order_review_v2_runbook_url}]

${local.order_review_v2_incident_postmortem_context}

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.pods.shipping}
* Product Area: brand_orders
* Queue: ${local.order_review_v2_queue_name}
* Job handler: com.faire.idv.OrderReviewJobHandler

[View triggering alert in Datadog|{{alert_link}}]
EOF
}

resource "datadog_monitor" "order_review_v2_job_backlog" {
  name = "order-review-v2 job backlog is high"
  type = "query alert"

  message = <<-EOF
{{#is_warning}}
The `order-review-v2` queue oldest-message age has exceeded ${local.order_review_v2_backlog_jira_threshold_seconds / 3600} hours.

Brands may be delayed from seeing incoming orders while IDV / order-review jobs are backlogged.

[Order Review Job Delayed runbook](${local.order_review_v2_runbook_url})
[SQS Job Queue dashboard](${local.order_review_v2_sqs_dashboard_url}&from_ts={{eval "last_triggered_at_epoch-2*60*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false)
[Scaling Job Queues runbook](${local.order_review_v2_scaling_job_queues_runbook_url})

${module.order_review_v2_job_backlog_jira.message}
{{/is_warning}}

{{#is_alert}}
The `order-review-v2` queue oldest-message age has exceeded ${local.order_review_v2_backlog_page_threshold_seconds / 3600} hours.

This is a sustained, high-severity backlog. Brands are materially delayed from seeing incoming orders.

[Order Review Job Delayed runbook](${local.order_review_v2_runbook_url})
[SQS Job Queue dashboard](${local.order_review_v2_sqs_dashboard_url}&from_ts={{eval "last_triggered_at_epoch-2*60*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false)
[Scaling Job Queues runbook](${local.order_review_v2_scaling_job_queues_runbook_url})

Notify: @pagerduty-backend-value
{{/is_alert}}

{{#is_alert_recovery}}
The `order-review-v2` queue oldest-message age has recovered below the page threshold.
{{/is_alert_recovery}}

{{#is_warning_recovery}}
The `order-review-v2` queue oldest-message age has recovered below the Jira threshold.
{{/is_warning_recovery}}

${local.disclaimer}
EOF

  query = "max(last_1h):default_zero(max:aws.sqs.approximate_age_of_oldest_message{environment:production,name:${local.order_review_v2_queue_name},service:backend,is_deadletter:false}) > ${local.order_review_v2_backlog_page_threshold_seconds}"

  monitor_thresholds {
    critical = local.order_review_v2_backlog_page_threshold_seconds
    warning  = local.order_review_v2_backlog_jira_threshold_seconds
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 60
  renotify_statuses   = ["alert", "warn"]
  priority            = 1

  tags = concat(local.tags, [
    "jira.priority:P0",
    "product_area:brand_orders",
    "feature:order-review-v2",
  ])
}
