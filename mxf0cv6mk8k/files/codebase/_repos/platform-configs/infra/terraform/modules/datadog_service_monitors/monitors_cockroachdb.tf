# This monitor pages a respective service on-call when CockroachDB disk usage goes above 85%.
#
# Prior to this, a Jira ticket is assigned to Performance and Insights pod when the usage is above 80%,
# see also:
# - infra/terraform/platform/datadog-monitors/datastores/monitors_cockroachdb.tf

locals {
  threshold         = 0.85
  threshold_percent = local.threshold * 100
}

resource "datadog_monitor" "cockroachdb_disk_usage_pagerduty" {
  count = var.cockroach_cluster_name != null ? 1 : 0

  name = "CockroachDB - ${var.cockroach_cluster_name} in {{region}} - Disk usage above ${local.threshold_percent}%"
  type = "query alert"

  message = <<-EOT
Disk usage is {{eval "value*100"}}% for ${var.cockroach_cluster_name} CockroachDB cluster in the {{region}} region.

Disk usage over ~95% will cause a full outage.

* Investigate the trend over the past month on the Per-node Storage Used graph on the [CockroachDB Dedicated Overview](https://faire.datadoghq.com/dashboard/3h5-p3y-iaf/cooler-cockroachdb-dedicated-overview?tpl_var_Cluster%5B0%5D=${var.cockroach_cluster_name}&tpl_var_region%5B0%5D={{region}}) dashboard for ${var.cockroach_cluster_name} cluster in the {{region}} region.

* If the usage is increasing sharply, check if there is any backfill running and pause them first.

* If the increased usage is caused by an expected organic growth in data, then follow the runbook [Scaling CockroachDB](https://www.notion.so/faire/Scaling-CockroachDB-2b76ebb4a40545e292a7633f935c0c15?source=copy_link#1a02efb5c25a80179682c896d1ff47a0) to increase disk space.

**Please, also note that once you scale the storage up, downscaling it is not supported by CockroachDB, so don't go overboard.**

${local.disclaimer}
Notify: ${local.notify_target}
EOT

  query = <<EOT
avg(last_5m):
  sum:crdb_dedicated.capacity.used{cluster:${var.cockroach_cluster_name}} by {region}
  /
  sum:crdb_dedicated.capacity{cluster:${var.cockroach_cluster_name}} by {region}
> ${local.threshold}
EOT

  monitor_thresholds {
    critical = local.threshold
  }

  new_group_delay = 600
  notify_no_data  = false

  tags = local.tags
}
