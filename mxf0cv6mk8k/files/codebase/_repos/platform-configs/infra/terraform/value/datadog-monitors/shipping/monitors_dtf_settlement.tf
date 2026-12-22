# Streamlined DTF reconciliation settlement on the payments side (backend-worker), downstream of the reconciliation
# job monitored in monitors_dtf_reconciliation.tf.
#
# Once DtfReconciliationJobHandler has charged or refunded a retailer, the payment and refund outcomes land in
# DtfReconciliationPaymentHandler, DtfReconciliationRefundEventListener and DtfReconciliationChargeRefunder. A failed
# or returned charge is retried by the reconciliation job, but a failed refund, or a refund of a share of the charge
# that could not be queued, is only logged: nothing in the system retries it, so each one is a retailer who has to be
# paid back by hand.

locals {
  dtf_settlement_log_messages = {
    manual_follow_up = "paid back by hand"
    refund_failed    = "DTF reconciliation refund"
  }

  dtf_settlement_logs_url = {
    for key, message in local.dtf_settlement_log_messages :
    key => "https://faire.datadoghq.com/logs?query=${urlencode("service:backend-worker env:production \"${message}\"")}&storage=flex_tier&from_ts={{eval \"last_triggered_at_epoch-24*60*60*1000\"}}&to_ts={{last_triggered_at_epoch}}&live=false"
  }

  dtf_settlement_tags = concat(local.tags, ["feature:dtf-reconciliation"])
}

resource "datadog_monitor" "dtf_reconciliation_refund_failed" {
  name = "DTF reconciliation: retailer refund failed ({{reason.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A streamlined DTF reconciliation refund failed on the processor: `{{reason.name}}`.** Nothing in the system re-queues a failed refund, so the retailer has to be paid back by hand.

- `refund_dtf_after_reconciliation`: the carrier invoiced less than the upfront estimate and the refund of the difference failed. The reconciliation is left in `RECONCILIATION_REFUND_FAILED`.
- `refund_dtf_reconciliation_charge`: the retailer returned or canceled items after paying a DTF reconciliation charge, and the refund of their share of that charge failed. The reconciliation state does not change.

The refund failure log line carries the refund, payment and brand order tokens.

- [Refund logs](${local.dtf_settlement_logs_url.refund_failed})
- [Manual payback logs](${local.dtf_settlement_logs_url.manual_follow_up})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No failed `{{reason.name}}` DTF reconciliation refunds in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_refund_failed.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_reconciliation.refund{env:production,result:failed} by {reason}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_settlement_tags
}

module "dtf_reconciliation_refund_failed" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: retailer refund failed ({{reason.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-refund-failed-{{reason.name}}"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
A streamlined DTF reconciliation refund with reason {{reason.name}} failed on the processor. Nothing in the system re-queues a failed DTF reconciliation refund, so the retailer has to be paid back by hand.

Open the DTF reconciliation refund logs on backend-worker for the refund, payment and brand order tokens, refund the retailer by hand, and move the reconciliation out of RECONCILIATION_REFUND_FAILED if it is the refund of the reconciliation itself.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "dtf_reconciliation_charge_refund_not_queued" {
  name = "DTF reconciliation: share of charge could not be refunded ({{result.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A retailer was refunded order items on a brand order whose DTF reconciliation charged them the shortfall on a separate payment, but the matching share of that charge could not be given back: `{{result.name}}`.** The retailer keeps paying duties on goods they no longer have until someone refunds the share by hand.

- `retained_estimate_missing`: the reconciliation was recorded without the retained estimate the charge was computed on, so the share cannot be prorated.
- `charge_payment_not_found`: the reconciliation says the charge was collected but no DTF reconciliation payment exists for the brand order.

The log line carries the brand order and reconciliation details.

- [Manual payback logs](${local.dtf_settlement_logs_url.manual_follow_up})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No `{{result.name}}` DTF reconciliation charge refunds in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_charge_refund_not_queued.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_reconciliation.charge_refund{env:production AND result IN (retained_estimate_missing, charge_payment_not_found)} by {result}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_settlement_tags
}

module "dtf_reconciliation_charge_refund_not_queued" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: share of charge could not be refunded ({{result.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-charge-refund-not-queued-{{result.name}}"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
A retailer was refunded order items on a brand order whose DTF reconciliation charged them the shortfall on a separate payment, but the matching share of that charge could not be queued for refund: {{result.name}}. The retailer keeps paying duties on goods they no longer have.

Open the "paid back by hand" logs on backend-worker for the brand order token, compute the share of the DTF reconciliation charge owed back for the refunded items, and refund it by hand.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}
