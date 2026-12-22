locals {
  # Disk Monitor Variables
  disk_threshold         = 0.8
  disk_threshold_percent = local.disk_threshold * 100
  disk_title             = "CockroachDB - {{cluster}} in {{region}} - Disk usage above ${local.disk_threshold_percent}%"

  # CPU Monitor Variables
  cpu_threshold         = 0.8
  cpu_threshold_percent = local.cpu_threshold * 100
  cpu_title             = "CockroachDB - {{cluster}} in {{region}} - CPU usage above ${local.cpu_threshold_percent}%"

  # Memory Monitor Variables
  memory_threshold         = 0.9
  memory_threshold_percent = local.memory_threshold * 100
  memory_title             = "CockroachDB - {{cluster}} in {{region}} - Memory usage above ${local.memory_threshold_percent}%"

  # Node Flapping Monitor Variables
  flapping_window    = "15m" # Time window to evaluate restart count
  flapping_threshold = 2     # Alert when > 2 restart (3+ restarts) in flapping_window
  flapping_title     = "CockroachDB - Node {{node}} in {{cluster}} in {{region}} - Node flapping detected"
}

resource "datadog_monitor" "cockroachdb_disk_usage" {
  name = local.disk_title
  type = "query alert"

  message = <<EOT
${module.cockroachdb_disk_usage.message}

${local.disclaimer}
EOT

  query = <<EOT
avg(last_5m):sum:crdb_dedicated.capacity.used{*} by {cluster,region} / sum:crdb_dedicated.capacity{*} by {cluster,region} > ${local.disk_threshold}
EOT

  monitor_thresholds {
    critical = local.disk_threshold
  }

  new_group_delay = 600
  notify_no_data  = false

  tags = module.service.tags
}

module "cockroachdb_disk_usage" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title = local.disk_title

  pod                          = module.common_local_vars.pods.performance_insights
  product_area                 = module.common_local_vars.product_areas.cockroachdb
  idempotence_key              = "cockroachdb-disk-usage-{{cluster}}"
  priority                     = "P1"
  labels                       = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title    = true
  jira_description_wiki_markup = <<-EOT
Disk usage is {{eval "value*100"}}% for {{cluster}} CockroachDB cluster in the {{region}} region.

Disk usage over ~95% will cause a full outage.

* Investigate the trend over the past month on the Per-node Storage Used graph on the [CockroachDB Dedicated Overview|https://faire.datadoghq.com/dashboard/3h5-p3y-iaf/cooler-cockroachdb-dedicated-overview?tpl_var_Cluster%5B0%5D={{cluster}}&tpl_var_region%5B0%5D={{region}}] dashboard for {{cluster}} cluster in the {{region}} region.

* If the usage is increasing sharply, check if there is any backfill running and pause them first.

* If the increased usage is caused by an expected organic growth in data, then follow the runbook [Scaling CockroachDB|https://www.notion.so/faire/Scaling-CockroachDB-2b76ebb4a40545e292a7633f935c0c15?source=copy_link#1a02efb5c25a80179682c896d1ff47a0] to increase disk space.

**Please, also note that once you scale the storage up, downscaling it is not supported by CockroachDB. Seek advice if unsure.**

${local.disclaimer}
EOT
}

resource "datadog_monitor" "cockroachdb_cpu_usage" {
  name = local.cpu_title
  type = "query alert"

  message = <<EOT
${module.cockroachdb_cpu_usage.message}

${local.disclaimer}
EOT

  query = <<EOT
avg(last_15m):avg:crdb_dedicated.sys.cpu.combined.percent.normalized{!cluster:prerelease-shared, !cluster:staging-shared} by {region,cluster} > ${local.cpu_threshold}
EOT

  monitor_thresholds {
    critical          = local.cpu_threshold
    critical_recovery = 0.7
  }

  new_group_delay = 300
  notify_no_data  = false

  tags = module.service.tags
}

module "cockroachdb_cpu_usage" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title = local.cpu_title

  pod                          = module.common_local_vars.pods.performance_insights
  product_area                 = module.common_local_vars.product_areas.cockroachdb
  idempotence_key              = "cockroachdb-cpu-usage-{{cluster}}"
  priority                     = "P2"
  labels                       = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title    = true
  jira_description_wiki_markup = <<-EOT
CPU usage is {{eval "value*100"}}% for {{cluster}} CockroachDB cluster in the {{region}} region.

High CPU usage can lead to:
* Query performance degradation
* Increased latency for user-facing requests

Investigation steps:

* Check the CPU Usage graph on the [CockroachDB Dedicated Overview|https://faire.datadoghq.com/dashboard/3h5-p3y-iaf/cooler-cockroachdb-dedicated-overview?tpl_var_Cluster%5B0%5D={{cluster}}&tpl_var_region%5B0%5D={{region}}] dashboard for {{cluster}} cluster in the {{region}} region.

* Identify if there are expensive queries running using the CockroachDB Console's SQL Activity page.

* If the CPU usage is caused by a specific workload spike, consider:
  1. Optimizing the queries causing high CPU
  2. Adding indexes to improve query performance
  3. Scaling the cluster if this is expected organic growth

* If the high CPU is sustained and not caused by a temporary spike, follow the runbook [Scaling CockroachDB|https://www.notion.so/faire/Scaling-CockroachDB-2b76ebb4a40545e292a7633f935c0c15] to add more nodes or increase node compute capacity.

* For services with dedicated clusters: If immediate action is required, notify the service oncall team that owns this cluster.

${local.disclaimer}
EOT
}

resource "datadog_monitor" "cockroachdb_memory_usage" {
  name = local.memory_title
  type = "query alert"

  message = <<EOT
${module.cockroachdb_memory_usage.message}

${local.disclaimer}
EOT

  query = <<EOT
avg(last_5m):(avg:crdb_dedicated.sys.rss{*} by {cluster,region} / avg:crdb_dedicated.sys.totalmem{*} by {cluster,region}) > ${local.memory_threshold}
EOT

  monitor_thresholds {
    critical          = local.memory_threshold
    critical_recovery = 0.85
  }

  new_group_delay = 300
  notify_no_data  = false

  tags = module.service.tags
}

module "cockroachdb_memory_usage" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title = local.memory_title

  pod                          = module.common_local_vars.pods.performance_insights
  product_area                 = module.common_local_vars.product_areas.cockroachdb
  idempotence_key              = "cockroachdb-memory-usage-{{cluster}}"
  priority                     = "P1"
  labels                       = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title    = true
  jira_description_wiki_markup = <<-EOT
Memory usage is {{eval "value*100"}}% for {{cluster}} CockroachDB cluster in the {{region}} region.

High memory usage can lead to:
* Out of Memory (OOM) errors causing node failures
* Degraded performance as the system struggles with memory pressure

Investigation steps:

* Check the Memory Usage graph on the [CockroachDB Dedicated Overview|https://faire.datadoghq.com/dashboard/3h5-p3y-iaf/cooler-cockroachdb-dedicated-overview?tpl_var_Cluster%5B0%5D={{cluster}}&tpl_var_region%5B0%5D={{region}}] dashboard for {{cluster}} cluster in the {{region}} region.

* Identify memory usage patterns by node - check if this is affecting all nodes or specific ones.

* Review the SQL Activity in the CockroachDB Console to identify:
  1. Long-running queries that may be consuming excessive memory
  2. Queries with large result sets or complex joins
  3. Concurrent query load that may be accumulating memory usage

* Check for recent changes:
  1. New workloads or increased query volume
  2. Schema changes that might affect query plans
  3. Backfills or data imports in progress

* If memory usage is caused by a temporary workload spike:
  1. Consider pausing non-critical batch jobs or backfills
  2. Optimize problematic queries identified above
  3. Add appropriate indexes to reduce memory-intensive operations

* If memory usage is sustained and caused by organic growth:
  1. Follow the runbook [Scaling CockroachDB|https://www.notion.so/faire/Scaling-CockroachDB-2b76ebb4a40545e292a7633f935c0c15] to increase node memory capacity or add more nodes to distribute the load
  2. Review and optimize high-memory queries and workloads

* Monitor the Memory graph closely - if usage approaches 95%, take immediate action to prevent OOM-related outages.

* For services with dedicated clusters: If immediate action is required or the situation is critical, notify the service oncall team that owns this cluster.

${local.disclaimer}
EOT
}

resource "datadog_monitor" "cockroachdb_node_flapping" {
  name = local.flapping_title
  type = "query alert"

  message = <<EOT
${module.cockroachdb_node_flapping.message}

${local.disclaimer}
EOT

  # Query Explanation:
  # 1. crdb_dedicated.sys.uptime{*} by {node,cluster,region} - Gets uptime metric per node
  # 2. .fill(last).rollup(min, 60) - Fill gaps and aggregate to 1-min intervals
  # 3. diff(...) - Calculate change between consecutive values
  #    - Normal operation: uptime increases → positive diff
  #    - Node restart: uptime resets to 0 → large negative diff
  # 4. clamp_max(..., 0) - Cap positive values at 0 (zeros out normal operation)
  # 5. clamp_min(..., -1) - Cap negative values at -1 (normalize all restarts to -1)
  # 6. abs(...) - Convert -1 to 1 (each restart = 1, normal operation = 0)
  # 7. sum(last_${local.flapping_window}) - Total restart count over evaluation window
  # 8. > ${local.flapping_threshold} - Alert if restart count exceeds threshold (flapping detected)

  query = <<EOT
sum(last_${local.flapping_window}):
  abs(
    clamp_min(
      clamp_max(
        diff(
          min:crdb_dedicated.sys.uptime{*} by {node,cluster,region}.fill(last).rollup(min, 60)
        ), 0
      ), -1
    )
  ) > ${local.flapping_threshold}
EOT

  monitor_thresholds {
    critical = local.flapping_threshold
  }

  new_group_delay = 600
  notify_no_data  = false

  tags = module.service.tags
}

module "cockroachdb_node_flapping" {
  source  = "spacelift.io/faire/datadog_jira_monitor_message/default"
  version = "1.1.0"

  title = local.flapping_title

  pod                          = module.common_local_vars.pods.performance_insights
  product_area                 = module.common_local_vars.product_areas.cockroachdb
  idempotence_key              = "cockroachdb-node-flapping-{{cluster}}-{{region}}-{{node}}"
  priority                     = "P1"
  labels                       = ["dd-bug-monitor-ticket"]
  deduplicate_open_by_title    = true
  jira_description_wiki_markup = <<-EOT
Node {{node}} flapping detected for {{cluster}} CockroachDB cluster in the {{region}} region. {{value}} restarts observed in the last ${local.flapping_window}.

* Check the Uptime by Node graph on the [CockroachDB Dedicated Overview|https://faire.datadoghq.com/dashboard/3h5-p3y-iaf/cooler-cockroachdb-dedicated-overview?tpl_var_Cluster%5B0%5D={{cluster}}&tpl_var_region%5B0%5D={{region}}] dashboard.

* Review CockroachDB logs in the Console for node {{node}} to identify the root cause (OOM errors, disk exhaustion, network issues, or software bugs).

* Check for recent cluster configuration updates, version upgrades, or workload changes.

* If caused by resource limits, follow the runbook [Scaling CockroachDB|https://www.notion.so/faire/Scaling-CockroachDB-2b76ebb4a40545e292a7633f935c0c15] to increase node capacity and review memory/disk monitors for correlation.

* If caused by software issues, contact Cockroach Labs support or consider rolling back recent configuration changes.

* Monitor node stability after remediation.

${local.disclaimer}
EOT
}
