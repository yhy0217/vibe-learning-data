resource "datadog_monitor" "redis_cpu_high" {
  name    = "[${module.common_local_vars.region_title}] High CPU utilization on Redis cluster {{replication_group.name}}"
  type    = "query alert"
  message = <<EOF
Redis cluster {{replication_group.name}} in region ${local.region} has high engine CPU utilization. Command performance is degraded; the cluster is underscaled.

**Required action (do not dismiss):**
- **Do not close this alert because CPU briefly spiked and recovered.** A spike above threshold means the cluster does not have enough capacity headroom. The correct action is to **add node groups** (horizontal scale) before load grows further.
- Even if the graph looks fine when you open the page, treat this as a capacity incident — investigate root cause **and** plan/add capacity.

Investigate on the [Redis dashboard](https://faire.datadoghq.com/dashboard/teq-m3f-f4e/redis?tpl_var_Environment=production&tpl_var_region=${local.region}&tpl_var_Cluster={{replication_group.name}}&tpl_var_RedisInstance={{replication_group.name}}%2A&tpl_var_service-group=${local.name}), particularly engine CPU and command volume metrics.

Redis APM: https://faire.datadoghq.com/services?query=type%3Acache%20&env=${var.environment}&fromUser=true&hostGroup=${local.region}&lens=Performance

Horizontal scaling runbook: https://www.notion.so/faire/Redis-Horizontal-Scaling-0311b5736f374e52a7ad30146e820a3e

You can adjust this threshold [in terraform code for your service](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}).

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "avg(last_10m):max:aws.elasticache.engine_cpuutilization{environment:${var.environment},region:${local.region},redis_group:${local.name}} by {replication_group} > ${var.redis_cpu_threshold}"

  include_tags   = true
  notify_no_data = false

  monitor_thresholds {
    critical = var.redis_cpu_threshold
  }

  tags = local.tags
}

resource "datadog_monitor" "redis_memory_high" {
  name    = "[${module.common_local_vars.region_title}] High memory usage on Redis cluster {{replication_group.name}}"
  type    = "query alert"
  message = <<EOF
Redis cluster {{replication_group.name}} in region ${local.region} has high database memory usage. This means the cluster is almost out of memory, and will likely start evicting keys soon.

To mitigate this, add additional node groups to the cluster to expand capacity — **proceed when engine CPU is below 70%**, see Runbook: https://www.notion.so/faire/Redis-Horizontal-Scaling-0311b5736f374e52a7ad30146e820a3e

After you have mitigated the issue, you should try to find the cause of the additional memory usage. A good place to start is the Redis dashboard, particularly the "Sum Key Size" and "Sum Value Size" metrics to see what entries were being written at the time of the memory increase: https://faire.datadoghq.com/dashboard/teq-m3f-f4e/redis?tpl_var_Environment=production&tpl_var_region=${local.region}&tpl_var_Cluster={{replication_group.name}}&tpl_var_RedisInstance={{replication_group.name}}%2A&tpl_var_service-group=${local.name}

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "avg(last_10m):max:aws.elasticache.database_memory_usage_percentage{environment:${module.common_local_vars.environment},region:${local.region},redis_group:${local.name}} by {replication_group} > ${var.redis_memory_threshold}"

  include_tags   = true
  notify_no_data = false

  monitor_thresholds {
    critical = var.redis_memory_threshold
  }

  tags = local.tags
}

resource "datadog_monitor" "redis_network_exceptions" {
  name    = "[${module.common_local_vars.region_title}] Redis cluster {{replication_group.name}} has a high number of network exceptions"
  type    = "query alert"
  message = <<EOF
Redis cluster {{replication_group.name}} in region ${local.region} has a high number of network exceptions. This means the affected node(s) are dropping packets. This will degrade client performance, and possibly lead to catastrophic failure for the cluster.

Use the [Redis dashboard](https://faire.datadoghq.com/dashboard/teq-m3f-f4e/redis) to investigate the issue:
- Are the exceptions coming from many nodes, or just a few?
- Was there sudden increase in bandwidth usage, or was it gradual?
- Is there a corresponding increase in commands?

Another place to investigate is the [Nexus dashboard](https://faire.datadoghq.com/dashboard/u2r-gm2-eq6/nexus). Nexus uses Redis pub/sub, and commands are sharded by channel. If there is a large number of meesages published on a single channel, it will increase the network bandwidth usage on the corresponding node.

To mitigate this, you have two possible options:
- Add additional node groups to the cluster to expand the capacity. Runbook: https://www.notion.so/faire/Redis-Horizontal-Scaling-0311b5736f374e52a7ad30146e820a3e. This will likely only help if the issue is spread across all the nodes.
- Create a new cluster with a node type that has more bandwidth. Runbook: https://www.notion.so/faire/Replacing-a-Redis-Cluster-909a47629fb44e8dad98721c7f35a43b

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "avg(last_1h):max:aws.elasticache.network_bandwidth_in_allowance_exceeded{region:${local.region},redis_group:${local.name},environment:${module.common_local_vars.environment}} by {replication_group} + max:aws.elasticache.network_bandwidth_out_allowance_exceeded{region:${local.region},redis_group:${local.name},environment:${module.common_local_vars.environment}} by {replication_group} + max:aws.elasticache.network_packets_per_second_allowance_exceeded{region:${local.region},redis_group:${local.name},environment:${module.common_local_vars.environment}} by {replication_group} > ${var.redis_network_exceptions_threshold}"

  include_tags   = true
  notify_no_data = false

  monitor_thresholds {
    critical          = var.redis_network_exceptions_threshold
    critical_recovery = (var.redis_network_exceptions_threshold / 2)
  }

  tags = local.tags
}
