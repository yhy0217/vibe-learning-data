resource "datadog_monitor" "service_error_rates" {
  name = "[${module.common_local_vars.region_title}] Critical error rate across service ${local.web_service_name}"
  type = "query alert"

  message = <<EOF
${local.web_service_name} has a high error rate on ${var.environment} in region ${local.region}.
Take a look at the [APM](https://faire.datadoghq.com/apm/services/${local.web_service_name}/operations/servlet.request/resources?env=${var.environment}&hostGroup=${local.region}) traces and [logs](https://faire.datadoghq.com/logs?query=status%3Aerror%20env%3A${var.environment}%20region%3A${local.region}%20service%3A${local.web_service_name}) to understand what's causing an issue.
Also check the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.web_service_name}&live=true) to rule out Garbage Collection pauses.

You can adjust this threshold [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}).
${lookup(local.extra_messages, "service_error_rates", "")}
${local.disclaimer}
Notify: ${local.notify_target}

@webhook-settings-monitors
EOF

  # Ignores windows with fewer than min_errors errors and divides by at least min_hits hits, so
  # low-traffic services/regions don't page on a handful of requests. Same gate as the Node
  # service-wide monitor; the canary checks have no error floor so they can still fail a deploy.
  query = "sum(last_10m):default_zero(cutoff_min(sum:faire.servlet.request.hit{error:true,http.status_code:5*,env:${var.environment},region:${local.region},service:${local.web_service_name}${local.definitely_bot_filter}}.as_count(), ${local.min_errors}) / clamp_min(sum:faire.servlet.request.hit{env:${var.environment},region:${local.region},service:${local.web_service_name}${local.definitely_bot_filter}}.as_count(), ${local.min_hits})) > ${var.web_api_error_rate_threshold}"

  # Recover below 75% of the alert threshold so services that hover near critical
  # don't flap alert ↔ OK on every evaluation.
  monitor_thresholds {
    critical          = var.web_api_error_rate_threshold
    critical_recovery = var.web_api_error_rate_threshold * 0.75
  }

  notify_no_data = false

  tags = concat(local.tags, ["settings-monitor:true"])
}

locals {
  min_errors = 10
  min_hits   = 100

  min_hits_per_second = format("%.4f", local.min_hits / 600)

  definitely_bot_filter = var.exclude_definitely_bot_from_api_monitors ? ",!cloudflare.security.bot_protection.bot_score_category:definitely_bot" : ""
}

resource "datadog_monitor" "critical_endpoint_error_rate" {
  count = local.pillar_equivalent_monitors_enabled ? 1 : 0

  name = "[${module.common_local_vars.region_title}] Critical Endpoint {{resource_name.name}} has a high error rate in ${local.web_service_name} service"
  type = "query alert"

  message = <<EOF
ALERT DESCRIPTION
- Critical endpoint: {{resource_name.name}} has a high error rate on service: ${local.web_service_name}
- The endpoint has over 10 errors in a 10 minute period
- The endpoint has over 100 requests in a 10 minute period

Analyze the logs and traces for that particular endpoint to understand what's causing an elevated error rate
* If a Critical User Journey is fully broken, check if there's an active major incident (#incidents) or start one.
* Fix the issue by proposing a fix or rollback the change that caused the issue.
* Check #deploys-production for recent changes.
* Seek help from the appropriate pod: {{[faire.pod].name}} which is under pillar: {{[faire.pillar].name}} as needed.

If the endpoint is not really critical, consider removing the critical priority tag in Kotlin.

- [Recent traces](https://faire.datadoghq.com/apm/traces?query=%40_top_level%3A1%20env%3Aproduction%20service%3A${local.web_service_name}%20%40faire.pod%3A{{[faire.pod].name}}&start={{eval "last_triggered_at_epoch-30*60*1000"}}&end={{last_triggered_at_epoch}}&paused=true)
- [APM service overview](https://faire.datadoghq.com/apm/entity/service%3A${local.web_service_name}?env=${var.environment}&hostGroup=${local.region}&paused=false)
- [Recent logs](https://faire.datadoghq.com/logs?query=env%3Aproduction%20service%3A${local.web_service_name}%20%2A%3A%22{{resource_name.name}}%22)
- [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.web_service_name}&live=true)

${lookup(local.extra_messages, "critical_endpoint_error_rate", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "sum(last_10m):cutoff_min(sum:faire.servlet.request.hit{env:${var.environment},region:${local.region},service:${local.web_service_name},faire.priority:critical,error:true,http.status_code:5*,!http.status_code:503${local.definitely_bot_filter}} by {resource_name,faire.pod,faire.pillar}.as_count(), ${local.min_errors}) / cutoff_min(sum:faire.servlet.request.hit{env:${var.environment},region:${local.region},service:${local.web_service_name},faire.priority:critical${local.definitely_bot_filter}} by {resource_name,faire.pod,faire.pillar}.as_count(), ${local.min_hits}) > ${var.web_api_error_rate_threshold}"

  # Recover below 75% of the alert threshold so groups that hover near critical
  # don't flap alert ↔ OK on every evaluation.
  monitor_thresholds {
    critical          = var.web_api_error_rate_threshold
    critical_recovery = var.web_api_error_rate_threshold * 0.75
  }

  require_full_window = true
  new_group_delay     = 60

  # When traffic drops after a spike, show no data and auto-resolve after 1h instead of staying triggered.
  on_missing_data = "show_no_data"
  timeout_h       = 1

  tags = local.tags
}

resource "datadog_monitor" "service_latency" {
  name = "[${module.common_local_vars.region_title}] High latency across service ${local.web_service_name}"
  type = "query alert"

  message = <<EOF
${local.web_service_name} has an overall request latency (`${var.web_api_latency_aggregator}`) that exceeds expectations in region ${local.region}.
Take a look at the [APM](https://faire.datadoghq.com/apm/services/${local.web_service_name}/operations/servlet.request/resources?env=production&hostGroup=${local.region}) traces to understand what's causing an issue.
Also check the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.web_service_name}&live=true) to rule out GC-induced latency.

To investigate, check if the latency regression timeline lines up with a recent deployment. If it does, roll back to the previous deploy through the [release tool](https://release-tool.faire.team/). If there is currently a deploy happening, contact the person who's doing the release immediately to kill it.

Can also check the [#deploys-production](https://faire-wholesale.slack.com/archives/C87RKLBMH) channel to verify whether the issue is related to a recent setting change or config change (pay attention to the changes that seem service-related). If true, override the setting/config var back to previous value.

You should adjust this threshold [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}).
${lookup(local.extra_messages, "service_latency", "")}
${local.disclaimer}
Notify: ${local.notify_target}

@webhook-settings-monitors
EOF

  # Drops datapoints whose request rate is below min_hits per 10 minutes so low-traffic
  # services/regions don't page on a few slow requests. as_count() can't be used with avg(),
  # so this gates each datapoint's rate rather than the window's total hits.
  query = "avg(last_${var.web_api_period_threshold}m):${var.web_api_latency_aggregator}:faire.servlet.request{env:${var.environment},region:${local.region},service:${local.web_service_name}}.fill(zero) * 1000 * cutoff_min(sum:faire.servlet.request.hit{env:${var.environment},region:${local.region},service:${local.web_service_name}}.as_rate(), ${local.min_hits_per_second}) / sum:faire.servlet.request.hit{env:${var.environment},region:${local.region},service:${local.web_service_name}}.as_rate() > ${var.web_api_latency_threshold}"

  monitor_thresholds {
    critical = var.web_api_latency_threshold
  }

  notify_no_data = false

  tags = concat(local.tags, ["settings-monitor:true"])
}

resource "datadog_monitor" "service_request_queueing" {
  name = "[${module.common_local_vars.region_title}] Service ${local.web_service_name} is queueing requests"
  type = "query alert"

  message = <<EOF
${local.web_service_name} has been queueing many requests for at least 5 minutes in production in region ${local.region}. Under normal circumstances, there should be no queueing; spikes of queueing may rarely happen, but should never last for minutes. This can be a sign of some very low-level issues that might not surface on the APM, as request queueing (or worse, rejection) happens before various instrumentations. Follow the following steps:

1. Roll the pods. This should immediately mitigate any user-facing symptoms and buy you some time to investigate. However, the pod rolling may not progress if too many pods are affected, in which case page Platform oncall to kill the pods manually.
2. Take a look at the [APM](https://faire.datadoghq.com/apm/entity/service%3A${local.web_service_name}?env=${var.environment}&hostGroup=${local.region}&paused=false) for ${local.web_service_name} to see request volume and latency around the queueing window.
3. Take a look at the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.web_service_name}&live=true) (the "Jetty thread pool" chart) to see how severe the queueing is and if you have other problems like GC.
4. Examine any correlated changes in #deploys-production.

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  # 100 is somewhat arbitrary. Misk by default allows queueing up to 300 but Faire services rarely queue any request.
  query = "min(last_5m):max:misk.jetty_thread_pool_queued_jobs{env:${var.environment},region:${local.region},service:${local.web_service_name}} > 100"

  monitor_thresholds {
    critical = 100
  }

  notify_no_data = false

  tags = local.tags
}
