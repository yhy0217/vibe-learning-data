# Streamlined DTF estimate absorption (AbsorbUninvoicedDtfEstimatesTask on backend-worker), the tail of the flow
# monitored in monitors_dtf_reconciliation.tf.
#
# A streamlined brand order whose reconciliation window closes without a carrier invoice has its upfront DTF estimate
# absorbed: the retailer keeps paying the estimate and Faire keeps it without a carrier bill. Every absorbed estimate
# is a shipment the carrier invoice ingestion never matched, so the absorbed share of settled streamlined orders is
# the end-to-end health signal for the program. The share alerts through a composite with a minimum weekly volume,
# like the ingestion rate monitors.

locals {
  dtf_absorption_log_messages = {
    absorbed        = "Absorbed the upfront DTF estimate"
    absorption_skip = "Skipping DTF estimate absorption"
  }

  dtf_absorption_logs_url = {
    for key, message in local.dtf_absorption_log_messages :
    key => "https://faire.datadoghq.com/logs?query=${urlencode("service:backend-worker env:production \"${message}\"")}&storage=flex_tier&from_ts={{eval \"last_triggered_at_epoch-24*60*60*1000\"}}&to_ts={{last_triggered_at_epoch}}&live=false"
  }

  dtf_absorption_absorbed = "sum:faire.duties.dtf_estimate_absorption.outcome{env:production AND result IN (absorbed_without_invoice, absorbed_payment_plan)}.as_count()"
  dtf_absorption_settled  = "${local.dtf_absorption_absorbed} + sum:faire.duties.dtf_reconciliation.outcome{env:production AND is_retry:false AND NOT result:log_only}.as_count()"

  dtf_absorption_tags = concat(local.tags, ["feature:dtf-reconciliation"])
}

resource "datadog_monitor" "dtf_reconciliation_absorbed_share_value" {
  name = "DTF reconciliation: absorbed estimate share value"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF reconciliation: too many estimates absorbed without a carrier invoice", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_7d):default_zero(${local.dtf_absorption_absorbed}) / (${local.dtf_absorption_settled}) * 100 > 25"

  monitor_thresholds {
    critical = 25
    warning  = 10
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_absorption_tags
}

resource "datadog_monitor" "dtf_reconciliation_settled_volume" {
  name = "DTF reconciliation: settled streamlined brand order volume"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF reconciliation: too many estimates absorbed without a carrier invoice", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_7d):default_zero(${local.dtf_absorption_settled}) >= 20"

  monitor_thresholds {
    critical = 20
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_absorption_tags
}

resource "datadog_monitor" "dtf_reconciliation_absorbed_share" {
  name = "DTF reconciliation: too many estimates absorbed without a carrier invoice"
  type = "composite"

  message = <<EOF
{{^is_recovery}}
**The share of streamlined DTF brand orders settled in the last week whose estimate was absorbed because no carrier invoice ever arrived is above the {{#is_warning}}warning (10%){{/is_warning}}{{#is_alert}}critical (25%){{/is_alert}} threshold.** An absorbed estimate is a shipment the carrier invoice ingestion never matched: either the carrier did not bill it, or its charge was rejected, unresolved, or lost upstream. Fires only once at least 20 streamlined brand orders settled in the week.

Compare against the ingestion monitors and the dashboard's unresolved and retained counts, then sample absorbed brand orders from the logs and look their tracking codes up in the carrier invoice files.

- [Ingestion dashboard](${local.dtf_ingestion_dashboard_url})
- [Absorbed estimate logs](${local.dtf_absorption_logs_url.absorbed})
{{/is_recovery}}

{{#is_recovery}}
**Recovered:** The absorbed share of settled streamlined DTF brand orders is back below the threshold, or the weekly volume dropped below the minimum.
{{/is_recovery}}

${module.dtf_reconciliation_absorbed_share.message}

${local.disclaimer}
EOF

  query = "${datadog_monitor.dtf_reconciliation_absorbed_share_value.id} && ${datadog_monitor.dtf_reconciliation_settled_volume.id}"

  notify_no_data = false
  priority       = 3

  tags = local.dtf_absorption_tags
}

module "dtf_reconciliation_absorbed_share" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: too many estimates absorbed without a carrier invoice"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-absorbed-share"
  priority                  = "P3"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
More than the expected share of streamlined DTF brand orders settled in the last week had their upfront estimate absorbed because no carrier invoice was reconciled within the reconciliation window. Each one is a shipment the carrier invoice ingestion never matched.

Sample absorbed brand orders from the "Absorbed the upfront DTF estimate" logs on backend-worker, look their tracking codes up in the carrier invoice files, and check the ingestion monitors for rejected, unresolved or retained charges.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "dtf_absorption_unexpected_skip" {
  name = "DTF reconciliation: estimate absorption skipped unexpectedly ({{result.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**AbsorbUninvoicedDtfEstimateJob selected a streamlined brand order whose reconciliation window has closed but could not absorb its estimate: `{{result.name}}`.** The brand order keeps waiting for an invoice that will not come, and is selected again every night.

- `brand_order_not_found`, `brand_order_not_enrolled`: the sweep query and the handler disagree about the brand order.
- `no_estimate`: a streamlined brand order shipped without a checkout DTF estimate.

- [Absorption skip logs](${local.dtf_absorption_logs_url.absorption_skip})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No unexpected `{{result.name}}` DTF estimate absorption skips in the last day.
{{/is_recovery}}

${module.dtf_absorption_unexpected_skip.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_estimate_absorption.outcome{env:production,is_expected:false} by {result}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_absorption_tags
}

module "dtf_absorption_unexpected_skip" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: estimate absorption skipped unexpectedly ({{result.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-absorption-unexpected-skip-{{result.name}}"
  priority                  = "P3"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
AbsorbUninvoicedDtfEstimateJob skipped a streamlined DTF brand order it had selected with reason {{result.name}}. The brand order's reconciliation window has closed without a carrier invoice but its estimate is not absorbed, and the nightly sweep selects it again every run.

Open the "Skipping DTF estimate absorption" logs on backend-worker for the brand order tokens and fix the data on the brand order or the sweep query.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}
