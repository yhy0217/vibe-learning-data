resource "datadog_monitor" "swf_rates_no_rates_elevated" {
  name = "EasyPost failing to return SWF rates at an elevated rate"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated share of SWF rate lookups from EasyPost had no rates returned.**

**Customer impact:** A high share of SWF rate lookups from EasyPost are returning no rates. Affected brands are not shown SWF rates and have to fall back to another shipping method.

Triggered at (UTC): {{last_triggered_at}}
Observed no-rate proportion: {{value}}

Playbook: https://www.notion.so/faire/Elevated-share-of-SWF-rate-lookups-from-EasyPost-had-no-rates-returned-35d2efb5c25a80d18fd7ed171160fd83?source=copy_link

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** The share of SWF rate lookups with no rates is back below the alert threshold.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  # Proportion of swf_rates_requested with has_rates:false over all SWF rate requests (production, shipping product area).
  query = "sum(last_30m):sum:faire.shipments.ship_with_faire.swf_rates_requested{env:production,faire.product_area:shipping,has_rates:false}.as_count() / sum:faire.shipments.ship_with_faire.swf_rates_requested{env:production,faire.product_area:shipping}.as_count() > 0.2"

  monitor_thresholds {
    critical = 0.2
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "swf_order_purchased_anomaly" {
  name = "Anomaly: Ship with Faire orders purchased volume"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**SWF orders purchased volume is anomalously low:** at least 100% of datapoints in the last 5 minutes are below the predicted bounds.

Triggered at (UTC): {{last_triggered_at}}
Value: {{value}}

Playbook: https://www.notion.so/faire/Anomaly-Ship-with-Faire-orders-purchased-volume-35f2efb5c25a8061aec8e42e08563263?source=copy_link

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** SWF orders purchased volume is back within expected bounds.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  # Robust weekly anomaly on swf_order_purchased.duration (count for volume); interval=60s steps within the 5m alert_window (trigger_window must match alert_window).
  query = <<EOF
avg(last_4h):anomalies(
  count:faire.shipments.ship_with_faire.swf_order_purchased.duration{env:production,faire.product_area:shipping}.as_count(),
  'robust',
  2,
  direction='below',
  interval=60,
  alert_window='last_5m',
  count_default_zero='true',
  seasonality='weekly'
) >= 1.0
EOF

  monitor_thresholds {
    critical          = 1.0
    critical_recovery = 0
  }

  monitor_threshold_windows {
    trigger_window  = "last_5m"
    recovery_window = "last_5m"
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "easypost_api_request_volume_anomaly" {
  name = "Elevated EasyPost API Request Volume"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated EasyPost API request volume:** more than 40,000 requests to EasyPost in the last 10 minutes.

**Customer impact:** This monitor firing on its own does not necessarily indicate customer impact, but it does mean we are making more requests to EasyPost than expected. This carries monetary and potential scalability concerns.

Triggered at (UTC): {{last_triggered_at}}
Request count (last 10m): {{value}}

Playbook: https://www.notion.so/faire/Elevated-EasyPost-API-Request-Volume-35f2efb5c25a8061b83dd5b640660636?source=copy_link

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** EasyPost API request volume is back below the alert threshold (40,000 requests in 10 minutes).

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_10m):sum:trace.okhttp.request.hits{env:production,peer.hostname:api.easypost.com}.as_count() > 40000"

  monitor_thresholds {
    critical = 40000
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "easypost_swf_carrier_errors_anomaly" {
  name = "Anomaly: Elevated EasyPost carrier errors on SWF create_order"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated EasyPost carrier errors on SWF for api_source create_order.**

**Customer impact:** Errors translate to a specific carrier not being displayed as a SWF option.

Triggered at (UTC): {{last_triggered_at}}
Value: {{value}}

Playbook: https://www.notion.so/faire/Elevated-EasyPost-carrier-errors-on-SWF-for-api_source-api_source-name-35f2efb5c25a80e18761caba483ef1dc?source=copy_link

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** EasyPost carrier errors on SWF for api_source create_order are back within expected bounds.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  # Robust weekly anomaly on carrier_rate_error_received for create_order (production, shipping product area); interval=60s steps within the 10m alert_window (trigger_window must match alert_window).
  # Exclude EasyPost informational multi-shipment rate messages (not carrier errors).
  query = <<EOF
avg(last_4h):anomalies(
  sum:faire.shipments.ship_with_faire.carrier_rate_error_received{env:production,faire.product_area:shipping,api_source:create_order,!message:*multi-shipment_rate_includes_this_shipment*}.as_count(),
  'robust',
  3,
  direction='above',
  interval=60,
  alert_window='last_10m',
  count_default_zero='true',
  seasonality='weekly'
) >= 1
EOF

  monitor_thresholds {
    critical          = 1
    critical_recovery = 0
  }

  monitor_threshold_windows {
    trigger_window  = "last_10m"
    recovery_window = "last_15m"
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "easypost_swf_carrier_errors_buy_order_threshold" {
  name = "Elevated EasyPost carrier errors on SWF buy_order"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated EasyPost carrier errors on SWF for api_source buy_order:** more than 400 carrier rate errors in the last 15 minutes.

**Customer impact:** Errors translate to a brand not being able to buy a specific rate they were shown.

Triggered at (UTC): {{last_triggered_at}}
Error count (last 15m): {{value}}

Playbook: https://www.notion.so/faire/Elevated-EasyPost-carrier-errors-on-SWF-for-api_source-api_source-name-35f2efb5c25a80e18761caba483ef1dc?source=copy_link

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** EasyPost carrier errors on SWF for api_source buy_order are back below the alert threshold (400 errors in 15 minutes).

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_15m):sum:faire.shipments.ship_with_faire.carrier_rate_error_received{env:production,faire.product_area:shipping,api_source:buy_order}.as_count() > 400"

  monitor_thresholds {
    critical = 400
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "avalara_dtf_checkout_latency_elevated" {
  name = "Elevated Avalara DTF API latency during checkout"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated Avalara DTF latency during checkout:** average `createTransaction` latency on web is above 1000ms over 15m.

**Customer impact:** Slower DTF tax/duty estimates at checkout; may increase checkout page load time or time-to-estimate.

Triggered at (UTC): {{last_triggered_at}}
Observed avg latency (ms): {{value}}

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** Avalara DTF checkout latency is back below the alert threshold.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "avg(last_15m):avg:faire.avalara.dtf.request_latency{env:production,faire.product_area:duties,container_type:web,!result:disabled} > 1000"

  monitor_thresholds {
    critical = 1000
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "avalara_dtf_api_avalara_error_rate_elevated" {
  name = "Elevated Avalara DTF API avalara_error rate"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated Avalara DTF API avalara_error rate:** an elevated share of `createTransaction` calls returned `avalara_error`.

**Customer impact:** Retailers may see missing or stale DTF estimates at checkout, incorrect duties/taxes display, or fallback behavior depending on product path.

Triggered at (UTC): {{last_triggered_at}}
Observed error rate: {{value}} (fraction; 0.03 = 3%)

Playbook: https://www.notion.so/faire/Elevated-Avalara-DTF-API-avalara_error-rate-3802efb5c25a80f18af5c92b299a7338?source=copy_link

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** Avalara DTF `avalara_error` rate is back below the alert threshold.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):(count:faire.avalara.dtf.request_latency{env:production AND faire.product_area:duties AND result:avalara_error}.as_count()) / (count:faire.avalara.dtf.request_latency{env:production,faire.product_area:duties,!result:disabled}.as_count()) > 0.03"

  monitor_thresholds {
    critical = 0.03
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "avalara_dtf_api_transport_error_rate_elevated" {
  name = "Elevated Avalara DTF API transport_error rate"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Elevated Avalara DTF API transport_error rate:** an elevated share of `createTransaction` calls returned `transport_error`.

**Customer impact:** Retailers may see missing or stale DTF estimates at checkout, incorrect duties/taxes display, or fallback behavior depending on product path.

Triggered at (UTC): {{last_triggered_at}}
Observed error rate: {{value}} (fraction; 0.03 = 3%)

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** Avalara DTF `transport_error` rate is back below the alert threshold.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_10m):(count:faire.avalara.dtf.request_latency{env:production AND faire.product_area:duties AND result:transport_error}.as_count()) / (count:faire.avalara.dtf.request_latency{env:production,faire.product_area:duties,!result:disabled}.as_count()) > 0.03"

  monitor_thresholds {
    critical = 0.03
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "avalara_dtf_api_request_volume_anomaly" {
  name = "Anomaly: Avalara DTF API request volume"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Avalara DTF request volume is anomalous:** more or fewer `createTransaction` calls than expected for this time of week.

**Customer impact:** A drop may mean checkout DTF estimates are skipped or failing open; a spike may indicate retries, duplicate calls, or unexpected traffic.

Triggered at (UTC): {{last_triggered_at}}
Anomaly score: {{value}}

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** Avalara DTF request volume is back within expected bounds.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = <<EOF
avg(last_4h):anomalies(
  count:faire.avalara.dtf.request_latency{env:production,faire.product_area:duties,!result:disabled}.as_count(),
  'robust',
  3,
  direction='both',
  interval=60,
  alert_window='last_10m',
  count_default_zero='true',
  seasonality='weekly'
) >= 1
EOF

  monitor_thresholds {
    critical          = 1
    critical_recovery = 0
  }

  monitor_threshold_windows {
    trigger_window  = "last_10m"
    recovery_window = "last_15m"
  }

  on_missing_data     = "show_no_data"
  require_full_window = false
  renotify_interval   = 1440
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "easypost_multi_parcel_validation_failed" {
  name = "EasyPost multi-parcel validation failed"
  type = "log alert"

  message = <<EOF
{{#is_alert}}
**Our assumptions on EasyPost's multi-parcel response structure have been violated.** Check the tagged reasons and carriers on the logs to assess impact.

**Customer impact:** Each log represents a time when the selected rates we got on an EasyPost multi-parcel response did not match the expected structure. Impact will depend on the discrepancy, but we are likely **misrepresenting the shipping cost to the affected customers.**

Triggered at (UTC): {{last_triggered_at}}

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** EasyPost multi-parcel validation failures are no longer present.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = <<EOF
logs("env:production \"EasyPost multi-parcel validation failed\" status:warn").index("*").rollup("count").last("5m") > 0
EOF

  monitor_thresholds {
    critical = 0
  }

  groupby_simple_monitor = false
  include_tags           = false
  on_missing_data        = "default"
  priority               = 1
  require_full_window    = false

  tags = local.tags
}

resource "datadog_monitor" "easypost_invalid_shipper_number_detected" {
  name = "EasyPost: Invalid Shipper Number Detected for Carrier {{[@request_body.carrier].name}}"
  type = "log alert"

  message = <<EOF
{{#is_alert}}
**EasyPost is reporting an invalid shipper number for carrier {{[@request_body.carrier].name}}.** This usually indicates that one of our carrier accounts has been suspended or need re-auth.

UPS DAP is excluded intentionally since each brand has its own carrier account.

**Customer impact:** Brands are not able to purchase labels for the country + carrier the affected carrier account is for.

**Next steps:**
- Check for elevated errors or logs on SWF label purchases for the affected carrier ({{log.attributes.@request_body.carrier}}) to determine which carrier account is causing issues.
- Escalate to our internal main contact for the carrier as called out in the [Third-Party partner contact book](https://app.notion.com/p/faire/Third-Party-partner-contact-book-1212efb5c25a80a69473f76cd6fd86c2?source=copy_link).
- Reach out to EasyPost for support via Slack.

Triggered at (UTC): {{last_triggered_at}}

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** EasyPost invalid shipper number errors for carrier {{[@request_body.carrier].name}} are no longer present.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = <<EOF
logs("\"Outbound API call made to https://api.easypost.com/v2/orders/\" (@response.error.message:\"The Shipper's shipper number cannot be used for the shipment\" OR @response.error.message:\"Missing or invalid shipper number\") (@resource_name:\"post_/faire.shipping.ShippingRPCServiceApis/BuySwfRate\" OR @resource_name:\"post_/faire.shipping.ShippingRPCServiceApis/BuyAndCreateReturnShipments\") -@request_body.carrier:UPSDAPPLATFORM env:production").index("*").rollup("count").by("@request_body.carrier").last("5m") > 0
EOF

  monitor_thresholds {
    critical = 0
  }

  enable_logs_sample     = true
  groupby_simple_monitor = false
  new_group_delay        = 60
  on_missing_data        = "default"
  priority               = 1
  require_full_window    = false

  tags = local.tags
}

module "unmapped_easypost_error_jira" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.2.1"

  title                     = "[Monitor] Unmapped EasyPost error: {{[@easyPostErrorCode].name}} — {{[@easyPostErrorMessage].name}}"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "easypost-unmapped-{{[@easyPostErrorMessage].name}}-{{[@easyPostErrorCode].name}}"
  priority                  = "P2"
  issue_type                = "TechDebt"
  labels                    = ["dd-monitor-ticket", "auto-triaged"]
  renotify_comment          = "Triggered again"
  reopen_comment            = "Reopening"
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
An unmapped EasyPost error was logged in production — the code/message pair below didn't match a known EasyPost error type and fell through to the default handler.

* @easyPostErrorMessage: {{[@easyPostErrorMessage].name}}
* @easyPostErrorCode: {{[@easyPostErrorCode].name}}

[Unmapped EasyPost error playbook|https://www.notion.so/faire/Unmapped-EasyPost-error-playbook-3812efb5c25a80f8b573f66cad2503c2]

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}

[View triggering alert in Datadog|{{alert_link}}]
EOF
}

resource "datadog_monitor" "unmapped_easypost_error" {
  name = "Unmapped EasyPost error"
  type = "log alert"

  query = <<EOT
logs("status:warn \"unmapped EasyPost error\" env:production (@http.request.pathname:\"/faire.shipping.ShippingRPCServiceApis/GetSwfRates\" OR @http.request.pathname:\"/faire.shipping.ShippingRPCServiceApis/BuySwfRate\")").index("*").rollup("count").by("@easyPostErrorMessage,@easyPostErrorCode").last("5m") > 0
EOT

  message = <<EOF
${module.unmapped_easypost_error_jira.message}

${local.disclaimer}
EOF

  monitor_thresholds {
    critical = 0
  }

  enable_logs_sample     = true
  evaluation_delay       = 60
  groupby_simple_monitor = false
  new_group_delay        = 60
  on_missing_data        = "default"
  priority               = 3
  renotify_interval      = 1440
  renotify_statuses      = ["alert"]
  require_full_window    = false

  tags = concat(local.tags, ["jira.priority:P2"])
}

resource "datadog_monitor" "critical_priority_shipping_error_logs" {
  name = "High volume of CRITICAL-priority shipping error logs"
  type = "log alert"

  message = <<EOF
{{#is_alert}}
**Elevated volume of error logs on a CRITICAL-priority shipping job: {{[@job].name}}**

`job_priority:CRITICAL` is reserved for jobs whose failure has serious user-visible or business impact, so a burst of these error logs on the shipping product area is likely a real incident. Inspect the sample logs for `{{[@job].name}}` and assess customer impact.

Triggered at (UTC): {{last_triggered_at}}
Error log count (last 10m): {{value}}

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** CRITICAL-priority shipping error logs for `{{[@job].name}}` are back below the alert threshold.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  # Counts production error logs tagged job_priority:CRITICAL and faire.product_area:shipping over the last 10 minutes,
  # grouped by job so each failing job alerts independently. Baseline is effectively zero, so the per-job threshold
  # guards against incidental one-off errors while surfacing the specific job in the alert.
  # Excludes CRDB shadow-read misses (database_shadow_read_crdb:true): these are errors logged by the shadow-read
  # comparison path replaying a MySQL read against CRDB, not failures of the live read/write path, so they don't
  # reflect real customer impact.
  query = <<EOT
logs("env:production status:error @job_priority:CRITICAL @faire.product_area:shipping -@database_shadow_read_crdb:true").index("*").rollup("count").by("@job").last("10m") > 10
EOT

  monitor_thresholds {
    critical = 10
  }

  enable_logs_sample     = true
  evaluation_delay       = 60
  groupby_simple_monitor = false
  new_group_delay        = 60
  on_missing_data        = "default"
  priority               = 2
  renotify_interval      = 60
  renotify_statuses      = ["alert"]
  require_full_window    = false

  tags = local.tags
}
