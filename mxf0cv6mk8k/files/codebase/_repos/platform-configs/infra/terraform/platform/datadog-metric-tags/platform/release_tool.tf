# release-tool's own metrics: percentiles (distributions) and unit metadata.
#
# Grouped in their own file (rather than the bulk-imported percentiles.tf) since
# they all belong to one service. Units are set via datadog_metric_metadata, which
# datadog_metric_tag_configuration does not manage.
#
# Only time-based metrics get a unit. Count metrics (code unit COUNT) are plain
# tallies with no meaningful unit and are intentionally left blank:
#   faire.release_tool.deployment,
#   faire.release_tool.project_deployment_pause.auto_expired,
#   faire.release_tool.release_controller.{phase_transition,resource_change,
#     replica_set_intent,patch_status}

# --- Distribution metrics: percentiles enabled, measured in milliseconds ---
#
# The distribution type + percentiles come from datadog_metric_tag_configuration
# below.

import {
  to = datadog_metric_tag_configuration.faire_release_tool_deploy_change_lead_time
  id = "faire.release_tool.deploy.change_lead_time"
}

resource "datadog_metric_tag_configuration" "faire_release_tool_deploy_change_lead_time" {
  metric_name       = "faire.release_tool.deploy.change_lead_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

resource "datadog_metric_metadata" "faire_release_tool_deploy_change_lead_time" {
  metric      = "faire.release_tool.deploy.change_lead_time"
  type        = "distribution"
  unit        = "millisecond"
  description = "Milliseconds between a commit's GitHub author timestamp and the first successful deployment of that commit on a given (project, environment, rollout). Recorded once per first-time commit per rollout, restricted to commits that affect the project's service. One sample per commit; no commit tag, so Datadog aggregations (avg, p95, etc.) are computed across commits."
}

import {
  to = datadog_metric_tag_configuration.faire_release_tool_release_controller_loop_duration
  id = "faire.release_tool.release_controller.loop_duration"
}

resource "datadog_metric_tag_configuration" "faire_release_tool_release_controller_loop_duration" {
  metric_name       = "faire.release_tool.release_controller.loop_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

resource "datadog_metric_metadata" "faire_release_tool_release_controller_step_time" {
  metric = "faire.release_tool.release_controller.step_time"
  type   = "distribution"
  unit   = "millisecond"
}

# --- Gauge metrics measured in seconds ---

resource "datadog_metric_metadata" "faire_release_tool_deploy_in_flight_age_seconds" {
  metric = "faire.release_tool.deploy.in_flight_age_seconds"
  type   = "gauge"
  unit   = "second"
}

resource "datadog_metric_metadata" "faire_release_tool_project_deployment_pause_duration_seconds" {
  metric = "faire.release_tool.project_deployment_pause.duration_seconds"
  type   = "gauge"
  unit   = "second"
}
