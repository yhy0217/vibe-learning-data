# Streamlined DTF reconciliation charge payments (DtfReconciliationPaymentHandler on backend-worker), downstream of
# the reconciliation job monitored in monitors_dtf_reconciliation.tf.
#
# Every processor outcome for a payment that charged a retailer a DTF reconciliation shortfall is applied to the brand
# order's reconciliation row. A superseded payment or a reconciliation already past the state the outcome could move
# is ignored by design, but a payment with no brand order, or a brand order with no reconciliation row, is a data
# bug: the money moved and nothing records it against a reconciliation. This monitor fires on any such outcome.

locals {
  dtf_charge_payment_log_messages = {
    no_brand_order           = "DTF reconciliation payment has no brand order"
    reconciliation_not_found = "No DTF reconciliation found for the brand order of a DTF reconciliation payment"
  }

  dtf_charge_payment_logs_url = {
    for key, message in local.dtf_charge_payment_log_messages :
    key => "https://faire.datadoghq.com/logs?query=${urlencode("service:backend-worker env:production \"${message}\"")}&storage=flex_tier&from_ts={{eval \"last_triggered_at_epoch-24*60*60*1000\"}}&to_ts={{last_triggered_at_epoch}}&live=false"
  }

  dtf_charge_payment_tags = concat(local.tags, ["feature:dtf-reconciliation"])
}

resource "datadog_monitor" "dtf_reconciliation_charge_payment_without_reconciliation" {
  name = "DTF reconciliation: charge payment has no reconciliation to settle ({{outcome.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A DTF reconciliation charge payment reported `{{event.name}}` but there was no reconciliation to apply it to: `{{outcome.name}}`.** The retailer's money moved, or failed to, and no reconciliation row records it, so the brand order's DTF state is wrong.

- `no_brand_order`: the payment has no brand order token. A DTF reconciliation payment is always created for a brand order, so the payment row is malformed.
- `reconciliation_not_found`: the brand order has no reconciliation row, although one is created before the charge is attempted. The row was deleted or the payment belongs to a different brand order.

The error log line carries the payment token and, when present, the brand order token.

- [No brand order logs](${local.dtf_charge_payment_logs_url.no_brand_order})
- [No reconciliation logs](${local.dtf_charge_payment_logs_url.reconciliation_not_found})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No `{{outcome.name}}` DTF reconciliation charge payment outcomes in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_charge_payment_without_reconciliation.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_reconciliation.charge_payment{env:production AND outcome IN (no_brand_order, reconciliation_not_found)} by {outcome,event}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_charge_payment_tags
}

module "dtf_reconciliation_charge_payment_without_reconciliation" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: charge payment has no reconciliation to settle ({{outcome.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-charge-payment-without-reconciliation-{{outcome.name}}"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
A DTF reconciliation charge payment reported {{event.name}} but DtfReconciliationPaymentHandler found no reconciliation to apply it to ({{outcome.name}}). The retailer's money moved, or failed to, and no reconciliation row records it, so the brand order's DTF reconciliation state is wrong.

Open the DTF reconciliation payment error logs on backend-worker for the payment token, find the brand order the payment was created for, and correct the reconciliation row by hand.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}
