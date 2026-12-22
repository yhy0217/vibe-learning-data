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
  to = datadog_metric_tag_configuration.confluent_cloud_custom_kafka_consumer_lag_offsets
  id = "confluent_cloud.custom.kafka.consumer_lag_offsets"
}

resource "datadog_metric_tag_configuration" "confluent_cloud_custom_kafka_consumer_lag_offsets" {
  metric_name       = "confluent_cloud.custom.kafka.consumer_lag_offsets"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = ["consumer_group_member_id", "client_id", "consumer_group_id", "dd_dedupe_id"] # These are effectively pod_name.

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_event_published_event_count
  id = "faire.event.published_event_count"
}

resource "datadog_metric_tag_configuration" "faire_event_published_event_count" {
  metric_name       = "faire.event.published_event_count"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_slo_web_hit_statsd
  id = "faire.slo.web.hit.statsd"
}

resource "datadog_metric_tag_configuration" "faire_slo_web_hit_statsd" {
  metric_name       = "faire.slo.web.hit.statsd"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_settings_dynamo_get_codeconfigurations_size
  id = "faire.settings.dynamo.get.codeconfigurations.size"
}

resource "datadog_metric_tag_configuration" "faire_settings_dynamo_get_codeconfigurations_size" {
  metric_name         = "faire.settings.dynamo.get.codeconfigurations.size"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_settings_dynamo_get_definitions_size
  id = "faire.settings.dynamo.get.definitions.size"
}

resource "datadog_metric_tag_configuration" "faire_settings_dynamo_get_definitions_size" {
  metric_name         = "faire.settings.dynamo.get.definitions.size"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_web_performance_distribution
  id = "faire.web.performance.distribution"
}

resource "datadog_metric_tag_configuration" "faire_web_performance_distribution" {
  metric_name         = "faire.web.performance.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.misk_jetty_thread_pool_queue_latency_quantile
  id = "misk.jetty_thread_pool_queue_latency.quantile"
}

resource "datadog_metric_tag_configuration" "misk_jetty_thread_pool_queue_latency_quantile" {
  metric_name       = "misk.jetty_thread_pool_queue_latency.quantile"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.excluded_tags_with_host_monitoring
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.backfila_get_next_batch_duration_ms_bucket
  id = "backfila.get_next_batch_duration_ms.bucket"
}

resource "datadog_metric_tag_configuration" "backfila_get_next_batch_duration_ms_bucket" {
  metric_name       = "backfila.get_next_batch_duration_ms.bucket"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_geo_ip_address_lookup_success_failure_count
  id = "faire_geo_ip_address_lookup_success_failure_count"
}

resource "datadog_metric_tag_configuration" "faire_geo_ip_address_lookup_success_failure_count" {
  metric_name       = "faire_geo_ip_address_lookup_success_failure_count"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.sync_task_all_syncable_tokens
  id = "sync_task.all_syncable_tokens"
}

resource "datadog_metric_tag_configuration" "sync_task_all_syncable_tokens" {
  metric_name       = "sync_task.all_syncable_tokens"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.misk_jetty_thread_pool_queued_jobs
  id = "misk.jetty_thread_pool_queued_jobs"
}

resource "datadog_metric_tag_configuration" "misk_jetty_thread_pool_queued_jobs" {
  metric_name       = "misk.jetty_thread_pool_queued_jobs"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.excluded_tags_with_host_monitoring
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.misk_jetty_thread_pool_utilization
  id = "misk.jetty_thread_pool_utilization"
}

resource "datadog_metric_tag_configuration" "misk_jetty_thread_pool_utilization" {
  metric_name       = "misk.jetty_thread_pool_utilization"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.excluded_tags_with_host_monitoring
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.misk_jetty_thread_pool_utilization_max
  id = "misk.jetty_thread_pool_utilization_max"
}

resource "datadog_metric_tag_configuration" "misk_jetty_thread_pool_utilization_max" {
  metric_name       = "misk.jetty_thread_pool_utilization_max"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.excluded_tags_with_host_monitoring
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.misk_jetty_thread_pool_size
  id = "misk.jetty_thread_pool_size"
}

resource "datadog_metric_tag_configuration" "misk_jetty_thread_pool_size" {
  metric_name       = "misk.jetty_thread_pool_size"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.excluded_tags_with_host_monitoring
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.misk_jetty_thread_pool_busy
  id = "misk.jetty_thread_pool_busy"
}

resource "datadog_metric_tag_configuration" "misk_jetty_thread_pool_busy" {
  metric_name       = "misk.jetty_thread_pool_busy"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.excluded_tags_with_host_monitoring
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.backfila_run_batch_duration_ms_bucket
  id = "backfila.run_batch_duration_ms.bucket"
}

resource "datadog_metric_tag_configuration" "backfila_run_batch_duration_ms_bucket" {
  metric_name       = "backfila.run_batch_duration_ms.bucket"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.backfila_blocked_on_computing_next_batch_duration_ms_bucket
  id = "backfila.blocked_on_computing_next_batch_duration_ms.bucket"
}

resource "datadog_metric_tag_configuration" "backfila_blocked_on_computing_next_batch_duration_ms_bucket" {
  metric_name       = "backfila.blocked_on_computing_next_batch_duration_ms.bucket"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.leases_owned
  id = "leases.owned"
}

resource "datadog_metric_tag_configuration" "leases_owned" {
  metric_name       = "leases.owned"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_servlet_request_hit
  id = "faire.servlet.request.hit"
}

resource "datadog_metric_tag_configuration" "faire_servlet_request_hit" {
  metric_name       = "faire.servlet.request.hit"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "app-infra-exp",
    "argo_rollouts_pod_template_hash",
    "canary_role",
    "cloudflare.security.bot_protection.bot_score_category",
    "container_type",
    "env",
    "error",
    "exporter",
    "faire.oncall",
    "faire.pillar",
    "faire.pod",
    "faire.priority",
    "faire.product_area",
    "http.status_code",
    "is_dark_read",
    "region",
    "resource_name",
    "service",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_event_kafka_dispatched_event_count
  id = "faire.event.kafka.dispatched_event_count"
}

resource "datadog_metric_tag_configuration" "faire_event_kafka_dispatched_event_count" {
  metric_name       = "faire.event.kafka.dispatched_event_count"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = ["pod_name", "dd_dedupe_id"]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.netty_eventexecutor_tasks_pending
  id = "netty.eventexecutor.tasks.pending"
}

resource "datadog_metric_tag_configuration" "netty_eventexecutor_tasks_pending" {
  metric_name       = "netty.eventexecutor.tasks.pending"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = ["pod_name", "thread_name", "dd_dedupe_id"]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.executor_pool_core
  id = "executor.pool.core"
}

resource "datadog_metric_tag_configuration" "executor_pool_core" {
  metric_name       = "executor.pool.core"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "env",
    "name",
    "region",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.executor_queued
  id = "executor.queued"
}

resource "datadog_metric_tag_configuration" "executor_queued" {
  metric_name       = "executor.queued"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "aws_ec2_fleet-id",
    "dd_dedupe_id",
    "host",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "orch_cluster_id",
    "pod_phase",
    "vcpu",
  ]
  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_action_scope_methods_cache
  id = "faire.action_scope.methods_cache"
}

resource "datadog_metric_tag_configuration" "faire_action_scope_methods_cache" {
  metric_name       = "faire.action_scope.methods_cache"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "method",
    "region",
    "result",
    "service",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_ai_bridge_open_ai_usage_images
  id = "faire.ai.bridge.open_ai.usage.images"
}

resource "datadog_metric_tag_configuration" "faire_ai_bridge_open_ai_usage_images" {
  metric_name       = "faire.ai.bridge.open_ai.usage.images"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "application_name",
    "canary_role",
    "env",
    "exporter",
    "faire.oncall",
    "faire.pillar",
    "faire.pod",
    "faire.product_area",
    "instrumentation_scope",
    "instrumentation_scope_version",
    "model",
    "operation",
    "region",
    "service",
    "size",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_application_startup_time
  id = "faire.application.startup_time"
}

resource "datadog_metric_tag_configuration" "faire_application_startup_time" {
  metric_name       = "faire.application.startup_time"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_ec2_fleet-id",
    "canary_role",
    "container_type",
    "department",
    "env",
    "environment",
    "index_logs",
    "kube_cluster_name",
    "kube_namespace",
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
  to = datadog_metric_tag_configuration.faire_concurrency_session_blocked
  id = "faire.concurrency.session.blocked"
}

resource "datadog_metric_tag_configuration" "faire_concurrency_session_blocked" {
  metric_name       = "faire.concurrency.session.blocked"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.comms_planner_base_tags, [
    "servicegroup",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_concurrency_url_blocked
  id = "faire.concurrency.url.blocked"
}

resource "datadog_metric_tag_configuration" "faire_concurrency_url_blocked" {
  metric_name       = "faire.concurrency.url.blocked"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "resource_name",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_config_vars_load
  id = "faire.config_vars.load"
}

resource "datadog_metric_tag_configuration" "faire_config_vars_load" {
  metric_name       = "faire.config_vars.load"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "canary_role",
    "dd_dedupe_id",
    "pod_name",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_enigma_graphql_client_api_call
  id = "faire.enigma_graphql_client.api.call"
}

resource "datadog_metric_tag_configuration" "faire_enigma_graphql_client_api_call" {
  metric_name       = "faire.enigma_graphql_client.api.call"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "environment",
    "has_results",
    "host",
    "method",
    "service",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_external_api_rate_limit
  id = "faire.external_api.rate_limit"
}

resource "datadog_metric_tag_configuration" "faire_external_api_rate_limit" {
  metric_name       = "faire.external_api.rate_limit"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "is_rate_limited",
    "resource_name",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_flare_jobs_failure
  id = "faire.flare.jobs.failure"
}

resource "datadog_metric_tag_configuration" "faire_flare_jobs_failure" {
  metric_name       = "faire.flare.jobs.failure"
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
  to = datadog_metric_tag_configuration.faire_flare_jobs_published
  id = "faire.flare.jobs.published"
}

resource "datadog_metric_tag_configuration" "faire_flare_jobs_published" {
  metric_name       = "faire.flare.jobs.published"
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
  to = datadog_metric_tag_configuration.faire_http_server_request_errors
  id = "faire.http.server.request.errors"
}

resource "datadog_metric_tag_configuration" "faire_http_server_request_errors" {
  metric_name       = "faire.http.server.request.errors"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.http_server_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_http_server_request_hits
  id = "faire.http.server.request.hits"
}

resource "datadog_metric_tag_configuration" "faire_http_server_request_hits" {
  metric_name       = "faire.http.server.request.hits"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.http_server_exclude_tags

  # Datadog re-reports this metric as "rate" from time to time. metric_type
  # forces replacement, and replacing a tag configuration can never apply: the
  # create half POSTs a configuration that already exists and Datadog answers
  # 409, by which point the destroy half has dropped the exclusion list. So the
  # type is read-only here; the metadata resource below is what asserts "count".
  lifecycle {
    ignore_changes = [
      aggregations, # deprecated field, perpetual diff
      metric_type,
    ]
  }
}

resource "datadog_metric_metadata" "faire_http_server_request_hits_metadata" {
  metric = "faire.http.server.request.hits"
  type   = "count"

  lifecycle {
    ignore_changes = [statsd_interval, description] # Datadog infers both
  }
}

import {
  to = datadog_metric_tag_configuration.faire_instagram_parsing_success
  id = "faire.instagram.parsing.success"
}

resource "datadog_metric_tag_configuration" "faire_instagram_parsing_success" {
  metric_name       = "faire.instagram.parsing.success"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "status",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_instagram_requests_count
  id = "faire.instagram.requests.count"
}

resource "datadog_metric_tag_configuration" "faire_instagram_requests_count" {
  metric_name       = "faire.instagram.requests.count"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "response_code",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_jobs_debounced
  id = "faire.jobs.debounced"
}

resource "datadog_metric_tag_configuration" "faire_jobs_debounced" {
  metric_name       = "faire.jobs.debounced"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "handler_class",
    "host",
    "origin",
    "run_type",
    "service",
    "service-group",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_kafka_schema_unregistered_message
  id = "faire.kafka.schema.unregistered_message"
}

resource "datadog_metric_tag_configuration" "faire_kafka_schema_unregistered_message" {
  metric_name       = "faire.kafka.schema.unregistered_message"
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
  to = datadog_metric_tag_configuration.faire_next_cache_misses
  id = "faire.next.cache.misses"
}

resource "datadog_metric_tag_configuration" "faire_next_cache_misses" {
  metric_name       = "faire.next.cache.misses"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "path",
    "region",
    "service",
  ]

  # Same failure mode as faire_http_server_request_hits: Datadog re-reports the
  # type as "rate", and the resulting forced replacement 409s on create after
  # the destroy has dropped the tag allowlist. The metadata resource below is
  # what asserts "count".
  lifecycle {
    ignore_changes = [
      aggregations, # deprecated field, perpetual diff
      metric_type,
    ]
  }
}

resource "datadog_metric_metadata" "faire_next_cache_misses_metadata" {
  metric = "faire.next.cache.misses"
  type   = "count"

  lifecycle {
    ignore_changes = [statsd_interval, description] # Datadog infers both
  }
}

import {
  to = datadog_metric_tag_configuration.faire_operation_longest_requests
  id = "faire.operation.longest_requests"
}

resource "datadog_metric_tag_configuration" "faire_operation_longest_requests" {
  metric_name       = "faire.operation.longest_requests"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "canary_role",
    "env",
    "environment",
    "region",
    "service",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_migration_shadow_result
  id = "faire.producer_runtime.migration.shadow_result"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_migration_shadow_result" {
  metric_name       = "faire.producer_runtime.migration.shadow_result"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "has_diff",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_core_settings_provider_build_default_buckets
  id = "faire.core_settings_provider.build_default_buckets"
}

resource "datadog_metric_tag_configuration" "faire_core_settings_provider_build_default_buckets" {
  metric_name       = "faire.core_settings_provider.build_default_buckets"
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
  to = datadog_metric_tag_configuration.faire_edge_setting_recorded
  id = "faire.edge_setting.recorded"
}

resource "datadog_metric_tag_configuration" "faire_edge_setting_recorded" {
  metric_name       = "faire.edge_setting.recorded"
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
  to = datadog_metric_tag_configuration.faire_pos_unsupported_currency
  id = "faire.pos.unsupported_currency"
}

resource "datadog_metric_tag_configuration" "faire_pos_unsupported_currency" {
  metric_name       = "faire.pos.unsupported_currency"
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
  to = datadog_metric_tag_configuration.faire_zendesk_list_articles_requests_sent
  id = "faire.zendesk.list_articles.requests_sent"
}

resource "datadog_metric_tag_configuration" "faire_zendesk_list_articles_requests_sent" {
  metric_name       = "faire.zendesk.list_articles.requests_sent"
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
  to = datadog_metric_tag_configuration.kuik_minio_minio_s3_requests_ttfb_seconds_distribution
  id = "kuik_minio.minio_s3_requests_ttfb_seconds_distribution"
}

resource "datadog_metric_tag_configuration" "kuik_minio_minio_s3_requests_ttfb_seconds_distribution" {
  metric_name       = "kuik_minio.minio_s3_requests_ttfb_seconds_distribution"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "aws_ec2_fleet-id",
    "dd_dedupe_id",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "orch_cluster_id",
    "pod_phase",
    "vcpu",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.fairesync_shopify_api_call_response_time
  id = "fairesync.shopify.api.call.response_time"
}

resource "datadog_metric_tag_configuration" "fairesync_shopify_api_call_response_time" {
  metric_name       = "fairesync.shopify.api.call.response_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "aws_ec2_fleet-id",
    "dd_dedupe_id",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "orch_cluster_id",
    "pod_name",
    "pod_phase",
    "vcpu",
  ]
  include_percentiles = false
}
