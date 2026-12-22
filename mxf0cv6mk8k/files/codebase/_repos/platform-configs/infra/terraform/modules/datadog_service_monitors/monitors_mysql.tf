resource "datadog_monitor" "mysql_writer_cpu" {
  name = "[${module.common_local_vars.region_title}] MySQL writer CPU is High"
  type = "query alert"

  message = <<EOF
MySQL has high CPU usage on the writer instance in region ${local.region} for ${local.name}.
This typically means your service is scaling poorly and query performance is degraded.

Take one of the following actions:
1. Find the source of the additional query load and try to reduce it. If it is a sudden increase, please also check if there is any backfila backfill or Goose DB migration running.
2. Scale up your database instance (page Platform oncall to help with this), especially if your service is on the synchronous path for user-facing requests.
3. Adjust the [threshold for this monitor in Terraform](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.name}) so it isn't noisy.

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "avg(last_15m):max:aws.rds.cpuutilization{environment:${var.environment},region:${local.region},service:${local.name},role:writer,!dbclusteridentifier:*-binlog-replica-*} > ${var.mysql_cpu_threshold}"

  monitor_thresholds {
    critical = var.mysql_cpu_threshold
  }

  notify_no_data = false

  tags = local.tags
}

resource "datadog_monitor" "mysql_table_not_exists" {
  name = "[${module.common_local_vars.region_title}] Some table doesn't exist"
  type = "log alert"

  message = <<EOF
This is a serious issue that requires immediate attention. The running code expects a MySQL table to exist but it does not exist.

Look at the stacktrace in the logs. Search for "caused by" to find the cause (i.e. which table is missing). Then search the stacktrace:

* If it contains `callPrimary`, it is more likely caused by bad code. Roll back if there is a new deployment. If errors continue, verify if the table exists in DB.
* Check for recent database migrations, has someone dropped a column that the running code expects to exist?
* If it contains `callReplica`, we may be experiencing a rare Aurora replication bug. Page Platform oncall for assistance. They should go to AWS Console (check the region), find the DB cluster, restart all *readers* one by one (make sure it becomes ready before moving on to the next) until errors stop.

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "logs(\"table \\\"doesn't exist\\\" status:error env:${var.environment} @error.kind:org.hibernate.exception.SQLGrammarException service:(${local.web_service_name} OR ${local.worker_service_name}) region:${local.region}\").index(\"*\").rollup(\"count\").last(\"1h\") > 10"

  include_tags   = true
  notify_no_data = false

  monitor_thresholds {
    critical = 10
  }

  tags = local.tags
}
