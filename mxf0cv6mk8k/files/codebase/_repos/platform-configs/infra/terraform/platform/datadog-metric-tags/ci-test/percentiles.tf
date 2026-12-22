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

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_affected_test_class_count" {
  metric_name         = "testing.test_distribution.scheduler.affected_test_class_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_affected_test_class_pct" {
  metric_name         = "testing.test_distribution.scheduler.affected_test_class_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_affected_test_unit_count" {
  metric_name         = "testing.test_distribution.scheduler.affected_test_unit_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_affected_test_unit_pct" {
  metric_name         = "testing.test_distribution.scheduler.affected_test_unit_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_all_flaky_test_unit_count" {
  metric_name         = "testing.test_distribution.scheduler.all_flaky_test_unit_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_all_flaky_test_unit_pct" {
  metric_name         = "testing.test_distribution.scheduler.all_flaky_test_unit_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_all_sequential_test_execution_time" {
  metric_name         = "testing.test_distribution.scheduler.all_sequential_test_execution_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_all_test_class_count" {
  metric_name         = "testing.test_distribution.scheduler.all_test_class_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_all_test_unit_count" {
  metric_name         = "testing.test_distribution.scheduler.all_test_unit_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_avoided_test_class_count" {
  metric_name         = "testing.test_distribution.scheduler.avoided_test_class_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_avoided_test_class_pct" {
  metric_name         = "testing.test_distribution.scheduler.avoided_test_class_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_avoided_test_unit_count" {
  metric_name         = "testing.test_distribution.scheduler.avoided_test_unit_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_avoided_test_unit_pct" {
  metric_name         = "testing.test_distribution.scheduler.avoided_test_unit_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_compilation_wall_time" {
  metric_name         = "testing.test_distribution.scheduler.compilation_wall_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_infra_overhead_wall_time" {
  metric_name         = "testing.test_distribution.scheduler.infra_overhead_wall_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_infra_overhead_wall_time_pct" {
  metric_name         = "testing.test_distribution.scheduler.infra_overhead_wall_time_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_session_wall_time" {
  metric_name         = "testing.test_distribution.scheduler.session_wall_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = concat(["fail_fast"], local.testing_scheduler_base_tags)
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_tail_end_latency" {
  metric_name         = "testing.test_distribution.scheduler.tail_end_latency"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_theoretically_minimum_session_wall_time" {
  metric_name         = "testing.test_distribution.scheduler.theoretically_minimum_session_wall_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_scheduler_base_tags
  include_percentiles = true
}

# buildbuddy-cache-proxy gRPC latency histograms.
#
# These OpenTelemetry / go-grpc-prometheus latency distributions are scraped per
# replica, and on the cache-proxy the only tag distinguishing replicas is
# `persistentvolumeclaim` (pod_name is not attached) — a ~10x cardinality
# multiplier with no value, since all replicas front the same upstream cache.
# `buildbuddy_oci_excluded_tags` already excludes `persistentvolumeclaim` (and
# other infra-noise tags) from indexing, so the sketches aggregate across
# replicas while ingestion (and the per-replica pebble/disk gauges, which keep
# the PVC tag) is untouched.
#
# The two OpenTelemetry `rpc_*_duration_milliseconds` distributions additionally
# exclude `rpc_method`/`rpc_service` (the ~20x~9 dominant cardinality multiplier
# on this family). This reduction is done HERE, at the indexing layer, rather
# than via the Agent's `exclude_labels`: these are cumulative Prometheus
# histograms whose buckets are turned into monotonic-delta distributions per
# label context at scrape time, so dropping a stream-identity label at the Agent
# would make the per-method bucket streams clobber each other instead of
# summing, corrupting the distribution. Metrics without Limits keeps
# full-fidelity per-stream ingestion (deltas compute correctly) and only
# aggregates the indexed/billed view, which is what the cost dashboard measures.
# `grpc_server_handling_seconds` is left untouched: it uses
# `grpc_method`/`grpc_service` and keeps its per-method split.
#
# Percentiles are enabled here: `histogram_buckets_as_distributions = true` on
# the scrape already pays the per-bucket cost, but without percentile
# aggregations p50/p95/p99 are not queryable — so this turns on the only thing
# that makes these distributions useful for latency. Bucket-precision applies.
resource "datadog_metric_tag_configuration" "buildbuddy_cache_proxy_rpc_client_duration_milliseconds" {
  metric_name         = "buildbuddy_cache_proxy.rpc_client_duration_milliseconds"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = setunion(local.buildbuddy_oci_excluded_tags, ["rpc_method", "rpc_service"])
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "buildbuddy_cache_proxy_rpc_server_duration_milliseconds" {
  metric_name         = "buildbuddy_cache_proxy.rpc_server_duration_milliseconds"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = setunion(local.buildbuddy_oci_excluded_tags, ["rpc_method", "rpc_service"])
  include_percentiles = true
}

resource "datadog_metric_tag_configuration" "buildbuddy_cache_proxy_grpc_server_handling_seconds" {
  metric_name         = "buildbuddy_cache_proxy.grpc_server_handling_seconds"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.buildbuddy_oci_excluded_tags
  include_percentiles = true
}

# instance-type is excluded here (unlike the shared buildbuddy_oci_excluded_tags
# default, which keeps it) because it is the dominant cardinality driver on this
# metric (~30 values) and is not meaningful for per-stage queue-wait analysis.
# Dropping it keeps percentile aggregations affordable. Other action-timing
# metrics deliberately retain instance-type.
resource "datadog_metric_tag_configuration" "buildbuddy_remote_execution_executed_action_metadata_durations_usec" {
  metric_name         = "buildbuddy_remote_execution_executed_action_metadata_durations_usec"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = setunion(local.buildbuddy_oci_excluded_tags, ["instance-type"])
  include_percentiles = true
}
