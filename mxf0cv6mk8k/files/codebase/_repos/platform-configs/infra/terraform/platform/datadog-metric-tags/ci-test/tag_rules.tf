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

resource "datadog_metric_tag_configuration" "buildbuddy_remote_execution_count" {
  metric_name       = "buildbuddy_remote_execution_count.count"
  metric_type       = "count"
  exclude_tags_mode = true
  tags              = local.buildbuddy_oci_excluded_tags
}

resource "datadog_metric_tag_configuration" "buildbuddy_remote_execution_queue_length" {
  metric_name       = "buildbuddy_remote_execution_queue_length"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.buildbuddy_oci_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildbuddy_remote_execution_tasks_executing" {
  metric_name       = "buildbuddy_remote_execution_tasks_executing"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.buildbuddy_oci_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_connected_agents_count" {
  metric_name       = "buildkite.queue.connected_agents_count"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_running_jobs_count" {
  metric_name       = "buildkite.queue.running_jobs_count"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_waiting_jobs_count" {
  metric_name       = "buildkite.queue.waiting_jobs_count"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_jobs_passed_count" {
  metric_name       = "buildkite.queue.jobs_passed_count"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_jobs_failed_count" {
  metric_name       = "buildkite.queue.jobs_failed_count"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_wait_time_sec_min" {
  metric_name       = "buildkite.queue.wait_time_sec.min"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_wait_time_sec_p50" {
  metric_name       = "buildkite.queue.wait_time_sec.p50"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_wait_time_sec_p95" {
  metric_name       = "buildkite.queue.wait_time_sec.p95"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "buildkite_queue_wait_time_sec_max" {
  metric_name       = "buildkite.queue.wait_time_sec.max"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "sandbox_client_wait_sandbox_duration_bucket" {
  metric_name       = "sandbox_client_wait_sandbox_duration.bucket"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "sandbox_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "test_metric_ingestion_dedupe_negative" {
  metric_name       = "test.metric_ingestion.dedupe.negative"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "monitor_test",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "test_metric_ingestion_dedupe_positive" {
  metric_name       = "test.metric_ingestion.dedupe.positive"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "env",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_all_status" {
  metric_name       = "testing.test_distribution.scheduler.all_status"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = concat(local.testing_scheduler_base_tags, ["status"])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_failed_test_marked_avoidable_dryrun_rules" {
  metric_name       = "testing.test_distribution.scheduler.failed_test_marked_avoidable_dryrun_rules"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "env",
    "gradle_project_path",
    "job_type",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_flaky_test_unit_count" {
  metric_name         = "testing.test_distribution.scheduler.flaky_test_unit_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_gradle_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_flaky_test_unit_pct" {
  metric_name         = "testing.test_distribution.scheduler.flaky_test_unit_pct"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_gradle_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_sequential_test_execution_time" {
  metric_name         = "testing.test_distribution.scheduler.sequential_test_execution_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = concat(["avoidablebyactiverules", "avoidablebydryrunrules"], local.testing_gradle_base_tags, ["job_type", "status"])
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_status" {
  metric_name       = "testing.test_distribution.scheduler.status"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = concat(local.testing_gradle_base_tags, ["status"])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_test_avoidance_expected_runtime" {
  metric_name         = "testing.test_distribution.scheduler.test_avoidance_expected_runtime"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = concat(local.testing_gradle_base_tags, ["job_type"])
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_test_class_count" {
  metric_name         = "testing.test_distribution.scheduler.test_class_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_gradle_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_scheduler_test_unit_count" {
  metric_name         = "testing.test_distribution.scheduler.test_unit_count"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_gradle_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_worker_active_thread_count_after_all_tests" {
  metric_name         = "testing.test_distribution.worker.active_thread_count_after_all_tests"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_worker_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_worker_get_test_runtime_classpath_time" {
  metric_name         = "testing.test_distribution.worker.get_test_runtime_classpath_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_worker_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_worker_heap_dump_generation_time" {
  metric_name         = "testing.test_distribution.worker.heap_dump_generation_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_worker_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "testing_test_distribution_worker_test_executor_restart_time" {
  metric_name         = "testing.test_distribution.worker.test_executor_restart_time"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.testing_worker_base_tags
  include_percentiles = false
}

resource "datadog_metric_tag_configuration" "ci_bazel_test_duration_seconds" {
  metric_name       = "ci.bazel.test.duration_seconds"
  metric_type       = "distribution"
  exclude_tags_mode = false
  tags = [
    "bazel_test_size",
    "branch",
    "cluster_name",
    "target",
    "timeout_seconds",
  ]
  include_percentiles = false
}

# ci.bazel.test.duration_seconds was re-emitted as a gauge under this new name
# because Datadog does not support reusing a metric name across types; the
# distribution config above stays until its data ages out of retention.
resource "datadog_metric_tag_configuration" "ci_bazel_test_max_duration_seconds" {
  metric_name       = "ci.bazel.test.max_duration_seconds"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "bazel_test_size",
    "cluster_name",
    "pipeline_type",
    "target",
    "timeout_seconds",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

resource "datadog_metric_tag_configuration" "ci_bazel_test_timeout_utilization" {
  metric_name       = "ci.bazel.test.timeout_utilization"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = [
    "bazel_test_size",
    "cluster_name",
    "pipeline_type",
    "target",
    "timeout_seconds",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}
