locals {
  critical_endpoint_unavailable_page_threshold  = 0.5
  critical_endpoint_unavailable_slack_threshold = 0.25
  critical_endpoint_unavailable_min_errors      = 50
  critical_endpoint_unavailable_min_hits        = 100
  critical_endpoint_unavailable_filter          = "env:production,service:shipping-web,faire.priority:critical"
}

# The shared critical_endpoint_error_rate monitor ignores 503s, which is how shipping-web reports EasyPost outages and
# timeouts. This pages on sustained upstream unavailability instead of on short EasyPost blips.
resource "datadog_monitor" "critical_endpoint_unavailable_rate" {
  name = "Critical shipping-web endpoint {{resource_name.name}} is returning 503s at a sustained high rate"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**More than ${local.critical_endpoint_unavailable_page_threshold * 100}% of requests to critical endpoint `{{resource_name.name}}` returned 503 over the last 15 minutes.**

shipping-web returns 503 when an upstream it depends on, usually EasyPost, is unavailable or times out. Short EasyPost blips are expected and do not trigger this monitor; this one means the outage is sustained.

**Customer impact:** Brands cannot get Ship With Faire rates or buy labels through the affected endpoint.

Observed 503 rate: {{value}}

* Check https://www.easypoststatus.com/ and reach out to EasyPost via Slack if the outage is on their side.
* Check [EasyPost call logs](https://faire.datadoghq.com/logs?query=service%3Ashipping-web%20env%3Aproduction%20%22api.easypost.com%22%20status%3Awarn&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) for `status=503` responses or `InterruptedIOException` timeouts.
* If EasyPost looks healthy, check [recent traces](https://faire.datadoghq.com/apm/traces?query=service%3Ashipping-web%20env%3Aproduction%20%40http.status_code%3A503&start={{eval "last_triggered_at_epoch-30*60*1000"}}&end={{last_triggered_at_epoch}}&paused=true) and #deploys-production for a shipping-side cause.

Notify: @pagerduty-backend-value
{{/is_alert}}

{{#is_warning}}
**More than ${local.critical_endpoint_unavailable_slack_threshold * 100}% of requests to critical endpoint `{{resource_name.name}}` returned 503 over the last 15 minutes.** Observed 503 rate: {{value}}

@slack-pod-shipping-alerts
{{/is_warning}}

{{#is_recovery}}
**Recovered:** 503 rate for `{{resource_name.name}}` is back below the alert threshold.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_15m):cutoff_min(sum:faire.servlet.request.hit{${local.critical_endpoint_unavailable_filter},http.status_code:503} by {resource_name}.as_count(), ${local.critical_endpoint_unavailable_min_errors}) / cutoff_min(sum:faire.servlet.request.hit{${local.critical_endpoint_unavailable_filter}} by {resource_name}.as_count(), ${local.critical_endpoint_unavailable_min_hits}) > ${local.critical_endpoint_unavailable_page_threshold}"

  monitor_thresholds {
    critical          = local.critical_endpoint_unavailable_page_threshold
    critical_recovery = local.critical_endpoint_unavailable_page_threshold * 0.75
    warning           = local.critical_endpoint_unavailable_slack_threshold
  }

  require_full_window = true
  new_group_delay     = 60
  on_missing_data     = "show_no_data"
  timeout_h           = 1
  renotify_interval   = 60
  renotify_statuses   = ["alert"]
  priority            = 1

  tags = local.tags
}
