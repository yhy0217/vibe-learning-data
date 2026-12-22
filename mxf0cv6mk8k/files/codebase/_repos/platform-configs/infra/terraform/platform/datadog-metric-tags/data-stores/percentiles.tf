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
  to = datadog_metric_tag_configuration.faire_elasticsearch_search_request_size
  id = "faire.elasticsearch.search_request.size"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_search_request_size" {
  metric_name         = "faire.elasticsearch.search_request.size"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_get_multi_key_duration_total
  id = "faire.cache.get.multi_key.duration.total"
}

resource "datadog_metric_tag_configuration" "faire_cache_get_multi_key_duration_total" {
  metric_name       = "faire.cache.get.multi_key.duration.total"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_get_single_key_duration_total
  id = "faire.cache.get.single_key.duration.total"
}

resource "datadog_metric_tag_configuration" "faire_cache_get_single_key_duration_total" {
  metric_name       = "faire.cache.get.single_key.duration.total"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_get_latency
  id = "faire.cache.get.latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_get_latency" {
  metric_name       = "faire.cache.get.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_read_latency
  id = "faire.cache.read.latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_read_latency" {
  metric_name       = "faire.cache.read.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_serializer_encoding_deserialize_latency
  id = "faire.cache.serializer.encoding.deserialize_latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_serializer_encoding_deserialize_latency" {
  metric_name       = "faire.cache.serializer.encoding.deserialize_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_serializer_encoding_serialize_latency
  id = "faire.cache.serializer.encoding.serialize_latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_serializer_encoding_serialize_latency" {
  metric_name       = "faire.cache.serializer.encoding.serialize_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_serializer_gson_deserialize_latency
  id = "faire.cache.serializer.gson.deserialize_latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_serializer_gson_deserialize_latency" {
  metric_name       = "faire.cache.serializer.gson.deserialize_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_serializer_gson_serialize_latency
  id = "faire.cache.serializer.gson.serialize_latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_serializer_gson_serialize_latency" {
  metric_name       = "faire.cache.serializer.gson.serialize_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_serializer_proto_deserialize_latency
  id = "faire.cache.serializer.proto.deserialize_latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_serializer_proto_deserialize_latency" {
  metric_name       = "faire.cache.serializer.proto.deserialize_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_serializer_proto_serialize_latency
  id = "faire.cache.serializer.proto.serialize_latency"
}

resource "datadog_metric_tag_configuration" "faire_cache_serializer_proto_serialize_latency" {
  metric_name       = "faire.cache.serializer.proto.serialize_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_warmup_component_duration
  id = "faire.cache.warmup.component.duration"
}

resource "datadog_metric_tag_configuration" "faire_cache_warmup_component_duration" {
  metric_name       = "faire.cache.warmup.component.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_cache_warmup_duration
  id = "faire.cache.warmup.duration"
}

resource "datadog_metric_tag_configuration" "faire_cache_warmup_duration" {
  metric_name       = "faire.cache.warmup.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_caffeine_redisreader_mget_byte_response_size
  id = "faire.caffeine.redisreader.mget_byte_response_size"
}

resource "datadog_metric_tag_configuration" "faire_caffeine_redisreader_mget_byte_response_size" {
  metric_name       = "faire.caffeine.redisreader.mget_byte_response_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_caffeine_redisreader_result_deserialization_latency
  id = "faire.caffeine.redisreader.result_deserialization_latency"
}

resource "datadog_metric_tag_configuration" "faire_caffeine_redisreader_result_deserialization_latency" {
  metric_name       = "faire.caffeine.redisreader.result_deserialization_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.real_dynamo_db_client_batch_get_item_async
  id = "RealDynamoDBClient.batchGetItemAsync"
}

resource "datadog_metric_tag_configuration" "real_dynamo_db_client_batch_get_item_async" {
  metric_name       = "RealDynamoDBClient.batchGetItemAsync"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.real_dynamo_db_client_batch_get_item_async_chunks
  id = "RealDynamoDBClient.batchGetItemAsync.chunks"
}

resource "datadog_metric_tag_configuration" "real_dynamo_db_client_batch_get_item_async_chunks" {
  metric_name       = "RealDynamoDBClient.batchGetItemAsync.chunks"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_dynamodb_table_request_duration
  id = "faire.dynamodb.table.request.duration"
}

resource "datadog_metric_tag_configuration" "faire_dynamodb_table_request_duration" {
  metric_name       = "faire.dynamodb.table.request.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_client_hits_partitioner_results_per_partition
  id = "faire.elasticsearch.client.hits_partitioner.results_per_partition"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_client_hits_partitioner_results_per_partition" {
  metric_name       = "faire.elasticsearch.client.hits_partitioner.results_per_partition"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_mget_latency
  id = "faire.elasticsearch.mget.latency"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_mget_latency" {
  metric_name       = "faire.elasticsearch.mget.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_raw_request_latency
  id = "faire.elasticsearch.raw_request_latency"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_raw_request_latency" {
  metric_name       = "faire.elasticsearch.raw_request_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_request_duration
  id = "faire.elasticsearch.request.duration"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_request_duration" {
  metric_name       = "faire.elasticsearch.request.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_response_size
  id = "faire.elasticsearch.response.size"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_response_size" {
  metric_name       = "faire.elasticsearch.response.size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_retrieval_page_result_size
  id = "faire.elasticsearch.retrieval.page_result_size"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_retrieval_page_result_size" {
  metric_name       = "faire.elasticsearch.retrieval.page_result_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_retrieval_query_time
  id = "faire.elasticsearch.retrieval.query_time"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_retrieval_query_time" {
  metric_name       = "faire.elasticsearch.retrieval.query_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_search_took
  id = "faire.elasticsearch.search.took"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_search_took" {
  metric_name       = "faire.elasticsearch.search.took"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_elasticsearch_terms_query_size
  id = "faire.elasticsearch.termsQuery.size"
}

resource "datadog_metric_tag_configuration" "faire_elasticsearch_terms_query_size" {
  metric_name       = "faire.elasticsearch.termsQuery.size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_active_connections_dist
  id = "faire.hikari.active_connections_dist"
}

resource "datadog_metric_tag_configuration" "faire_hikari_active_connections_dist" {
  metric_name       = "faire.hikari.active_connections_dist"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_idle_connections_dist
  id = "faire.hikari.idle_connections_dist"
}

resource "datadog_metric_tag_configuration" "faire_hikari_idle_connections_dist" {
  metric_name       = "faire.hikari.idle_connections_dist"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_pending_threads_dist
  id = "faire.hikari.pending_threads_dist"
}

resource "datadog_metric_tag_configuration" "faire_hikari_pending_threads_dist" {
  metric_name       = "faire.hikari.pending_threads_dist"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_total_connections_dist
  id = "faire.hikari.total_connections_dist"
}

resource "datadog_metric_tag_configuration" "faire_hikari_total_connections_dist" {
  metric_name       = "faire.hikari.total_connections_dist"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_loading_cache_getall_duration
  id = "faire.loading_cache.getall.duration"
}

resource "datadog_metric_tag_configuration" "faire_loading_cache_getall_duration" {
  metric_name       = "faire.loading_cache.getall.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_persistence_image_parent_bumping_duration
  id = "faire.persistence.image_parent_bumping.duration"
}

resource "datadog_metric_tag_configuration" "faire_persistence_image_parent_bumping_duration" {
  metric_name       = "faire.persistence.image_parent_bumping.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_persistence_parent_bumping_request_lag
  id = "faire.persistence.parent_bumping.request_lag"
}

resource "datadog_metric_tag_configuration" "faire_persistence_parent_bumping_request_lag" {
  metric_name       = "faire.persistence.parent_bumping.request_lag"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_persistence_parent_bumping_throttle_window_gap
  id = "faire.persistence.parent_bumping.throttle_window_gap"
}

resource "datadog_metric_tag_configuration" "faire_persistence_parent_bumping_throttle_window_gap" {
  metric_name       = "faire.persistence.parent_bumping.throttle_window_gap"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_persistence_transactor_router_shadow_read_duration
  id = "faire.persistence.transactor_router_shadow_read.duration"
}

resource "datadog_metric_tag_configuration" "faire_persistence_transactor_router_shadow_read_duration" {
  metric_name       = "faire.persistence.transactor_router_shadow_read.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_command_duration
  id = "faire.redis.command.duration"
}

resource "datadog_metric_tag_configuration" "faire_redis_command_duration" {
  metric_name       = "faire.redis.command.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_command_rtt
  id = "faire.redis.command.rtt"
}

resource "datadog_metric_tag_configuration" "faire_redis_command_rtt" {
  metric_name       = "faire.redis.command.rtt"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_command_start_latency
  id = "faire.redis.command.start_latency"
}

resource "datadog_metric_tag_configuration" "faire_redis_command_start_latency" {
  metric_name       = "faire.redis.command.start_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_key_size
  id = "faire.redis.key_size"
}

resource "datadog_metric_tag_configuration" "faire_redis_key_size" {
  metric_name       = "faire.redis.key_size"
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
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_operation_cumulative_duration
  id = "faire.redis.operation.cumulative_duration"
}

resource "datadog_metric_tag_configuration" "faire_redis_operation_cumulative_duration" {
  metric_name       = "faire.redis.operation.cumulative_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
    "resource_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_set_with_pipeline_entries
  id = "faire.redis.set_with_pipeline_entries"
}

resource "datadog_metric_tag_configuration" "faire_redis_set_with_pipeline_entries" {
  metric_name       = "faire.redis.set_with_pipeline_entries"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_value_size
  id = "faire.redis.value_size"
}

resource "datadog_metric_tag_configuration" "faire_redis_value_size" {
  metric_name       = "faire.redis.value_size"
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
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_only_cache_client_get_latency
  id = "faire.redis_only_cache.client.get.latency"
}

resource "datadog_metric_tag_configuration" "faire_redis_only_cache_client_get_latency" {
  metric_name       = "faire.redis_only_cache.client.get.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_redis_only_cache_client_mget_latency
  id = "faire.redis_only_cache.client.mget.latency"
}

resource "datadog_metric_tag_configuration" "faire_redis_only_cache_client_mget_latency" {
  metric_name       = "faire.redis_only_cache.client.mget.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_scylla_offline_feature_store_query
  id = "faire.scylla.offline.feature.store.query"
}

resource "datadog_metric_tag_configuration" "faire_scylla_offline_feature_store_query" {
  metric_name       = "faire.scylla.offline.feature.store.query"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_scylla_realtime_feature_store_query
  id = "faire.scylla.realtime.feature.store.query"
}

resource "datadog_metric_tag_configuration" "faire_scylla_realtime_feature_store_query" {
  metric_name       = "faire.scylla.realtime.feature.store.query"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_scylladb_nodes_cql_messages
  id = "faire.scylladb.nodes.cql_messages"
}

resource "datadog_metric_tag_configuration" "faire_scylladb_nodes_cql_messages" {
  metric_name       = "faire.scylladb.nodes.cql_messages"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.lettuce_command_completion
  id = "lettuce.command.completion"
}

resource "datadog_metric_tag_configuration" "lettuce_command_completion" {
  metric_name       = "lettuce.command.completion"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
    "remote",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache
  id = "faire.wire_cache"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache" {
  metric_name       = "faire.wire_cache"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_shadow_encode_latency
  id = "faire.wire_cache.shadow_encode.latency"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_shadow_encode_latency" {
  metric_name       = "faire.wire_cache.shadow_encode.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_encode_latency
  id = "faire.wire_cache.encode.latency"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_encode_latency" {
  metric_name       = "faire.wire_cache.encode.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_compress_latency
  id = "faire.wire_cache.compress.latency"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_compress_latency" {
  metric_name       = "faire.wire_cache.compress.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_compression_discarded_input_size
  id = "faire.wire_cache.compression.discarded_input_size"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_compression_discarded_input_size" {
  metric_name       = "faire.wire_cache.compression.discarded_input_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_decode_latency
  id = "faire.wire_cache.decode.latency"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_decode_latency" {
  metric_name       = "faire.wire_cache.decode.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_deserialize_latency
  id = "faire.wire_cache.deserialize.latency"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_deserialize_latency" {
  metric_name       = "faire.wire_cache.deserialize.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_decompress_latency
  id = "faire.wire_cache.decompress.latency"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_decompress_latency" {
  metric_name       = "faire.wire_cache.decompress.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_refresh_duration
  id = "faire.wire_cache.refresh.duration"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_refresh_duration" {
  metric_name       = "faire.wire_cache.refresh.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}
