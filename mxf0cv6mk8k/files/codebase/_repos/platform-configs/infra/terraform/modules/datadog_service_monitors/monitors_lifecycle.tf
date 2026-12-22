resource "datadog_monitor" "service_startup_failure" {
  name = "[${module.common_local_vars.region_title}] ${local.name} can not start up"
  type = "log alert"

  message = <<EOF
Look at the log message triggered and messages "in context" around the message.

This error happens when canary pods fail to start. This is **blocking deploys** for ${local.name} from rolling out to production.

See upper right button: https://docs.datadoghq.com/logs/explorer/side_panel/

![datadog-docs-link](https://datadog-docs.imgix.net/images/logs/explorer/side_panel/overview.aac9bcacdb3bbc4651a75d06b0341805.png?fit=max&auto=format&w=512)

Check [error log message](https://faire.datadoghq.com/logs?query=env%3Aproduction%20service%3A%28${local.web_service_name}%20OR%20${local.worker_service_name}%29%20%28%22Exception%20in%20thread%20%5C%22main%5C%22%20com.google.inject.CreationException%3A%20Unable%20to%20create%20injector%22%20OR%20%22Cannot%20start%20application%20due%20to%20failure%20on%20service%22%29)

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  # https://github.com/google/guice/blob/e23d3b4369fbacfd7f077022c4dead4030e15f22/core/src/com/google/inject/CreationException.java#L50
  # https://github.com/Faire/backend/blob/7a69a40eba2ba90f1ff62e7c1cd8cc7e175b9e84/core/core-common/src/main/kotlin/com/faire/core/lifecycle/StartupFailureListener.kt#L28
  query = "logs(\"(\\\"Exception in thread \\\\\"main\\\\\" com.google.inject.CreationException: Unable to create injector\\\" OR \\\"Cannot start application due to failure on service\\\") status:error env:${var.environment} service:(${local.web_service_name} OR ${local.worker_service_name}) region:${local.region}\").index(\"*\").rollup(\"count\").by(\"pod_name\").last(\"30m\") > 3"
  monitor_thresholds {
    critical = 3
  }

  tags = local.tags
}

resource "datadog_monitor" "service_crashloop" {
  name = "[${module.common_local_vars.region_title}] ${local.name} is experiencing crashloopbackoff issues"
  type = "metric alert"

  message = <<EOF
Many pods are stuck in a crashloopbackoff state.
It's likely your service cannot scale to the correct container count right now.

Investigate:
- Check the [logs of the pods](https://faire.datadoghq.com/logs?query=service%3A%28${local.web_service_name}%20OR%20${local.worker_service_name}%29%20env%3Aproduction%20region%3A${local.region}) in the crashloopbackoff state.
  - For noisier logs you may need to filter for `Cannot start application` [link](https://faire.datadoghq.com/logs?query=service%3A%28${local.web_service_name}%20OR%20${local.worker_service_name}%29%20env%3Aproduction%20region%3A${local.region} "Cannot start application")
  - You can also access the logs of the pod from the [pod overview](https://faire.datadoghq.com/orchestration/explorer/pod?query=service%3A%28${local.web_service_name}%20OR%20${local.worker_service_name}%29%20env%3Aproduction%20region%3A${local.region}%20pod_status%3Acrashloopbackoff&explorer-na-groups=false&ptfu=false).
- Check JVM heap usage on the [JVM GC dashboard](https://faire.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&refresh_mode=sliding&tpl_var_region%5B0%5D=${local.region}&tpl_var_service%5B0%5D=${local.web_service_name}&live=true). If heap is near max or logs show `java.lang.OutOfMemoryError`, pods are likely OOMing on startup; check for in-memory caches that grew.
- Check for a [recent deploy](https://release-tool.faire.team) and cancel it.
- Check for recent config changes in [#deploys-production](https://faire-wholesale.slack.com/archives/C87RKLBMH) on slack.

${local.disclaimer}
Notify: ${local.notify_target}
EOF

  query = "avg(last_5m):default_zero(sum:kubernetes.containers.state.waiting{env:${var.environment} AND kube_app IN (${local.web_service_name}, ${local.worker_service_name}) AND region:${local.region} AND reason:crashloopbackoff}) > 2"

  monitor_thresholds {
    critical = 2
  }

  tags = local.tags
}
