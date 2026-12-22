# Datadog metric tag configurations: custom tag rules without percentiles.
#
# Split logic
# -----------
# This file contains every metric that has a custom tag configuration
# (inclusion allowlist or exclusion denylist) but does NOT have
# `include_percentiles = true`.
# Metrics with percentiles enabled live in percentiles.tf regardless of
# whether they also carry a custom tag rule (percentiles takes precedence).
# Shared tag list locals (when needed) are defined in locals.tf.

import {
  to = datadog_metric_tag_configuration.faire_email_compilation
  id = "faire.email.compilation"
}

resource "datadog_metric_tag_configuration" "faire_email_compilation" {
  metric_name       = "faire.email.compilation"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_direct_campaigns_created
  id = "faire_direct.campaigns_created"
}

resource "datadog_metric_tag_configuration" "faire_direct_campaigns_created" {
  metric_name       = "faire_direct.campaigns_created"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_dispatch_consumed
  id = "faire.comms_planner.create_outgoing_communication.dispatch_consumed"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_dispatch_consumed" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.dispatch_consumed"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.dispatch_type",
    "servicegroup",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_considered
  id = "faire.comms_planner.create_outgoing_communication.num_considered"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_considered" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_considered"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_discarded
  id = "faire.comms_planner.create_outgoing_communication.num_discarded"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_discarded" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_discarded"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_dispatches
  id = "faire.comms_planner.create_outgoing_communication.num_dispatches"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_dispatches" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_dispatches"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.communication_channels",
    "faire.comms-planner.create_outgoing_communication.dispatch_type",
    "faire.comms-planner.create_outgoing_communication.event_type",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_expired
  id = "faire.comms_planner.create_outgoing_communication.num_expired"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_expired" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_expired"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_received_requests
  id = "faire.comms_planner.create_outgoing_communication.num_received_requests"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_received_requests" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_received_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.event_type",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_reconsidered
  id = "faire.comms_planner.create_outgoing_communication.num_reconsidered"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_reconsidered" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_reconsidered"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_requests
  id = "faire.comms_planner.create_outgoing_communication.num_requests"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_requests" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.communication_channels",
    "faire.comms-planner.create_outgoing_communication.communication_type",
    "faire.comms-planner.create_outgoing_communication.event_type",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_rescheduled
  id = "faire.comms_planner.create_outgoing_communication.num_rescheduled"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_rescheduled" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_rescheduled"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_num_scheduled
  id = "faire.comms_planner.create_outgoing_communication.num_scheduled"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_num_scheduled" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.num_scheduled"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_scheduler_jobs_completed
  id = "faire.comms_planner.create_outgoing_communication.scheduler_jobs_completed"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_scheduler_jobs_completed" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.scheduler_jobs_completed"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_scheduler_jobs_published
  id = "faire.comms_planner.create_outgoing_communication.scheduler_jobs_published"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_scheduler_jobs_published" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.scheduler_jobs_published"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_comms_planner_create_outgoing_communication_scheduler_start_delay
  id = "faire.comms_planner.create_outgoing_communication.scheduler_start_delay"
}

resource "datadog_metric_tag_configuration" "faire_comms_planner_create_outgoing_communication_scheduler_start_delay" {
  metric_name       = "faire.comms_planner.create_outgoing_communication.scheduler_start_delay"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.comms-planner.create_outgoing_communication.scheduling_strategy",
    "faire.comms-planner.create_outgoing_communication.service_origin",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_email_compilation_failure
  id = "faire.email.compilationFailure"
}

resource "datadog_metric_tag_configuration" "faire_email_compilation_failure" {
  metric_name       = "faire.email.compilationFailure"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "faire.email.is_promotional",
    "faire.email.name",
    "faire.email.template",
    "faire.oncall",
    "faire.pillar",
    "faire.pod",
    "faire.product_area",
    "servicegroup",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_email_post_order_data_service_count
  id = "faire.email.post_order_data_service.count"
}

resource "datadog_metric_tag_configuration" "faire_email_post_order_data_service_count" {
  metric_name       = "faire.email.post_order_data_service.count"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "faire.email.post_order_recommendation_type",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_email_post_order_data_service_fail
  id = "faire.email.post_order_data_service.fail"
}

resource "datadog_metric_tag_configuration" "faire_email_post_order_data_service_fail" {
  metric_name       = "faire.email.post_order_data_service.fail"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "faire.email.post_order_recommendation_type",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_email_transaction_emailbrand_count
  id = "faire.email.transaction_emailbrand.count"
}

resource "datadog_metric_tag_configuration" "faire_email_transaction_emailbrand_count" {
  metric_name       = "faire.email.transaction_emailbrand.count"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "faire.email.template",
    "faire.email.transaction_emailbrand_type",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_messenger_message_send_attempt
  id = "faire.messenger.message_send_attempt"
}

resource "datadog_metric_tag_configuration" "faire_messenger_message_send_attempt" {
  metric_name       = "faire.messenger.message_send_attempt"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.messenger_base_tags, [
    "message.sender.age",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_messenger_message_sent
  id = "faire.messenger.message_sent"
}

resource "datadog_metric_tag_configuration" "faire_messenger_message_sent" {
  metric_name       = "faire.messenger.message_sent"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.messenger_base_tags, [
    "message.sender.age",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_messenger_suspicious_message_listener_blocked
  id = "faire.messenger.suspicious_message_listener.blocked"
}

resource "datadog_metric_tag_configuration" "faire_messenger_suspicious_message_listener_blocked" {
  metric_name       = "faire.messenger.suspicious_message_listener.blocked"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.messenger_base_tags, [
    "message.block.reason",
    "message.sender.age",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}
