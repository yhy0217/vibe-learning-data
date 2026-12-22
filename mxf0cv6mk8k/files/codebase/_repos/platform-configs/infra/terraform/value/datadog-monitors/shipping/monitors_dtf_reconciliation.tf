# Streamlined DTF reconciliation (backend-worker), downstream of the carrier invoice ingestion in
# monitors_dtf_invoice_ingestion.tf.
#
# Each stored carrier invoice cost is mirrored into the monolith and reconciled against the brand order's upfront
# DTF estimate by DtfReconciliationJobHandler, which charges or refunds the retailer the difference. Brand orders
# whose reconciliation window closes without an invoice have their estimate absorbed by
# AbsorbUninvoicedDtfEstimatesTask. The dtf-reconciliation queue is CRITICAL priority, so the platform dead-letter
# and oldest-message monitors already cover a stuck queue; these monitors cover money that was not reconciled, was
# left unsettled, or is being held.
#
# Monitors fire on any-above-zero over a day rather than on a count: the volume is a handful of brand orders a day
# and every one of them is real money. Rates use composites with a minimum volume, like the ingestion monitors.

locals {
  dtf_reconciliation_log_messages = {
    skipped     = "Skipping DTF reconciliation"
    aborted     = "Aborting DTF reconciliation"
    left_failed = "Leaving the DTF reconciliation"
    disabled    = "reconciliation charges are disabled"
  }

  dtf_reconciliation_logs_url = {
    for key, message in local.dtf_reconciliation_log_messages :
    key => "https://faire.datadoghq.com/logs?query=${urlencode("service:backend-worker env:production \"${message}\"")}&storage=flex_tier&from_ts={{eval \"last_triggered_at_epoch-24*60*60*1000\"}}&to_ts={{last_triggered_at_epoch}}&live=false"
  }

  dtf_reconciliation_job = "com.faire.orders.dtf.dtfreconciliationjobhandler"

  dtf_reconciliation_tags = concat(local.tags, ["feature:dtf-reconciliation"])
}

resource "datadog_monitor" "dtf_reconciliation_unexpected_skip" {
  name = "DTF reconciliation: carrier invoice could not be reconciled ({{reason.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A carrier DTF invoice reached the reconciliation job but could not be reconciled: `{{reason.name}}`.** The cost is stored in shipping and mirrored into the monolith, but no brand order was reconciled against it, so the retailer keeps paying the estimate.

- `shipment_not_found`, `shipment_has_no_brand_order`, `shipment_spans_multiple_brand_orders`: the shipment the cost resolved to does not map to exactly one brand order in the monolith.
- `invoice_not_found`: the job ran before the mirror row was visible, or the row was deleted.
- `invoice_net_charge_not_positive`: the carrier billed a zero or negative net charge for the shipment.
- `reconciled_against_different_invoice`: the carrier sent a second invoice for a shipment that was already reconciled against an earlier one; the second is not applied.

Each skip log line carries the invoice, shipment and brand order tokens.

- [Skip logs](${local.dtf_reconciliation_logs_url.skipped})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No `{{reason.name}}` DTF reconciliation skips in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_unexpected_skip.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_reconciliation.skip{env:production,is_expected:false} by {reason}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_reconciliation_tags
}

module "dtf_reconciliation_unexpected_skip" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: carrier invoice could not be reconciled ({{reason.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-unexpected-skip-{{reason.name}}"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
A carrier DTF invoice reached DtfReconciliationJobHandler but was skipped with reason {{reason.name}}, so no brand order was reconciled against it and the retailer keeps paying the upfront estimate.

Open the "Skipping DTF reconciliation" logs on backend-worker, find the invoice, shipment and brand order tokens, and either fix the mapping and republish DtfReconciliationJob for the invoice token or reconcile the brand order by hand from the admin.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "dtf_reconciliation_aborted" {
  name = "DTF reconciliation: job aborted"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DtfReconciliationJob aborted in the last day.** The job aborts when a brand order enrolled in upfront or streamlined DTF has no checkout estimate to reconcile against, which is a data bug on the brand order rather than a transient failure, so the job queue does not retry it.

The abort log line carries the invoice, shipment and brand order tokens.

- [Abort logs](${local.dtf_reconciliation_logs_url.aborted})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No DtfReconciliationJob aborts in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_aborted.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.message.handler.hits{env:production,service:backend-worker,job:${local.dtf_reconciliation_job},job_run.state:aborted}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_reconciliation_tags
}

module "dtf_reconciliation_aborted" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: job aborted"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-aborted"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
DtfReconciliationJob aborted: a brand order enrolled in upfront or streamlined DTF has no checkout estimate to reconcile the carrier invoice against. The job queue does not retry an abort.

Open the "Aborting DTF reconciliation" logs on backend-worker for the brand order token, work out why the brand order has no estimate, and republish DtfReconciliationJob for the invoice token once it is fixed.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "dtf_reconciliation_settlement_left_failed" {
  name = "DTF reconciliation: settlement needs manual follow-up ({{result.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A streamlined DTF reconciliation was recorded but its money will not move on its own: `{{result.name}}`.**

- `charge_left_failed`: the retailer owes the DTF shortfall but the charge kept failing until the retry window closed, or a later charge had already completed.
- `charge_failed_bankrupt`: the retailer owes the shortfall but is bankrupt, so the charge is not attempted or retried.
- `refund_failed`, `refund_left_failed`: the retailer is owed a refund but the payment that settled their invoice never completed, so there is nothing to refund against.

Each of these needs an accounting decision: write the amount off, or settle it by hand. The log line carries the brand order and reconciliation details.

- [Left failed logs](${local.dtf_reconciliation_logs_url.left_failed})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No `{{result.name}}` DTF reconciliation settlements in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_settlement_left_failed.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_reconciliation.outcome{env:production AND result IN (charge_left_failed, charge_failed_bankrupt, refund_failed, refund_left_failed)} by {result}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_reconciliation_tags
}

module "dtf_reconciliation_settlement_left_failed" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: settlement needs manual follow-up ({{result.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-settlement-left-failed-{{result.name}}"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
A streamlined DTF reconciliation ended as {{result.name}}: the retailer owes or is owed the difference between the upfront DTF estimate and the carrier invoice, and nothing in the system will move that money now.

Open the "Leaving the DTF reconciliation" and "Recorded DTF reconciliation" warnings on backend-worker for the brand order tokens and decide per order whether to settle by hand or write the amount off.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "dtf_reconciliation_settlement_disabled" {
  name = "DTF reconciliation: settlements held by a kill switch ({{result.name}})"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Streamlined DTF reconciliations are being recorded but their money is held by a per-retailer switch: `{{result.name}}`.** `charge_disabled` means `ENABLE_DTF_RECONCILIATION_CHARGES` is off for the retailer; `refund_disabled` means `ENABLE_DTF_RECONCILIATION_REFUNDS` is. The job retries daily, so this stays in alert while any reconciliation is held.

Leaving a switch off for long is a financial risk: once it is turned on, the next run collects or refunds every held reconciliation at once, and charges whose retry window closed meanwhile are left failed instead. Turn the switch on for the retailer, or decide that the money is written off.

- [Held settlement logs](${local.dtf_reconciliation_logs_url.disabled})
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No DTF reconciliation settlements held by `{{result.name}}` in the last day.
{{/is_recovery}}

${module.dtf_reconciliation_settlement_disabled.message}

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.duties.dtf_reconciliation.outcome{env:production AND result IN (charge_disabled, refund_disabled)} by {result}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_reconciliation_tags
}

module "dtf_reconciliation_settlement_disabled" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: settlements held by a kill switch ({{result.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-settlement-disabled-{{result.name}}"
  priority                  = "P3"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
Streamlined DTF reconciliations are recorded but held as {{result.name}} because ENABLE_DTF_RECONCILIATION_CHARGES or ENABLE_DTF_RECONCILIATION_REFUNDS is off for the retailer. The reconciliation job retries them daily.

Decide whether to enable the switch for the affected retailers (every held reconciliation then settles on the next daily retry) or to write the held amounts off before the charge retry windows close.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "dtf_reconciliation_costs_inserted" {
  name = "DTF reconciliation: carrier invoice costs inserted"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF reconciliation: invoices are not reaching the reconciliation job", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_2d):default_zero(sum:faire.shipping.dtf_invoice_cost.written{env:production,outcome:inserted}.as_count()) >= 1"

  monitor_thresholds {
    critical = 1
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_reconciliation_tags
}

resource "datadog_monitor" "dtf_reconciliation_job_not_running" {
  name = "DTF reconciliation: job runs"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF reconciliation: invoices are not reaching the reconciliation job", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_2d):default_zero(sum:faire.message.handler.hits{env:production,service:backend-worker,job:${local.dtf_reconciliation_job}}.as_count()) < 1"

  monitor_thresholds {
    critical = 1
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_reconciliation_tags
}

resource "datadog_monitor" "dtf_reconciliation_stalled" {
  name = "DTF reconciliation: invoices are not reaching the reconciliation job"
  type = "composite"

  message = <<EOF
{{^is_recovery}}
**Shipping stored new carrier DTF invoice costs in the last two days, but DtfReconciliationJob has not run once in the monolith.** Each stored cost publishes a DtfInvoiceTrackingCodeCostEvent that the monolith mirrors and turns into one reconciliation job, so the mirror consumer or the job publisher is broken, and retailers' DTF differences are not being settled.

Check, in order: the `dtf_invoice_tracking_code_cost_events` consumer lag and dead letters on backend-worker, the `dtf-reconciliation` SQS queue, and whether the mirror table `dtf_invoice_tracking_code_costs` in the monolith is receiving rows. The topic retains events for one day: if the consumer lagged past that, run the `ExposedPublishableEntityBackfill` for `DbDtfInvoiceTrackingCodeCost` from shipping to republish the gap.

- [Ingestion dashboard](${local.dtf_ingestion_dashboard_url})
{{/is_recovery}}

{{#is_recovery}}
**Recovered:** DtfReconciliationJob is running again, or no carrier DTF invoice costs were stored in the last two days.
{{/is_recovery}}

${module.dtf_reconciliation_stalled.message}

${local.disclaimer}
EOF

  query = "${datadog_monitor.dtf_reconciliation_costs_inserted.id} && ${datadog_monitor.dtf_reconciliation_job_not_running.id}"

  notify_no_data = false
  priority       = 2

  tags = local.dtf_reconciliation_tags
}

module "dtf_reconciliation_stalled" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "DTF reconciliation: invoices are not reaching the reconciliation job"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-dtf-reconciliation-stalled"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket", "dtf-reconciliation"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
Shipping stored new carrier DTF invoice costs in the last two days but DtfReconciliationJob did not run once on backend-worker, so the costs are not being reconciled against retailers' upfront DTF estimates.

Check the dtf_invoice_tracking_code_cost_events consumer and the dtf-reconciliation queue on backend-worker. If the consumer lagged past the topic's one-day retention, republish the gap with the ExposedPublishableEntityBackfill for DbDtfInvoiceTrackingCodeCost from the shipping service.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}
