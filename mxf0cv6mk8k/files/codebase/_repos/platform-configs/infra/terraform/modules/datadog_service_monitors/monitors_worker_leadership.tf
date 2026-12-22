locals {
  mitigate_leadership_issues_sop = <<EOF
Check [logs](https://faire.datadoghq.com/logs?query=env%3Aproduction%20region%3A${local.region}%20service%3A${local.worker_service_name}%20%40lease.name%3Aworker-leader-election&cols=host%2Cservice&index=&messageDisplay=inline&stream_sort=time%2Cdesc&from_ts={{eval "last_triggered_at_epoch-30*60*1000"}}&to_ts={{last_triggered_at_epoch}}&live=false) to see if there are persistent issues with Redis leadership election.

To mitigate: go to [Argo Rollouts](https://${local.argo_domain}/rollouts/rollout/default/${local.worker_service_name}) and click the "RESTART PODS" button to trigger a roll of the service.
EOF

  run_missed_tasks_sop = <<EOF
If you determine that there was no leader for some time, you should determine which scheduled cron tasks were missed and make sure they are run manually. Follow this [runbook](https://www.notion.so/faire/Query-and-notify-missed-tasks-cron-jobs-1de1573a09bd49de9a788a1dd9ecae05).

For backend, tasks can be run manually using [the tasks page in the admin panel](https://www.faire.com/admin2/eng/tasks).
EOF
}

resource "datadog_monitor" "no_leader" {
  name = "[${module.common_local_vars.region_title}] No worker leader detected"
  type = "query alert"

  message = <<EOF
There has been no leader on this service in region ${local.region} for at least 10 minutes. This means that scheduled tasks with the WORKER_LEADER execution strategy will not be run.

${local.mitigate_leadership_issues_sop}

${local.run_missed_tasks_sop}
${lookup(local.extra_messages, "no_leader", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  # `by {region}` ensures the service is actually using tasks before looking for this heartbeat.
  query = "max(last_10m):default_zero(sum:faire.cluster.is_leader{env:${var.environment},region:${local.region},service:${local.worker_service_name}} by {region}.fill(last, 60)) < 1"

  include_tags    = true
  new_group_delay = 900

  # Do not autoresolve in 10m, keep paging up to 24h.
  on_missing_data          = "default"
  group_retention_duration = "24h"

  monitor_thresholds {
    critical = "1"
  }

  tags = local.tags
}

resource "datadog_monitor" "multiple_leaders" {
  name = "[${module.common_local_vars.region_title}] Multiple worker leaders detected"
  type = "query alert"

  message = <<EOF
There have been multiple leaders on this service in region ${local.region} for at least 10 minutes. There should only be one leader at a time. This means that scheduled tasks with the WORKER_LEADER execution strategy will be run multiple times.

${local.mitigate_leadership_issues_sop}
${lookup(local.extra_messages, "multiple_leaders", "")}
${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "min(last_10m):default_zero(sum:faire.cluster.is_leader{env:${var.environment},region:${local.region},service:${local.worker_service_name}}.fill(last, 60)) > 1"

  include_tags = true

  monitor_thresholds {
    critical = "1"
  }

  tags = local.tags
}
