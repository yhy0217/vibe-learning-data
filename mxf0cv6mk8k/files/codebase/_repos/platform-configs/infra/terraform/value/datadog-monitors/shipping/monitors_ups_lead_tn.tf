# UPS LeadTN multi-parcel SFTP pipeline monitors.
#
# Pipeline overview (shipping-worker + backend-worker):
#   1. Queue tracking codes (prepare-ups-lead-tracking-num-request)
#   2. Upload input CSV to UPS SFTP (ups-upload-lead-tracking-num-sftp-csv)
#   3. Fetch & process output CSV from UPS SFTP (ups-fetch-lead-tracking-num-sftp-csv)
#   4. Link sibling parcels via UpsLeadTnMultiParcelEvent (backend-worker)
#   5. Cost finalization (AdvanceShippedWaitingOnCarrierDataBrandOrderToShippedJob)

locals {
  ups_lead_tn_runbooks = {
    tracking_code_expired    = "https://app.notion.com/p/3aa2efb5c25a81149f48cf657c8d3123"
    output_ingestion_stalled = "https://app.notion.com/p/3b32efb5c25a8123bfbae23f27aa7849"
    job_error_rate           = "https://app.notion.com/p/3aa2efb5c25a81109385f2f7e6648692"
    output_processing_failed = "https://app.notion.com/p/3aa2efb5c25a818290a8c9dca7593e81"
    event_consumer_failed    = "https://app.notion.com/p/3aa2efb5c25a8107b02bc0fb9b215515"
  }
}

# ---------------------------------------------------------------------------
# UPS never returned sibling data before the 3-day retry window expired.
# Metric: faire.shipping.ups_lead_tn_input_tracking_code_expired
# ---------------------------------------------------------------------------
# Datadog monitor id: 308900405
resource "datadog_monitor" "ups_lead_tn_tracking_code_expired" {
  name = "UPS LeadTN tracking codes expired without UPS response"
  type = "query alert"

  message = <<EOF
**Description:** Fires when more than 30 UPS LeadTN input tracking codes expire in 1 hour without receiving sibling-parcel data from UPS within the 3-day retry window.

**Runbook:** ${local.ups_lead_tn_runbooks.tracking_code_expired}

${module.ups_lead_tn_tracking_code_expired.message}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.ups_lead_tn_input_tracking_code_expired{env:production}.as_count()) > 30"

  monitor_thresholds {
    critical = 30
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.tags
}

module "ups_lead_tn_tracking_code_expired" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "[NORMAL] UPS LeadTN tracking codes expired without UPS response (>30/hr)"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-ups-lead-tn-tracking-code-expired"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
More than 30 UPS LeadTN input tracking codes expired in the last hour without receiving sibling-parcel data from UPS. Affected orders may finalize shipping cost without discovering all UPS multi-parcel siblings.

Check recent output fetch job runs and UPS SFTP output files. Relevant settings: `UPS_SFTP_LEAD_TN_OUTPUT_MODE_260427`, `UPS_LEAD_TN_SFTP_INPUT_UPLOAD_DELAY_HOURS`.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

# ---------------------------------------------------------------------------
# No UPS output CSV rows parsed in 12 hours.
# Metric: faire.shipping.ups_lead_tn_output_csv_row_processed
#
# Job-execution count (faire.message.handler.hits) is not a usable stall signal:
# the hourly cron keeps succeeding even when nothing is being parsed, so it never
# drops to zero and cannot detect a stall at all.
#
# Window sizing (30 days of gaps between parses): UPS delivers nothing overnight
# on quiet days, and the five longest gaps were all Sunday night into Monday
# morning UTC — 9.0h, 6.0h, 6.0h, 5.0h, 5.0h — with everything else at or under
# 5h. A 6h window would alert on those ordinary weekend lulls; the rolling 6h
# count hit zero 3 times in 60 days with no accompanying failure. 12h clears the
# worst normal gap by 3h and has never hit zero in 90 days (low-water mark: 8
# rows). Detection stays well inside the 3-day input retry window.
# ---------------------------------------------------------------------------
# Datadog monitor id: 308900695
resource "datadog_monitor" "ups_lead_tn_output_ingestion_stalled" {
  name = "UPS LeadTN output CSV ingestion stalled"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Description:** Fires when no UPS LeadTN output CSV rows have been parsed in 12 hours, indicating output ingestion is stalled. Sibling-parcel data from UPS is not being ingested, so affected orders may finalize shipping cost without discovering all multi-parcel siblings.

**Runbook:** ${local.ups_lead_tn_runbooks.output_ingestion_stalled}

The hourly fetch job keeps succeeding even when nothing is being parsed, so a green job is not evidence that ingestion is healthy. Start with the runbook: rule out a normal overnight lull, then check `UPS_SFTP_LEAD_TN_OUTPUT_MODE_260427` and whether the upload side is still delivering input to UPS.

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** UPS LeadTN output CSV rows are being parsed again.

Check `faire.shipping.ups_lead_tn_input_tracking_code_expired` for codes that expired during the stall — those siblings are permanently missed.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_12h):default_zero(sum:faire.shipping.ups_lead_tn_output_csv_row_processed{env:production}.as_count()) < 1"

  monitor_thresholds {
    critical = 1
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.tags
}

# ---------------------------------------------------------------------------
# Elevated job error rate on LeadTN shipping-worker queues.
# ---------------------------------------------------------------------------
# Datadog monitor id: 308900442
resource "datadog_monitor" "ups_lead_tn_job_error_rate" {
  name = "UPS LeadTN job error rate elevated ({{resource_name.name}})"
  type = "query alert"

  message = <<EOF
**Description:** Fires when a UPS LeadTN job queue error rate exceeds 5% (prepare on backend-worker; upload/fetch on shipping-worker).

**Runbook:** ${local.ups_lead_tn_runbooks.job_error_rate}

${module.ups_lead_tn_job_error_rate.message}

${local.disclaimer}
EOF

  # prepare-ups-lead-tracking-num-request runs on backend-worker; upload/fetch on shipping-worker.
  # Uses faire.message.handler.hits{error:true} — faire.message.handler.errors is not emitted.
  query = "avg(last_10m):default_zero(sum:faire.message.handler.hits{env:production AND error:true AND NOT error_type:transient AND resource_name IN (prepare-ups-lead-tracking-num-request,ups-upload-lead-tracking-num-sftp-csv,ups-fetch-lead-tracking-num-sftp-csv)} by {resource_name,service}.as_rate()) / default_zero(sum:faire.message.handler.hits{env:production AND resource_name IN (prepare-ups-lead-tracking-num-request,ups-upload-lead-tracking-num-sftp-csv,ups-fetch-lead-tracking-num-sftp-csv)} by {resource_name,service}.as_rate()) * clamp_max(default_zero(cutoff_min(moving_rollup(sum:faire.message.handler.hits{env:production AND resource_name IN (prepare-ups-lead-tracking-num-request,ups-upload-lead-tracking-num-sftp-csv,ups-fetch-lead-tracking-num-sftp-csv)} by {resource_name,service}.as_rate(), 3600, 'sum'), 10)), 1) > 0.05"

  monitor_thresholds {
    critical = 0.05
  }

  notify_no_data      = false
  new_group_delay     = 60
  priority            = 2
  require_full_window = false

  tags = local.tags
}

module "ups_lead_tn_job_error_rate" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "[NORMAL] UPS LeadTN job error rate elevated ({{resource_name.name}})"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-ups-lead-tn-job-error-rate-{{resource_name.name}}"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
Elevated error rate for a UPS LeadTN job queue. While errors persist, tracking codes may not be uploaded to or fetched from UPS SFTP, blocking multi-parcel sibling discovery.

Check error logs: https://faire.datadoghq.com/logs?query=env%3Aproduction%20%40queue%3A{{resource_name.name}}%20status%3Aerror

Check the SQS dashboard: https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?tpl_var_service={{service.name}}*&tpl_var_name={{resource_name.name}}&tpl_var_environment=production

* Service: {{service.name}}
* Queue: {{resource_name.name}}
* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

# ---------------------------------------------------------------------------
# Output CSV family processing failures (per-family errors during fetch job).
#
# Calibration (6 days, 184 failures): a steady ~1 failure per hourly run is the
# normal background rate ("error executing work"), so "> 0 in 15m" fired 34 times
# — about 6 pages a day, nearly all single self-retrying failures. Real incidents
# are bursts an order of magnitude larger (87/hr and 30/hr on 2026-08-04, 8-10/hr
# on 2026-08-05). "> 5 in 1h" clears the background rate, still catches all three
# bursts, and drops to under 1 alert a day.
#
# Catches processing-failure bursts before retries are exhausted.
# ---------------------------------------------------------------------------
# Datadog monitor id: 308900438
module "ups_lead_tn_output_processing_failed" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title                     = "[NORMAL] UPS LeadTN output family processing failed (>5/hr)"
  pod                       = module.common_local_vars.tags.pod
  product_area              = module.common_local_vars.tags.product_area
  idempotence_key           = "shipping-ups-lead-tn-output-processing-failed"
  priority                  = "P2"
  labels                    = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title = true

  jira_description_wiki_markup = <<EOF
The UPS LeadTN output fetch job failed to process more than 5 sibling-parcel families in an hour. While this persists, UPS multi-parcel siblings may go undiscovered, which can lead to incomplete or incorrect finalized shipping costs.

A steady rate of roughly one failure per hourly run is normal background noise and is not what this alert fires on. Investigate the burst.

Check shipping-worker error logs for the affected tracking codes and group by error message to identify the root cause:
https://faire.datadoghq.com/logs?query=env%3Aproduction%20service%3Ashipping-worker%20status%3Aerror%20%22Failed%20to%20process%20LeadTN%20family%22

Common causes:
* "EntityManagerFactory is closed" — families interrupted by a pod shutdown during a deploy. These are retried automatically; confirm the burst stops after the deploy completes.
* "SQL query timeout" — database pressure during the fetch job.
* "error executing work" — the generic wrapper; open a log to see the underlying cause.

Relevant settings (in case the pipeline needs to be paused): `UPS_SFTP_LEAD_TN_OUTPUT_MODE_260427`.

* Pillar: ${module.common_local_vars.tags.pillar}
* Pod: ${module.common_local_vars.tags.pod}
* Product Area: ${module.common_local_vars.tags.product_area}
EOF
}

resource "datadog_monitor" "ups_lead_tn_output_processing_failed" {
  name = "UPS LeadTN output family processing failed"
  type = "log alert"

  message = <<EOF
**Description:** Fires when the UPS LeadTN output fetch job fails to process more than 5 sibling-parcel families in an hour. Isolated failures are expected and retry on their own; this fires on a sustained burst.

**Runbook:** ${local.ups_lead_tn_runbooks.output_processing_failed}

${module.ups_lead_tn_output_processing_failed.message}

${local.disclaimer}
EOF

  query = <<EOF
logs("env:production service:shipping-worker status:error \"Failed to process LeadTN family\"").index("*").rollup("count").last("1h") > 5
EOF

  monitor_thresholds {
    critical = 5
  }

  enable_logs_sample     = true
  groupby_simple_monitor = false
  on_missing_data        = "default"
  priority               = 2
  require_full_window    = false

  tags = local.tags
}

# ---------------------------------------------------------------------------
# Multi-parcel event consumer failures (backend-worker).
# ---------------------------------------------------------------------------
# Datadog monitor id: 308900445
resource "datadog_monitor" "ups_lead_tn_multi_parcel_event_consumer_failed" {
  name = "UPS LeadTN multi-parcel event consumer failed"
  type = "log alert"

  message = <<EOF
{{#is_alert}}
**Description:** Fires when the UpsLeadTnMultiParcelEvent consumer fails to link discovered sibling parcels to a brand order.

**Runbook:** ${local.ups_lead_tn_runbooks.event_consumer_failed}

Check backend-worker error logs for the affected event payload.

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** UpsLeadTnMultiParcelEvent consumer failures are no longer present.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  query = <<EOF
logs("env:production service:backend-worker status:error \"Failed to handle UpsLeadTnMultiParcelEvent\"").index("*").rollup("count").last("15m") > 0
EOF

  monitor_thresholds {
    critical = 0
  }

  groupby_simple_monitor = false
  on_missing_data        = "default"
  priority               = 2
  require_full_window    = false

  tags = local.tags
}
