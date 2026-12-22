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
  to = datadog_metric_tag_configuration.retailers_insider_free_shipping_pipeline_free_shipping_reasons
  id = "retailers.insider_free_shipping_pipeline.free_shipping_reasons"
}

resource "datadog_metric_tag_configuration" "retailers_insider_free_shipping_pipeline_free_shipping_reasons" {
  metric_name       = "retailers.insider_free_shipping_pipeline.free_shipping_reasons"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_session_data_lookup_type
  id = "faire.session_data_lookup.type"
}

resource "datadog_metric_tag_configuration" "faire_session_data_lookup_type" {
  metric_name       = "faire.session_data_lookup.type"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_anti_abuse_rate_limiting_ip_policy_rate_limit_hit
  id = "faire.anti_abuse.rate_limiting.ip_policy_rate_limit_hit"
}

resource "datadog_metric_tag_configuration" "faire_anti_abuse_rate_limiting_ip_policy_rate_limit_hit" {
  metric_name       = "faire.anti_abuse.rate_limiting.ip_policy_rate_limit_hit"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "api",
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "canary_role",
    "container_type",
    "env",
    "environment",
    "logged_in",
    "name",
    "region",
    "service",
    "service-group",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_apparel_retailer_dynamo_change_event_no_change
  id = "faire.apparel_retailer.dynamo_change_event.no_change"
}

resource "datadog_metric_tag_configuration" "faire_apparel_retailer_dynamo_change_event_no_change" {
  metric_name       = "faire.apparel_retailer.dynamo_change_event.no_change"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_auth_external_api_session_access_granted
  id = "faire.auth.external_api_session.access_granted"
}

resource "datadog_metric_tag_configuration" "faire_auth_external_api_session_access_granted" {
  metric_name       = "faire.auth.external_api_session.access_granted"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "api",
    "argo_rollouts_pod_template_hash",
    "authorizedwith",
    "availability-zone",
    "aws_ec2_fleet-id",
    "canary_role",
    "container_type",
    "department",
    "env",
    "environment",
    "name",
    "node_group",
    "product_area",
    "region",
    "service",
    "service-group",
    "usertype",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_state_transitions_count
  id = "faire.brand.state.transitions.count"
}

resource "datadog_metric_tag_configuration" "faire_brand_state_transitions_count" {
  metric_name       = "faire.brand.state.transitions.count"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "canary_role",
    "container_type",
    "env",
    "environment",
    "faire.brand.state.transitions.from_state",
    "faire.brand.state.transitions.to_state",
    "faire.pillar",
    "faire.pod",
    "faire.product_area",
    "name",
    "region",
    "service",
    "service-group",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_backordered_brand_order_fulfillment_request_time_to_ship_backordered_brand_order_notification_task
  id = "faire.brand_orders.emails.enqueued.BACKORDERED_BRAND_ORDER_FULFILLMENT_REQUEST_TimeToShipBackorderedBrandOrderNotificationTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_backordered_brand_order_fulfillment_request_time_to_ship_backordered_brand_order_notification_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.BACKORDERED_BRAND_ORDER_FULFILLMENT_REQUEST_TimeToShipBackorderedBrandOrderNotificationTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_new_brand_order_fulfillment_request_brand_order_pending_fulfillment_email_task
  id = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_BrandOrderPendingFulfillmentEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_new_brand_order_fulfillment_request_brand_order_pending_fulfillment_email_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_BrandOrderPendingFulfillmentEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "env",
    "environment",
    "name",
    "product_area",
    "region",
    "service",
    "service-group",
    "servicegroup",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_new_brand_order_fulfillment_request_reminder_brand_order_pending_fulfillment_reminder_email_task
  id = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_REMINDER_BrandOrderPendingFulfillmentReminderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_new_brand_order_fulfillment_request_reminder_brand_order_pending_fulfillment_reminder_email_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_REMINDER_BrandOrderPendingFulfillmentReminderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_new_brand_order_v2_brand_order_acceptance_email_task
  id = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_new_brand_order_v2_brand_order_acceptance_email_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_new_brand_order_v2_brand_order_acceptance_reminder_email_task
  id = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceReminderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_new_brand_order_v2_brand_order_acceptance_reminder_email_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceReminderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_scheduled_order_day_of_reminder_brand_order_scheduled_order_reminder_email_task
  id = "faire.brand_orders.emails.enqueued.SCHEDULED_ORDER_DAY_OF_REMINDER_BrandOrderScheduledOrderReminderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_scheduled_order_day_of_reminder_brand_order_scheduled_order_reminder_email_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.SCHEDULED_ORDER_DAY_OF_REMINDER_BrandOrderScheduledOrderReminderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_enqueued_scheduled_order_first_reminder_brand_order_scheduled_order_email_task
  id = "faire.brand_orders.emails.enqueued.SCHEDULED_ORDER_FIRST_REMINDER_BrandOrderScheduledOrderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_enqueued_scheduled_order_first_reminder_brand_order_scheduled_order_email_task" {
  metric_name       = "faire.brand_orders.emails.enqueued.SCHEDULED_ORDER_FIRST_REMINDER_BrandOrderScheduledOrderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_backordered_brand_order_fulfillment_request_time_to_ship_backordered_brand_order_notification_task
  id = "faire.brand_orders.emails.pending.BACKORDERED_BRAND_ORDER_FULFILLMENT_REQUEST_TimeToShipBackorderedBrandOrderNotificationTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_backordered_brand_order_fulfillment_request_time_to_ship_backordered_brand_order_notification_task" {
  metric_name       = "faire.brand_orders.emails.pending.BACKORDERED_BRAND_ORDER_FULFILLMENT_REQUEST_TimeToShipBackorderedBrandOrderNotificationTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_new_brand_order_fulfillment_request_brand_order_pending_fulfillment_email_task
  id = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_BrandOrderPendingFulfillmentEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_new_brand_order_fulfillment_request_brand_order_pending_fulfillment_email_task" {
  metric_name       = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_BrandOrderPendingFulfillmentEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_new_brand_order_fulfillment_request_reminder_brand_order_pending_fulfillment_reminder_email_task
  id = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_REMINDER_BrandOrderPendingFulfillmentReminderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_new_brand_order_fulfillment_request_reminder_brand_order_pending_fulfillment_reminder_email_task" {
  metric_name       = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_FULFILLMENT_REQUEST_REMINDER_BrandOrderPendingFulfillmentReminderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_new_brand_order_v2_brand_order_acceptance_email_task
  id = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_new_brand_order_v2_brand_order_acceptance_email_task" {
  metric_name       = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_new_brand_order_v2_brand_order_acceptance_reminder_email_task
  id = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceReminderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_new_brand_order_v2_brand_order_acceptance_reminder_email_task" {
  metric_name       = "faire.brand_orders.emails.pending.NEW_BRAND_ORDER_V2_BrandOrderAcceptanceReminderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_scheduled_order_day_of_reminder_brand_order_scheduled_order_reminder_email_task
  id = "faire.brand_orders.emails.pending.SCHEDULED_ORDER_DAY_OF_REMINDER_BrandOrderScheduledOrderReminderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_scheduled_order_day_of_reminder_brand_order_scheduled_order_reminder_email_task" {
  metric_name       = "faire.brand_orders.emails.pending.SCHEDULED_ORDER_DAY_OF_REMINDER_BrandOrderScheduledOrderReminderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_emails_pending_scheduled_order_first_reminder_brand_order_scheduled_order_email_task
  id = "faire.brand_orders.emails.pending.SCHEDULED_ORDER_FIRST_REMINDER_BrandOrderScheduledOrderEmailTask"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_emails_pending_scheduled_order_first_reminder_brand_order_scheduled_order_email_task" {
  metric_name       = "faire.brand_orders.emails.pending.SCHEDULED_ORDER_FIRST_REMINDER_BrandOrderScheduledOrderEmailTask"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.brand_orders_email_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_state_metrics_number_of_potentially_stuck_new_orders
  id = "faire.brand_orders.state_metrics.number_of_potentially_stuck_NEW_orders"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_state_metrics_number_of_potentially_stuck_new_orders" {
  metric_name       = "faire.brand_orders.state_metrics.number_of_potentially_stuck_NEW_orders"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_state_metrics_number_of_potentially_stuck_waiting_on_review_orders
  id = "faire.brand_orders.state_metrics.number_of_potentially_stuck_WAITING_ON_REVIEW_orders"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_state_metrics_number_of_potentially_stuck_waiting_on_review_orders" {
  metric_name       = "faire.brand_orders.state_metrics.number_of_potentially_stuck_WAITING_ON_REVIEW_orders"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_state_metrics_percentage_brand_contacted_orders_created_within_expected_threshold
  id = "faire.brand_orders.state_metrics.percentage_BRAND_CONTACTED_orders_created_within_expected_threshold"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_state_metrics_percentage_brand_contacted_orders_created_within_expected_threshold" {
  metric_name       = "faire.brand_orders.state_metrics.percentage_BRAND_CONTACTED_orders_created_within_expected_threshold"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_state_metrics_percentage_processing_orders_created_within_expected_threshold
  id = "faire.brand_orders.state_metrics.percentage_PROCESSING_orders_created_within_expected_threshold"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_state_metrics_percentage_processing_orders_created_within_expected_threshold" {
  metric_name       = "faire.brand_orders.state_metrics.percentage_PROCESSING_orders_created_within_expected_threshold"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_orders_state_metrics_percentage_shipped_orders_created_within_expected_threshold
  id = "faire.brand_orders.state_metrics.percentage_SHIPPED_orders_created_within_expected_threshold"
}

resource "datadog_metric_tag_configuration" "faire_brand_orders_state_metrics_percentage_shipped_orders_created_within_expected_threshold" {
  metric_name       = "faire.brand_orders.state_metrics.percentage_SHIPPED_orders_created_within_expected_threshold"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_brand_page_similar_brands_num_recommended_brands
  id = "faire.brand_page.similar_brands.num_recommended_brands"
}

resource "datadog_metric_tag_configuration" "faire_brand_page_similar_brands_num_recommended_brands" {
  metric_name       = "faire.brand_page.similar_brands.num_recommended_brands"
  metric_type       = "count"
  exclude_tags_mode = false
  tags              = local.standard_service_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_carts_batch_item_issues_job_duplicates_ignored
  id = "faire.carts.batch_item_issues_job.duplicates_ignored"
}

resource "datadog_metric_tag_configuration" "faire_carts_batch_item_issues_job_duplicates_ignored" {
  metric_name       = "faire.carts.batch_item_issues_job.duplicates_ignored"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.carts_batch_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_carts_batch_item_issues_job_events_retried
  id = "faire.carts.batch_item_issues_job.events_retried"
}

resource "datadog_metric_tag_configuration" "faire_carts_batch_item_issues_job_events_retried" {
  metric_name       = "faire.carts.batch_item_issues_job.events_retried"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.carts_batch_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pre_scraped_retailer_profiles_dynamo_backed_data_provider_get
  id = "faire.PreScrapedRetailerProfilesDynamoBackedDataProvider.get"
}

resource "datadog_metric_tag_configuration" "faire_pre_scraped_retailer_profiles_dynamo_backed_data_provider_get" {
  metric_name       = "faire.PreScrapedRetailerProfilesDynamoBackedDataProvider.get"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "canary_role",
    "container_type",
    "department",
    "env",
    "environment",
    "hit",
    "name",
    "node_group",
    "product_area",
    "region",
    "service",
    "service-group",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_retailer_historic_engagement_product_data_provider_get
  id = "faire.RetailerHistoricEngagementProductDataProvider.get"
}

resource "datadog_metric_tag_configuration" "faire_retailer_historic_engagement_product_data_provider_get" {
  metric_name       = "faire.RetailerHistoricEngagementProductDataProvider.get"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.data_provider_full_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_retailer_offline_id_dynamo_backed_data_provider_get
  id = "faire.RetailerOfflineIdDynamoBackedDataProvider.get"
}

resource "datadog_metric_tag_configuration" "faire_retailer_offline_id_dynamo_backed_data_provider_get" {
  metric_name       = "faire.RetailerOfflineIdDynamoBackedDataProvider.get"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.data_provider_full_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_easypost_client_create_tracker_response
  id = "faire.easypost_client.create_tracker.response"
}

resource "datadog_metric_tag_configuration" "faire_easypost_client_create_tracker_response" {
  metric_name       = "faire.easypost_client.create_tracker.response"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_login_code_sent
  id = "faire.login.code_sent"
}

resource "datadog_metric_tag_configuration" "faire_login_code_sent" {
  metric_name       = "faire.login.code_sent"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "auth_type",
    "channel",
    "source",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_login_code_validated
  id = "faire.login.code_validated"
}

resource "datadog_metric_tag_configuration" "faire_login_code_validated" {
  metric_name       = "faire.login.code_validated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "faire.risl.login.code_type",
    "success",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_login_error
  id = "faire.login.error"
}

resource "datadog_metric_tag_configuration" "faire_login_error" {
  metric_name       = "faire.login.error"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "reason",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_login_rate_limited
  id = "faire.login.rate_limited"
}

resource "datadog_metric_tag_configuration" "faire_login_rate_limited" {
  metric_name       = "faire.login.rate_limited"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "block_type",
    "reason",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_login_code_rate_limited
  id = "faire.login_code.rate_limited"
}

resource "datadog_metric_tag_configuration" "faire_login_code_rate_limited" {
  metric_name       = "faire.login_code.rate_limited"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_autoscaling_groupname",
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "canary_role",
    "cluster_name",
    "container_type",
    "docker_image",
    "env",
    "environment",
    "git.commit.sha",
    "iam_profile",
    "image",
    "image_id",
    "image_name",
    "image_tag",
    "instance-type",
    "k8s.io/cluster-autoscaler/enabled",
    "k8s.io/cluster-autoscaler/k8s-production",
    "kernel",
    "kube_app",
    "kube_app_group",
    "kube_cluster_name",
    "kube_container_name",
    "kube_deployment",
    "kube_namespace",
    "kube_ownerref_kind",
    "kube_ownerref_name",
    "kube_qos",
    "kube_replica_set",
    "kube_rollout",
    "kube_service",
    "kubernetes.io/cluster/k8s-production",
    "name",
    "owner",
    "pod_phase",
    "region",
    "security-group",
    "service",
    "service-group",
    "short_image",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_product_manager_available_units_updated
  id = "faire.product.manager.available_units_updated"
}

resource "datadog_metric_tag_configuration" "faire_product_manager_available_units_updated" {
  metric_name       = "faire.product.manager.available_units_updated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "change_site",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_product_page_similar_products_num_requests
  id = "faire.product_page.similar_products.num_requests"
}

resource "datadog_metric_tag_configuration" "faire_product_page_similar_products_num_requests" {
  metric_name       = "faire.product_page.similar_products.num_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.infra_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_product_page_similar_products_num_requests_same_country
  id = "faire.product_page.similar_products.num_requests_same_country"
}

resource "datadog_metric_tag_configuration" "faire_product_page_similar_products_num_requests_same_country" {
  metric_name       = "faire.product_page.similar_products.num_requests_same_country"
  metric_type       = "count"
  exclude_tags_mode = false
  tags              = local.infra_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_product_page_similar_products_num_requests_with_fd
  id = "faire.product_page.similar_products.num_requests_with_fd"
}

resource "datadog_metric_tag_configuration" "faire_product_page_similar_products_num_requests_with_fd" {
  metric_name       = "faire.product_page.similar_products.num_requests_with_fd"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.infra_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_product_page_similar_products_num_rtr_requests
  id = "faire.product_page.similar_products.num_rtr_requests"
}

resource "datadog_metric_tag_configuration" "faire_product_page_similar_products_num_rtr_requests" {
  metric_name       = "faire.product_page.similar_products.num_rtr_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.infra_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_products_creation_created_count
  id = "faire.products.creation.created_count"
}

resource "datadog_metric_tag_configuration" "faire_products_creation_created_count" {
  metric_name       = "faire.products.creation.created_count"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "faire.pillar",
    "faire.pod",
    "faire.product_area",
    "faire.products.creation.source.created_by",
    "faire.products.creation.source.created_with",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_automated_limit_increase_approved_requests
  id = "faire.risk.automated_limit_increase.approved_requests"
}

resource "datadog_metric_tag_configuration" "faire_risk_automated_limit_increase_approved_requests" {
  metric_name       = "faire.risk.automated_limit_increase.approved_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_automated_limit_increase_error_requests
  id = "faire.risk.automated_limit_increase.error_requests"
}

resource "datadog_metric_tag_configuration" "faire_risk_automated_limit_increase_error_requests" {
  metric_name       = "faire.risk.automated_limit_increase.error_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_automated_limit_increase_parsed_etl_lines
  id = "faire.risk.automated_limit_increase.parsed_etl_lines"
}

resource "datadog_metric_tag_configuration" "faire_risk_automated_limit_increase_parsed_etl_lines" {
  metric_name       = "faire.risk.automated_limit_increase.parsed_etl_lines"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_automated_limit_increase_pending_requests
  id = "faire.risk.automated_limit_increase.pending_requests"
}

resource "datadog_metric_tag_configuration" "faire_risk_automated_limit_increase_pending_requests" {
  metric_name       = "faire.risk.automated_limit_increase.pending_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_automated_limit_increase_rejected_requests
  id = "faire.risk.automated_limit_increase.rejected_requests"
}

resource "datadog_metric_tag_configuration" "faire_risk_automated_limit_increase_rejected_requests" {
  metric_name       = "faire.risk.automated_limit_increase.rejected_requests"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_automated_limit_increase_request_decision_parsed_etl_lines
  id = "faire.risk.automated_limit_increase_request_decision.parsed_etl_lines"
}

resource "datadog_metric_tag_configuration" "faire_risk_automated_limit_increase_request_decision_parsed_etl_lines" {
  metric_name       = "faire.risk.automated_limit_increase_request_decision.parsed_etl_lines"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_extended_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_connected_users_attribute_updated
  id = "faire.risk.connected_users.attribute_updated"
}

resource "datadog_metric_tag_configuration" "faire_risk_connected_users_attribute_updated" {
  metric_name       = "faire.risk.connected_users.attribute_updated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_limit_increase_request
  id = "faire.risk.limit_increase_request"
}

resource "datadog_metric_tag_configuration" "faire_risk_limit_increase_request" {
  metric_name       = "faire.risk.limit_increase_request"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.risk_extended_base_tags, [
    "state",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_login_blocked_by_mfa
  id = "faire.risk.login_blocked_by_mfa"
}

resource "datadog_metric_tag_configuration" "faire_risk_login_blocked_by_mfa" {
  metric_name       = "faire.risk.login_blocked_by_mfa"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.risk_base_tags, [
    "mfa_reason",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_proactive_limit_decrease_error
  id = "faire.risk.proactive_limit_decrease.error"
}

resource "datadog_metric_tag_configuration" "faire_risk_proactive_limit_decrease_error" {
  metric_name       = "faire.risk.proactive_limit_decrease.error"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_pod_only_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_proactive_limit_decrease_total
  id = "faire.risk.proactive_limit_decrease.total"
}

resource "datadog_metric_tag_configuration" "faire_risk_proactive_limit_decrease_total" {
  metric_name       = "faire.risk.proactive_limit_decrease.total"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_pod_only_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_proactive_limit_decrease_update
  id = "faire.risk.proactive_limit_decrease.update"
}

resource "datadog_metric_tag_configuration" "faire_risk_proactive_limit_decrease_update" {
  metric_name       = "faire.risk.proactive_limit_decrease.update"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_pod_only_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_proactive_limit_increase_error
  id = "faire.risk.proactive_limit_increase.error"
}

resource "datadog_metric_tag_configuration" "faire_risk_proactive_limit_increase_error" {
  metric_name       = "faire.risk.proactive_limit_increase.error"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_pod_only_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_proactive_limit_increase_total
  id = "faire.risk.proactive_limit_increase.total"
}

resource "datadog_metric_tag_configuration" "faire_risk_proactive_limit_increase_total" {
  metric_name       = "faire.risk.proactive_limit_increase.total"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_pod_only_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_proactive_limit_increase_update
  id = "faire.risk.proactive_limit_increase.update"
}

resource "datadog_metric_tag_configuration" "faire_risk_proactive_limit_increase_update" {
  metric_name       = "faire.risk.proactive_limit_increase.update"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_pod_only_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_review_brand_orders_waiting_on_review
  id = "faire.risk.review.brand_orders_waiting_on_review"
}

resource "datadog_metric_tag_configuration" "faire_risk_review_brand_orders_waiting_on_review" {
  metric_name       = "faire.risk.review.brand_orders_waiting_on_review"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.risk_extended_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_suspicious_message_listener_conversation_rate_limited
  id = "faire.risk.suspicious_message_listener.conversation_rate_limited"
}

resource "datadog_metric_tag_configuration" "faire_risk_suspicious_message_listener_conversation_rate_limited" {
  metric_name       = "faire.risk.suspicious_message_listener.conversation_rate_limited"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.risk_message_listener_base_tags, [
    "timeframe",
    "type",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_suspicious_message_listener_duplicate_message_rate_limited
  id = "faire.risk.suspicious_message_listener.duplicate_message_rate_limited"
}

resource "datadog_metric_tag_configuration" "faire_risk_suspicious_message_listener_duplicate_message_rate_limited" {
  metric_name       = "faire.risk.suspicious_message_listener.duplicate_message_rate_limited"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.risk_message_listener_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_risk_suspicious_message_listener_messages_for_similarity_check_stored
  id = "faire.risk.suspicious_message_listener.messages_for_similarity_check_stored"
}

resource "datadog_metric_tag_configuration" "faire_risk_suspicious_message_listener_messages_for_similarity_check_stored" {
  metric_name       = "faire.risk.suspicious_message_listener.messages_for_similarity_check_stored"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags              = local.risk_message_listener_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_seo_robot_meta_tag_index
  id = "faire.seo.robot_meta_tag.index"
}

resource "datadog_metric_tag_configuration" "faire_seo_robot_meta_tag_index" {
  metric_name       = "faire.seo.robot_meta_tag.index"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "follow",
    "indexed",
    "page_type",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_seo_metadata_missing_wholesale_title
  id = "faire.seo.metadata.missing_wholesale_title"
}

resource "datadog_metric_tag_configuration" "faire_seo_metadata_missing_wholesale_title" {
  metric_name       = "faire.seo.metadata.missing_wholesale_title"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "endpoint_surface",
    "env",
    "page_type",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_logged_out_page_empty_products_count
  id = "faire.logged_out_page.empty_products.count"
}

resource "datadog_metric_tag_configuration" "faire_logged_out_page_empty_products_count" {
  metric_name       = "faire.logged_out_page.empty_products.count"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "country",
    "env",
    "page_type",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_shipments_pickups_pickup_created
  id = "faire.shipments.pickups.pickup_created"
}

resource "datadog_metric_tag_configuration" "faire_shipments_pickups_pickup_created" {
  metric_name       = "faire.shipments.pickups.pickup_created"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_shipments_pickups_pickup_rate_requested
  id = "faire.shipments.pickups.pickup_rate_requested"
}

resource "datadog_metric_tag_configuration" "faire_shipments_pickups_pickup_rate_requested" {
  metric_name       = "faire.shipments.pickups.pickup_rate_requested"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_stripe_tax_api_business_result
  id = "faire.stripe_tax_api.business_result"
}

resource "datadog_metric_tag_configuration" "faire_stripe_tax_api_business_result" {
  metric_name       = "faire.stripe_tax_api.business_result"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_transaction_performance_index
  id = "faire.transaction.performance_index"
}

resource "datadog_metric_tag_configuration" "faire_transaction_performance_index" {
  metric_name       = "faire.transaction.performance_index"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "faire.pod",
    "faire.product_area",
    "pod_name",
    "service",
    "service-group",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.session_type
  id = "session.type"
}

resource "datadog_metric_tag_configuration" "session_type" {
  metric_name       = "session.type"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "canary_role",
    "env",
    "method",
    "region",
    "service",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}
