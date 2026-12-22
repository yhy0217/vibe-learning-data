# Streamlined DTF carrier invoice ingestion (DtfInvoiceIngestionTask on shipping-worker).
#
# A file kept in a feed's S3 prefix is re-read every hour, so its row and charge counts repeat until it is moved to
# processed/ or failed/. Monitors therefore fire on any-above-zero or on a ratio, never on a count, and do not
# re-notify while a stuck file holds them in alert.
#
# The two rates alert through composites that also require a minimum daily volume, so a sparse feed cannot reach
# 100% on one or two charges. Row rates leave out the skipped_* outcomes, which are rows that are not shipment charges.
#
# Each feed runs in the mode DTF_CARRIER_INVOICE_FEED_MODES gives it: SKIPPED, PARSE_ONLY or ENABLED. Parsing monitors
# cover PARSE_ONLY and ENABLED feeds; shipment resolution, cost writes and file moves only happen while ENABLED.
#
# Charge breakdown monitors only see feeds whose DTF_CARRIER_INVOICE_CHARGE_BREAKDOWN_MODES value is PARSE or STORE.

locals {
  dtf_ingestion_dashboard_url = "https://faire.datadoghq.com/dashboard/29v-fi4-ju2"

  dtf_ingestion_log_warnings = {
    rejected_row         = "Rejected DTF carrier invoice row"
    unresolved_charge    = "DTF carrier invoice charge did not resolve to a shipment"
    unrecognized_layout  = "DTF carrier invoice has an unrecognized CSV layout"
    ingest_failed        = "Failed to ingest DTF carrier invoice"
    persist_failed       = "Failed to persist DTF carrier invoice charges"
    moved_to_failed      = "Moved DTF carrier invoice to failed/ with unresolved charges"
    mode_missing         = "DTF carrier invoice feed is missing from DTF_CARRIER_INVOICE_FEED_MODES, so it is skipped"
    mode_unrecognized    = "DTF carrier invoice feed has an unrecognized mode in DTF_CARRIER_INVOICE_FEED_MODES, so it is skipped"
    mode_shared_source   = "DTF carrier invoice feed is ENABLED alongside another feed of its invoice format, so it is skipped"
    incomplete_breakdown = "DTF carrier invoice charge breakdown is incomplete"
  }

  dtf_ingestion_logs_url = {
    for key, warning in local.dtf_ingestion_log_warnings :
    key => "https://faire.datadoghq.com/logs?query=${urlencode("service:shipping-worker env:production \"${warning}\"")}&storage=flex_tier&from_ts={{eval \"last_triggered_at_epoch-24*60*60*1000\"}}&to_ts={{last_triggered_at_epoch}}&live=false"
  }

  dtf_ingestion_slack = "@slack-pod-shipping-alerts"

  dtf_ingestion_tags = concat(local.tags, ["feature:dtf-invoice-ingestion"])
}

resource "datadog_monitor" "dtf_invoice_feed_list_failed" {
  name = "DTF invoice ingestion: S3 listing failing for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**The DTF invoice ingestion task could not list the S3 prefix for feed `{{feed.name}}` at least twice in 3 hours.** No invoices for this feed are being read.

Check the S3 bucket and prefix configured for the feed, and the shipping-worker IAM permissions on it.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Ingestion failure logs](${local.dtf_ingestion_logs_url.ingest_failed})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** S3 listing for DTF invoice feed `{{feed.name}}` is succeeding again.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_3h):default_zero(sum:faire.shipping.dtf_invoice_feed.run{env:production,outcome:list_failed} by {feed}.as_count()) >= 2"

  monitor_thresholds {
    critical = 2
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false
  timeout_h           = 3

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_persist_failed" {
  name = "DTF invoice ingestion: cost writes failing for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Writing DTF costs to CockroachDB failed for feed `{{feed.name}}`.** The affected files stay in the feed prefix and are retried every hour, but no costs from them are stored until the writes succeed.

Open the persist failure logs, group by error, and check CockroachDB health for shipping-worker.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Persist failure logs](${local.dtf_ingestion_logs_url.persist_failed})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** DTF cost writes for feed `{{feed.name}}` are no longer failing.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_object.processed{env:production,outcome:persist_failed} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_moved_to_failed" {
  name = "DTF invoice ingestion: invoice file given up on for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A DTF invoice file for feed `{{feed.name}}` was moved to `failed/` with unresolved charges.** Its charges did not resolve to a shipment within `DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS`, so those costs are not recorded.

The log line names the S3 key and counts the unresolved charges by reason. Fix the cause, then move the file from `failed/` back into the feed prefix to retry it.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Moved-to-failed logs](${local.dtf_ingestion_logs_url.moved_to_failed})
- [Unresolved charge logs](${local.dtf_ingestion_logs_url.unresolved_charge})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No DTF invoice files for feed `{{feed.name}}` were moved to `failed/` in the last hour. Any file already in `failed/` still needs to be retried by hand.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_object.listed{env:production,outcome:moved_to_failed} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_unresolved_charge_rate_value" {
  name = "DTF invoice ingestion: unresolved charge rate value for {{feed.name}}"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF invoice ingestion: elevated unresolved charge rate for {{feed.name}}", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.shipping.dtf_invoice_charge.unresolved_shipment{env:production} by {feed}.as_count()) / sum:faire.shipping.dtf_invoice_charge.processed{env:production,outcome:accepted} by {feed}.as_count() * 100 > 5"

  monitor_thresholds {
    critical = 5
    warning  = 2
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_accepted_charge_volume" {
  name = "DTF invoice ingestion: accepted charge volume for {{feed.name}}"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF invoice ingestion: elevated unresolved charge rate for {{feed.name}}", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.shipping.dtf_invoice_charge.processed{env:production,outcome:accepted} by {feed}.as_count()) >= 20"

  monitor_thresholds {
    critical = 20
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_unresolved_charge_rate" {
  name = "DTF invoice ingestion: elevated unresolved charge rate for {{feed.name}}"
  type = "composite"

  message = <<EOF
{{^is_recovery}}
**The share of accepted DTF invoice charges for feed `{{feed.name}}` that did not resolve to a Ship With Faire shipment in the last day is above the {{#is_warning}}warning (2%){{/is_warning}}{{#is_alert}}critical (5%){{/is_alert}} threshold.** Unresolved charges are not stored; their files are retried hourly and moved to `failed/` once the retry window passes. Fires only when the feed had at least 20 accepted charge reads in the day.

A file with unresolved charges is re-read every hour, so this rate reads higher than the true share of charges. A sustained rise across many files usually means tracking-code matching is broken rather than a few bad invoices.

Break the unresolved charges down by `reason` on the dashboard, then open the logs for example tracking codes.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Unresolved charge logs](${local.dtf_ingestion_logs_url.unresolved_charge})

${local.dtf_ingestion_slack}
{{/is_recovery}}

{{#is_recovery}}
**Recovered:** The unresolved DTF invoice charge rate for feed `{{feed.name}}` is back below the threshold, or the feed's daily volume dropped below the minimum.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "${datadog_monitor.dtf_invoice_unresolved_charge_rate_value.id} && ${datadog_monitor.dtf_invoice_accepted_charge_volume.id}"

  notify_no_data = false
  priority       = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_unresolved_config_gap" {
  name = "DTF invoice ingestion: {{reason.name}} charges for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DTF invoice charges for feed `{{feed.name}}` matched a shipment but were rejected with reason `{{reason.name}}`.** These charges are not stored.

- `matched_unexpected_carrier`: the only matches belong to another carrier. A provider value is likely missing from the feed's `matchableProviders`.
- `matched_non_swf`: the carrier is billing for labels not bought through Ship With Faire, such as third-party billing.

Each log line carries the S3 key, carrier invoice ID and tracking code of the charge.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Unresolved charge logs](${local.dtf_ingestion_logs_url.unresolved_charge})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No `{{reason.name}}` charges for DTF invoice feed `{{feed.name}}` in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_charge.unresolved_shipment{env:production AND reason IN (matched_unexpected_carrier, matched_non_swf)} by {feed,reason}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_unrecognized_layout" {
  name = "DTF invoice ingestion: unrecognized CSV layout for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A DTF invoice file for feed `{{feed.name}}` has a CSV header the parser does not recognize.** The carrier has likely changed its invoice format. The file stays in the feed prefix and none of its charges are read.

The log line names the S3 key and the columns that did not match. UPS files have no header row, so this monitor does not cover UPS.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Unrecognized layout logs](${local.dtf_ingestion_logs_url.unrecognized_layout})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No unrecognized DTF invoice layouts for feed `{{feed.name}}` in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_object.processed{env:production,outcome:unrecognized_layout} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_unreadable_file" {
  name = "DTF invoice ingestion: {{outcome.name}} for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**A DTF invoice file for feed `{{feed.name}}` could not be read (`{{outcome.name}}`).** The file stays in the feed prefix and is retried every hour.

`fetch_failed` points to S3 access or a missing object. `parse_failed` points to a malformed CSV. The log line names the S3 key.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Ingestion failure logs](${local.dtf_ingestion_logs_url.ingest_failed})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No `{{outcome.name}}` DTF invoice files for feed `{{feed.name}}` in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_object.processed{env:production AND outcome IN (fetch_failed, parse_failed)} by {feed,outcome}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_row_rejection_rate_value" {
  name = "DTF invoice ingestion: row rejection rate value for {{feed.name}}"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF invoice ingestion: elevated row rejection rate for {{feed.name}}", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.shipping.dtf_invoice_row.processed{env:production AND outcome IN (rejected, unattributable)} by {feed}.as_count()) / sum:faire.shipping.dtf_invoice_row.processed{env:production AND outcome IN (rejected, unattributable, parsed)} by {feed}.as_count() * 100 > 5"

  monitor_thresholds {
    critical = 5
    warning  = 2
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_row_volume" {
  name = "DTF invoice ingestion: row volume for {{feed.name}}"
  type = "query alert"

  message = <<EOF
Input to the composite monitor "DTF invoice ingestion: elevated row rejection rate for {{feed.name}}", which sends the notification.

${local.disclaimer}
EOF

  query = "sum(last_1d):default_zero(sum:faire.shipping.dtf_invoice_row.processed{env:production AND outcome IN (rejected, unattributable, parsed)} by {feed}.as_count()) >= 50"

  monitor_thresholds {
    critical = 50
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_row_rejection_rate" {
  name = "DTF invoice ingestion: elevated row rejection rate for {{feed.name}}"
  type = "composite"

  message = <<EOF
{{^is_recovery}}
**The share of DTF invoice rows for feed `{{feed.name}}` rejected in the last day is above the {{#is_warning}}warning (2%){{/is_warning}}{{#is_alert}}critical (5%){{/is_alert}} threshold.** A file with rejected rows stays in the feed prefix, so its other charges are not processed either. Fires only when the feed had at least 50 row reads in the day.

Break the rejections down by `reason` (`dtf_invoice_row.rejection_reason`) on the dashboard. A jump in one reason usually means the carrier changed a column's format.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Rejected row logs](${local.dtf_ingestion_logs_url.rejected_row})

${local.dtf_ingestion_slack}
{{/is_recovery}}

{{#is_recovery}}
**Recovered:** The DTF invoice row rejection rate for feed `{{feed.name}}` is back below the threshold, or the feed's daily volume dropped below the minimum.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "${datadog_monitor.dtf_invoice_row_rejection_rate_value.id} && ${datadog_monitor.dtf_invoice_row_volume.id}"

  notify_no_data = false
  priority       = 3

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_unattributable_rows" {
  name = "DTF invoice ingestion: untraceable rows for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DTF invoice rows for feed `{{feed.name}}` were rejected with no invoice ID or tracking code.** These rows cannot be tied to a charge, so there is nothing to chase until the file is corrected.

The rejected row log lines with a blank tracking code give the S3 key, row number and rejection reasons. Check whether the carrier dropped or renamed the identifier columns.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Rejected row logs](${local.dtf_ingestion_logs_url.rejected_row})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No untraceable DTF invoice rows for feed `{{feed.name}}` in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_row.processed{env:production,outcome:unattributable} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_feed_not_running" {
  name = "DTF invoice ingestion: not running for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**The DTF invoice ingestion task has not completed a run for feed `{{feed.name}}` in 3 hours.** The task runs hourly, so at least two runs in a row were missed. A run counts as completed when it reports `outcome:ok`, or `outcome:skipped_disabled` for a feed set to `SKIPPED`.

Check that shipping-worker is up and that `DtfInvoiceIngestionTask` is scheduled, then break `faire.shipping.dtf_invoice_feed.run` for the feed down by `outcome` on the dashboard. `skipped_locked` means an earlier run still holds the feed lock. `failed` means the run threw or could not read `DTF_CARRIER_INVOICE_FEED_MODES`. If the S3 listing monitor is also alerting, start there.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Ingestion failure logs](${local.dtf_ingestion_logs_url.ingest_failed})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_no_data}}
**No DTF invoice ingestion runs have reported at all for 3 hours.** The task is likely not scheduled, or shipping-worker is down.

- [Dashboard](${local.dtf_ingestion_dashboard_url})

${local.dtf_ingestion_slack}
{{/is_no_data}}

{{#is_recovery}}
**Recovered:** DTF invoice ingestion for feed `{{feed.name}}` is completing runs again.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_3h):default_zero(sum:faire.shipping.dtf_invoice_feed.run{env:production AND outcome IN (ok, skipped_disabled)} by {feed}.as_count()) < 1"

  monitor_thresholds {
    critical = 1
  }

  notify_no_data      = true
  no_data_timeframe   = 180
  priority            = 2
  require_full_window = false

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_feed_stopped_delivering" {
  name = "DTF invoice ingestion: feed stopped delivering for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**Feed `{{feed.name}}` completed at least 168 `ENABLED` runs in the last 8 days, and no DTF invoice file left its prefix in that time.** Carriers send at least weekly, so the carrier may have stopped delivering invoices to S3.

This counts only files moved to `processed/` or `failed/`. A new file that stays in the prefix because of rejected rows or discarded charges never reaches either, so check the parsing monitors and the dashboard's retained reasons before contacting the carrier. Feeds set to `PARSE_ONLY` or `SKIPPED` move no files and are not covered.

- [Dashboard](${local.dtf_ingestion_dashboard_url})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** Feed `{{feed.name}}` is delivering DTF invoice files again, or is no longer `ENABLED`.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  # Each moved file subtracts 1000, so the value reaches 168 only when the feed moved nothing.
  query = "sum(last_8d):sum:faire.shipping.dtf_invoice_feed.run{env:production,mode:enabled,outcome:ok} by {feed}.as_count() - 1000 * default_zero(sum:faire.shipping.dtf_invoice_object.listed{env:production AND outcome IN (processed, moved_to_failed)} by {feed}.as_count()) >= 168"

  monitor_thresholds {
    critical = 168
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_feed_mode_unknown" {
  name = "DTF invoice ingestion: {{feed.name}} skipped for an invalid mode"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DTF invoice feed `{{feed.name}}` was skipped because `DTF_CARRIER_INVOICE_FEED_MODES` gives it no valid mode.** None of its invoices are read until it has one.

One of three things is wrong:

- The feed is missing from the setting. An override replaces the whole map, so it must list every feed.
- Its value is not `SKIPPED`, `PARSE_ONLY` or `ENABLED`.
- It is `ENABLED` alongside another feed that delivers the same invoices, such as both DHL feeds. At most one feed per invoice format may be `ENABLED`, so set the other to `PARSE_ONLY` or `SKIPPED`.

Set the feed to the mode it should run in. To skip it on purpose, set it to `SKIPPED`, which does not alert.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Missing feed logs](${local.dtf_ingestion_logs_url.mode_missing})
- [Unrecognized mode logs](${local.dtf_ingestion_logs_url.mode_unrecognized})
- [Shared invoice format logs](${local.dtf_ingestion_logs_url.mode_shared_source})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** DTF invoice feed `{{feed.name}}` has a valid mode again.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_feed.run{env:production,outcome:skipped_disabled,mode:dtf_invoice_feed_mode_unknown} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 2
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_charge_breakdown_mismatch" {
  name = "DTF invoice ingestion: charge breakdowns don't add up for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DTF invoice charges for feed `{{feed.name}}` have duty, tax and fee lines that don't add up to the billed net charge.** The parser has likely misread the carrier's charge lines, or the carrier changed its format. Those charges get no duty, tax and fee breakdown; the charges themselves are still ingested.

Each warning names the S3 key, carrier invoice ID, tracking code and gap, and lists every row's charge lines. Look for outcome `LINE_ITEMS_MISMATCH`.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Incomplete breakdown logs](${local.dtf_ingestion_logs_url.incomplete_breakdown})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No DTF invoice charges for feed `{{feed.name}}` with breakdowns that don't add up in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_charge.breakdown{env:production,outcome:line_items_mismatch} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_charge_breakdown_unclassified" {
  name = "DTF invoice ingestion: unclassified charge codes for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DTF invoice charges for feed `{{feed.name}}` include a charge code that isn't in the carrier's duty, tax and fee mapping.** Those charges get no duty, tax and fee breakdown; the charges themselves are still ingested.

Each warning lists every row's charge lines; the unmapped code shows as `UNKNOWN`. Add it to the mapping in the carrier's `*InvoiceCsvRowParser` in `shipping/shipping-dtf-invoices`, once the carrier confirms whether it is a duty, tax or fee.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Incomplete breakdown logs](${local.dtf_ingestion_logs_url.incomplete_breakdown})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No DTF invoice charges for feed `{{feed.name}}` with unclassified charge codes in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_charge.breakdown{env:production,outcome:unclassified} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}

resource "datadog_monitor" "dtf_invoice_charge_breakdown_malformed_component" {
  name = "DTF invoice ingestion: unreadable charge component amounts for {{feed.name}}"
  type = "query alert"

  message = <<EOF
{{#is_alert}}
**DTF invoice charges for feed `{{feed.name}}` include a charge component whose amount is blank or isn't a valid amount.** The carrier may have changed how it writes charge amounts. Those charges get no duty, tax and fee breakdown; the charges themselves are still ingested.

Each warning's `malformedChargeComponents` names every unreadable charge component by row and column; look for outcome `MALFORMED_COMPONENT`. If the carrier changed its format, update the amount grammar in the carrier's `*InvoiceCsvRowParser` in `shipping/shipping-dtf-invoices`.

- [Dashboard](${local.dtf_ingestion_dashboard_url})
- [Incomplete breakdown logs](${local.dtf_ingestion_logs_url.incomplete_breakdown})

${local.dtf_ingestion_slack}
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No DTF invoice charges for feed `{{feed.name}}` with unreadable charge component amounts in the last hour.

${local.dtf_ingestion_slack}
{{/is_recovery}}

${local.disclaimer}
EOF

  query = "sum(last_1h):default_zero(sum:faire.shipping.dtf_invoice_charge.breakdown{env:production,outcome:malformed_component} by {feed}.as_count()) > 0"

  monitor_thresholds {
    critical = 0
  }

  notify_no_data      = false
  priority            = 3
  require_full_window = false
  timeout_h           = 2

  tags = local.dtf_ingestion_tags
}
