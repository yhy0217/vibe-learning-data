# Datadog metric tag configurations: distribution metrics with percentiles enabled.
#
# Split logic
# -----------
# This file contains every metric that has `include_percentiles = true`.
# All other metrics (custom tag rules only, no percentiles) live in tag_rules.tf.
# Shared tag list locals (when needed) are defined in locals.tf.
#
# Tiebreaker: a metric that has BOTH percentiles enabled AND a custom tag rule
# (inclusion/exclusion allowlist) is placed here, in percentiles.tf. The custom
# tag configuration is preserved inline; percentiles is considered the primary
# reason the metric requires a terraform entry.

import {
  to = datadog_metric_tag_configuration.faire_email_time_to_deliver
  id = "faire.email.time_to_deliver"
}

resource "datadog_metric_tag_configuration" "faire_email_time_to_deliver" {
  metric_name       = "faire.email.time_to_deliver"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_direct_send_time_hours_delay_on_campaigns
  id = "faire_direct.send_time.hours_delay_on_campaigns"
}

resource "datadog_metric_tag_configuration" "faire_direct_send_time_hours_delay_on_campaigns" {
  metric_name       = "faire_direct.send_time.hours_delay_on_campaigns"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_crm_email_quality_v2_target_pass_rate
  id = "faire.crm.email_quality_v2.target_pass_rate"
}

resource "datadog_metric_tag_configuration" "faire_crm_email_quality_v2_target_pass_rate" {
  metric_name       = "faire.crm.email_quality_v2.target_pass_rate"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_crm_email_quality_v2_quality_percentile
  id = "faire.crm.email_quality_v2.quality_percentile"
}

resource "datadog_metric_tag_configuration" "faire_crm_email_quality_v2_quality_percentile" {
  metric_name       = "faire.crm.email_quality_v2.quality_percentile"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}
