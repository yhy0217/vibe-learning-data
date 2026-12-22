locals {
  cutover_playbook_url = "https://www.notion.so/faire/Shippint-cost-estimate-rollout-monitoring-plan-3682efb5c25a8043a8ebc25435fcb3be"
}

resource "datadog_monitor" "shipping_web_get_shipping_estimates_error_rate" {
  name = "shipping-web GetShippingEstimates error rate elevated"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
Elevated error rate on `GetShippingEstimates` (shipping-web) > 5% over 5m.

Playbook: ${local.cutover_playbook_url}

@slack-pod-value-platform-alerts
{{/is_alert}}

${local.disclaimer}
EOF

  query = <<EOF
sum(last_5m):100 * (
  sum:trace.servlet.request.hits{service:shipping-web,resource_name:post_/faire.shipping.shippingrpcserviceapis/getshippingestimates,env:production,http.status_code:5*,!http.status_code:503,!http.status_code:521}.as_count()
) / cutoff_min(
  sum:trace.servlet.request.hits{service:shipping-web,resource_name:post_/faire.shipping.shippingrpcserviceapis/getshippingestimates,env:production}.as_count(),
  100
) > 5
EOF

  monitor_thresholds {
    critical = 5
    warning  = 2
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 60
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "shipping_web_get_shipping_estimates_p95_latency" {
  name = "shipping-web GetShippingEstimates p95 latency elevated"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
p95 latency on `GetShippingEstimates` (shipping-web) > 8s over 15m.

Playbook: ${local.cutover_playbook_url}

@slack-pod-value-platform-alerts
{{/is_alert}}

${local.disclaimer}
EOF

  query = "percentile(last_15m):p95:faire.servlet.request{service:shipping-web,resource_name:post_/faire.shipping.shippingrpcserviceapis/getshippingestimates,env:production} > 8"

  monitor_thresholds {
    critical = 8
    warning  = 6
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 60
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "shipping_web_get_shipping_estimates_p99_latency" {
  name = "shipping-web GetShippingEstimates p99 latency elevated"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
p99 latency on `GetShippingEstimates` (shipping-web) > 15s over 15m.

Playbook: ${local.cutover_playbook_url}

@slack-pod-value-platform-alerts
{{/is_alert}}

${local.disclaimer}
EOF

  query = "percentile(last_15m):p99:faire.servlet.request{service:shipping-web,resource_name:post_/faire.shipping.shippingrpcserviceapis/getshippingestimates,env:production} > 15"

  monitor_thresholds {
    critical = 15
    warning  = 10
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 60
  renotify_statuses   = ["alert"]

  tags = local.tags
}

resource "datadog_monitor" "shipping_cost_floor_hit_zero_input_rate" {
  name = "Shipping Cost Prediction — floor_hit ZERO_INPUT rate elevated"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
ZERO_INPUT floor hits exceed 10% of shipment-level shipping cost predictions on shipping-web over 1h.

Playbook: ${local.cutover_playbook_url}

@slack-pod-value-platform-alerts
{{/is_alert}}

${local.disclaimer}
EOF

  query = <<EOF
sum(last_1h):cutoff_min(
  sum:faire.shipping_cost_prediction.floor_hit{service:shipping-web,env:production,trigger:zero_input}.as_count(),
  10
) / count:faire.real_shipping_cost_estimator.estimated_shipping_cost_usd{service:shipping-web,env:production}.as_count() * 100 > 10
EOF

  monitor_thresholds {
    critical = 10
    warning  = 7
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 60
  renotify_statuses   = ["alert"]

  tags = concat(local.tags, ["team:shipping-cost"])
}

resource "datadog_monitor" "shipping_cost_floor_hit_negative_input" {
  name = "Shipping Cost Prediction — floor_hit NEGATIVE_INPUT detected"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
NEGATIVE_INPUT floor hits exceed 0.3% of shipment-level shipping cost predictions on shipping-web over 1h. Indicates model/feature bug.

Playbook: ${local.cutover_playbook_url}

@slack-pod-value-platform-alerts
{{/is_alert}}

${local.disclaimer}
EOF

  query = <<EOF
sum(last_1h):sum:faire.shipping_cost_prediction.floor_hit{service:shipping-web,env:production,trigger:negative_input}.as_count() / cutoff_min(
  count:faire.real_shipping_cost_estimator.estimated_shipping_cost_usd{service:shipping-web,env:production}.as_count(),
  1500
) * 100 > 0.3
EOF

  monitor_thresholds {
    critical = 0.3
    warning  = 0.2
  }

  notify_no_data      = false
  require_full_window = false
  renotify_interval   = 240
  renotify_statuses   = ["alert"]

  tags = concat(local.tags, ["team:shipping-cost"])
}
