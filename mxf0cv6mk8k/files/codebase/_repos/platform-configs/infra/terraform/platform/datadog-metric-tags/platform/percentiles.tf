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
  to = datadog_metric_tag_configuration.faire_trunk_merge_queue_current_wait_time
  id = "faire.trunk.merge_queue.current_wait_time"
}

resource "datadog_metric_tag_configuration" "faire_trunk_merge_queue_current_wait_time" {
  metric_name       = "faire.trunk.merge_queue.current_wait_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_trunk_merge_queue_wait_time
  id = "faire.trunk.merge_queue.wait_time"
}

resource "datadog_metric_tag_configuration" "faire_trunk_merge_queue_wait_time" {
  metric_name       = "faire.trunk.merge_queue.wait_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_settings_dynamo_get_overrides_v2_size
  id = "faire.settings.dynamo.get.overrides.V2.size"
}

resource "datadog_metric_tag_configuration" "faire_settings_dynamo_get_overrides_v2_size" {
  metric_name         = "faire.settings.dynamo.get.overrides.V2.size"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_settings_dynamo_get_overrides_size
  id = "faire.settings.dynamo.get.overrides.size"
}

resource "datadog_metric_tag_configuration" "faire_settings_dynamo_get_overrides_size" {
  metric_name         = "faire.settings.dynamo.get.overrides.size"
  metric_type         = "distribution"
  include_percentiles = true
  exclude_tags_mode   = true
  tags                = ["pod_name", "dd_dedupe_id"]
}

import {
  to = datadog_metric_tag_configuration.faire_aws_client_request_duration
  id = "faire.aws.client.request.duration"
}

resource "datadog_metric_tag_configuration" "faire_aws_client_request_duration" {
  metric_name       = "faire.aws.client.request.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_devx_ios_bazel_build_wall_time_ms_dist
  id = "faire.devx.ios.bazel.build.wall_time_ms.dist"
}

resource "datadog_metric_tag_configuration" "faire_devx_ios_bazel_build_wall_time_ms_dist" {
  metric_name       = "faire.devx.ios.bazel.build.wall_time_ms.dist"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_consumer_batch_size
  id = "faire.event.consumer.batch_size"
}

resource "datadog_metric_tag_configuration" "faire_event_consumer_batch_size" {
  metric_name       = "faire.event.consumer.batch_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_consumer_delay_since_arrival_to_kinesis
  id = "faire.event.consumer.delay_since_arrival_to_kinesis"
}

resource "datadog_metric_tag_configuration" "faire_event_consumer_delay_since_arrival_to_kinesis" {
  metric_name       = "faire.event.consumer.delay_since_arrival_to_kinesis"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "faire.oncall",
    "faire.pillar",
    "faire.pod",
    "faire.product_area",
    "pod_name",
    "shard",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_consumer_delay_since_publish
  id = "faire.event.consumer.delay_since_publish"
}

resource "datadog_metric_tag_configuration" "faire_event_consumer_delay_since_publish" {
  metric_name       = "faire.event.consumer.delay_since_publish"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_consumer_process_batch_duration
  id = "faire.event.consumer.process_batch.duration"
}

resource "datadog_metric_tag_configuration" "faire_event_consumer_process_batch_duration" {
  metric_name       = "faire.event.consumer.process_batch.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_producer_delay_from_entity_change_to_publish
  id = "faire.event.producer.delay_from_entity_change_to_publish"
}

resource "datadog_metric_tag_configuration" "faire_event_producer_delay_from_entity_change_to_publish" {
  metric_name       = "faire.event.producer.delay_from_entity_change_to_publish"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_producer_delay_from_publish_to_job
  id = "faire.event.producer.delay_from_publish_to_job"
}

resource "datadog_metric_tag_configuration" "faire_event_producer_delay_from_publish_to_job" {
  metric_name       = "faire.event.producer.delay_from_publish_to_job"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_executors_execution_ms
  id = "faire.executors.execution_ms"
}

resource "datadog_metric_tag_configuration" "faire_executors_execution_ms" {
  metric_name       = "faire.executors.execution_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_executors_wait_before_execution_ms
  id = "faire.executors.wait_before_execution_ms"
}

resource "datadog_metric_tag_configuration" "faire_executors_wait_before_execution_ms" {
  metric_name       = "faire.executors.wait_before_execution_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_fairesync_shopify_graphql_api_call
  id = "faire.fairesync.shopify.graphql.api.call"
}

resource "datadog_metric_tag_configuration" "faire_fairesync_shopify_graphql_api_call" {
  metric_name       = "faire.fairesync.shopify.graphql.api.call"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_filter_section_latency_distribution
  id = "faire.filter.section.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_filter_section_latency_distribution" {
  metric_name       = "faire.filter.section.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_firecrawl_scrape_url
  id = "faire.firecrawl.scrape_url"
}

resource "datadog_metric_tag_configuration" "faire_firecrawl_scrape_url" {
  metric_name       = "faire.firecrawl.scrape_url"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_firehose_batched_kinesis_firehose_recorder_add_records
  id = "faire.firehose.BatchedKinesisFirehoseRecorder.addRecords"
}

resource "datadog_metric_tag_configuration" "faire_firehose_batched_kinesis_firehose_recorder_add_records" {
  metric_name       = "faire.firehose.BatchedKinesisFirehoseRecorder.addRecords"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_http_server_request
  id = "faire.http.server.request"
}

resource "datadog_metric_tag_configuration" "faire_http_server_request" {
  metric_name         = "faire.http.server.request"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.http_server_exclude_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_integration_sync_delay
  id = "faire.integration.sync.delay"
}

resource "datadog_metric_tag_configuration" "faire_integration_sync_delay" {
  metric_name       = "faire.integration.sync.delay"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_nexus_message_size
  id = "faire.nexus.message_size"
}

resource "datadog_metric_tag_configuration" "faire_nexus_message_size" {
  metric_name       = "faire.nexus.message_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_graph_execution
  id = "faire.producer_runtime.graph_execution"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_graph_execution" {
  metric_name       = "faire.producer_runtime.graph_execution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_migration_latency
  id = "faire.producer_runtime.migration.latency"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_migration_latency" {
  metric_name       = "faire.producer_runtime.migration.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_produce
  id = "faire.producer_runtime.produce"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_produce" {
  metric_name       = "faire.producer_runtime.produce"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_v1_produce
  id = "faire.producer_runtime.v1.produce"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_v1_produce" {
  metric_name       = "faire.producer_runtime.v1.produce"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_wait_before_execution_ms
  id = "faire.producer_runtime.wait_before_execution_ms"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_wait_before_execution_ms" {
  metric_name       = "faire.producer_runtime.wait_before_execution_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_multi_services_shadow_read_execution_time
  id = "faire.multi_services.shadow_read_execution_time"
}

resource "datadog_metric_tag_configuration" "faire_multi_services_shadow_read_execution_time" {
  metric_name       = "faire.multi_services.shadow_read_execution_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_producer_runtime_overhead
  id = "faire.producer_runtime.overhead"
}

resource "datadog_metric_tag_configuration" "faire_producer_runtime_overhead" {
  metric_name       = "faire.producer_runtime.overhead"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_ratelimit_user_suspicion_latency
  id = "faire.ratelimit.user_suspicion_latency"
}

resource "datadog_metric_tag_configuration" "faire_ratelimit_user_suspicion_latency" {
  metric_name       = "faire.ratelimit.user_suspicion_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_request_body_size
  id = "faire.request.body.size"
}

resource "datadog_metric_tag_configuration" "faire_request_body_size" {
  metric_name       = "faire.request.body.size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_flare_jobs_duration_executing
  id = "faire.flare.jobs.duration.executing"
}

resource "datadog_metric_tag_configuration" "faire_flare_jobs_duration_executing" {
  metric_name       = "faire.flare.jobs.duration.executing"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

# The faire.flare.*.duration.* metadata below must match the FLARE metric
# definitions in Faire/backend, adding unit and description.

resource "datadog_metric_metadata" "faire_flare_jobs_duration_executing" {
  metric      = "faire.flare.jobs.duration.executing"
  type        = "distribution"
  unit        = "millisecond"
  description = "Time spent executing a FLARE job, excluding queue wait."
}

import {
  to = datadog_metric_tag_configuration.faire_flare_jobs_duration_in_queue
  id = "faire.flare.jobs.duration.in_queue"
}

resource "datadog_metric_tag_configuration" "faire_flare_jobs_duration_in_queue" {
  metric_name       = "faire.flare.jobs.duration.in_queue"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

resource "datadog_metric_metadata" "faire_flare_jobs_duration_in_queue" {
  metric      = "faire.flare.jobs.duration.in_queue"
  type        = "distribution"
  unit        = "millisecond"
  description = "Time a FLARE job waited in queue before consumption began."
}

import {
  to = datadog_metric_tag_configuration.faire_flare_jobs_duration_retry_wait
  id = "faire.flare.jobs.duration.retry_wait"
}

resource "datadog_metric_tag_configuration" "faire_flare_jobs_duration_retry_wait" {
  metric_name       = "faire.flare.jobs.duration.retry_wait"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_flare_jobs_duration_total
  id = "faire.flare.jobs.duration.total"
}

resource "datadog_metric_tag_configuration" "faire_flare_jobs_duration_total" {
  metric_name       = "faire.flare.jobs.duration.total"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

resource "datadog_metric_metadata" "faire_flare_jobs_duration_total" {
  metric      = "faire.flare.jobs.duration.total"
  type        = "distribution"
  unit        = "millisecond"
  description = "Total FLARE job duration, including queue wait and execution."
}

import {
  to = datadog_metric_tag_configuration.faire_event_consumer_payload_deserialize_duration
  id = "faire.event.consumer.payload.deserialize_duration"
}

resource "datadog_metric_tag_configuration" "faire_event_consumer_payload_deserialize_duration" {
  metric_name       = "faire.event.consumer.payload.deserialize_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_consumer_payload_size_bytes
  id = "faire.event.consumer.payload.size_bytes"
}

resource "datadog_metric_tag_configuration" "faire_event_consumer_payload_size_bytes" {
  metric_name       = "faire.event.consumer.payload.size_bytes"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_producer_payload_size_bytes
  id = "faire.event.producer.payload.size_bytes"
}

resource "datadog_metric_tag_configuration" "faire_event_producer_payload_size_bytes" {
  metric_name       = "faire.event.producer.payload.size_bytes"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

resource "datadog_metric_metadata" "faire_event_producer_payload_size_bytes" {
  metric      = "faire.event.producer.payload.size_bytes"
  type        = "distribution"
  unit        = "byte"
  description = "On-the-wire size in bytes of a serialized Kafka event payload. Source: https://github.com/Faire/backend/blob/c8d578c31353586ba056d06537cde0f7f28eb277/core/core-kafka/core-kafka-schema/src/main/kotlin/com/faire/kafka/metrics/EventProducerPayloadSizeBytesMetric.kt#L12"
}

import {
  to = datadog_metric_tag_configuration.faire_event_producer_payload_serialize_duration
  id = "faire.event.producer.payload.serialize_duration"
}

resource "datadog_metric_tag_configuration" "faire_event_producer_payload_serialize_duration" {
  metric_name       = "faire.event.producer.payload.serialize_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_flare_host_endpoint_duration
  id = "faire.flare.host.endpoint.duration"
}

resource "datadog_metric_tag_configuration" "faire_flare_host_endpoint_duration" {
  metric_name       = "faire.flare.host.endpoint.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

resource "datadog_metric_metadata" "faire_flare_host_endpoint_duration" {
  metric      = "faire.flare.host.endpoint.duration"
  type        = "distribution"
  unit        = "millisecond"
  description = "FLARE host endpoint request duration."
}

import {
  to = datadog_metric_tag_configuration.faire_flare_usage_estimated_usd
  id = "faire.flare.usage.estimated_usd"
}

resource "datadog_metric_tag_configuration" "faire_flare_usage_estimated_usd" {
  metric_name       = "faire.flare.usage.estimated_usd"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.jetty_response_body_size
  id = "jetty.response.body.size"
}

resource "datadog_metric_tag_configuration" "jetty_response_body_size" {
  metric_name       = "jetty.response.body.size"
  metric_type       = "distribution"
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
    "pod_name",
    "pod_phase",
    "vcpu",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_servlet_request
  id = "faire.servlet.request"
}

resource "datadog_metric_tag_configuration" "faire_servlet_request" {
  metric_name       = "faire.servlet.request"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_weighted_task_executor_percent_returned
  id = "faire.weighted_task_executor.percent_returned"
}

resource "datadog_metric_tag_configuration" "faire_weighted_task_executor_percent_returned" {
  metric_name       = "faire.weighted_task_executor.percent_returned"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_web_bridge_import_job_duration
  id = "faire.web_bridge.import_job.duration"
}

resource "datadog_metric_tag_configuration" "faire_web_bridge_import_job_duration" {
  metric_name       = "faire.web_bridge.import_job.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_web_bridge_import_job_duration_per_product
  id = "faire.web_bridge.import_job.duration_per_product"
}

resource "datadog_metric_tag_configuration" "faire_web_bridge_import_job_duration_per_product" {
  metric_name       = "faire.web_bridge.import_job.duration_per_product"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_test_distribution
  id = "faire.test.distribution"
}

resource "datadog_metric_tag_configuration" "faire_test_distribution" {
  metric_name       = "faire.test.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_event_producer_entity_changed_event_handler_time_since_changed
  id = "faire.event.producer.entity_changed_event_handler_time_since_changed"
}

resource "datadog_metric_tag_configuration" "faire_event_producer_entity_changed_event_handler_time_since_changed" {
  metric_name       = "faire.event.producer.entity_changed_event_handler_time_since_changed"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

# claude.byoc.* is a new prefix in this stack, routed here as the default for
# unlisted prefixes. Route future Claude BYOC metrics to platform/ to match.
import {
  to = datadog_metric_tag_configuration.claude_byoc_runner_session_init_duration_seconds
  id = "claude.byoc.runner.session_init_duration_seconds"
}

resource "datadog_metric_tag_configuration" "claude_byoc_runner_session_init_duration_seconds" {
  metric_name       = "claude.byoc.runner.session_init_duration_seconds"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

# Seconds a session waits before a runner claims it: the queue-time SLI. The
# orchestrator reports it as a Prometheus histogram, so max is the ceiling of
# the highest occupied bucket and not a real observation. Percentiles are the
# only honest way to read the tail. Deferred out of the change that added the
# scrape because Datadog rejects a tag configuration for a metric it has never
# received, and the metric could not exist until that change deployed.
import {
  to = datadog_metric_tag_configuration.claude_byoc_orchestrator_session_queue_wait_seconds
  id = "claude.byoc.orchestrator.session_queue_wait_seconds"
}

resource "datadog_metric_tag_configuration" "claude_byoc_orchestrator_session_queue_wait_seconds" {
  metric_name       = "claude.byoc.orchestrator.session_queue_wait_seconds"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_message_time_in_queue_ms
  id = "faire.message.time_in_queue_ms"
}

resource "datadog_metric_tag_configuration" "faire_message_time_in_queue_ms" {
  metric_name       = "faire.message.time_in_queue_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_message_handler
  id = "faire.message.handler"
}

resource "datadog_metric_tag_configuration" "faire_message_handler" {
  metric_name       = "faire.message.handler"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_post_transaction_work_pickup_latency
  id = "faire.post_transaction_work.pickup_latency"
}

resource "datadog_metric_tag_configuration" "faire_post_transaction_work_pickup_latency" {
  metric_name       = "faire.post_transaction_work.pickup_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_post_transaction_work_processing_latency
  id = "faire.post_transaction_work.processing_latency"
}

resource "datadog_metric_tag_configuration" "faire_post_transaction_work_processing_latency" {
  metric_name       = "faire.post_transaction_work.processing_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_post_transaction_work_end_to_end_latency
  id = "faire.post_transaction_work.end_to_end_latency"
}

resource "datadog_metric_tag_configuration" "faire_post_transaction_work_end_to_end_latency" {
  metric_name       = "faire.post_transaction_work.end_to_end_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}
