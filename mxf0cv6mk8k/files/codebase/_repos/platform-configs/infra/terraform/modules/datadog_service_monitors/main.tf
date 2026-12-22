locals {
  name          = var.name == null ? module.common_local_vars.name : var.name
  notify_target = var.notify_target_override != "" ? var.notify_target_override : "@pagerduty-${local.name}"
  path          = element(split("/infra/terraform/", abspath(path.root)), 1)
  disclaimer    = "This monitor is [**managed by Terraform**](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}). Do not edit by hand."

  web_service_name    = "${local.name}-web"
  worker_service_name = "${local.name}-worker"

  # add newlines here so that monitors without extra messages don't have a blank newline
  extra_messages = {
    for key, value in lookup(module.common_local_vars.env, "datadog_monitor_message_extra", {}) :
    key => "\n${value}"
  }

  region = module.common_local_vars.region

  argo_domain = local.region == "us-east-1" ? "rollouts.production.faire.team" : "rollouts.${local.region}.production.faire.team"

  # Shared per-job / per-endpoint / per-queue monitors. Off for backend monolith,
  # which pages those signals from backend-pillar by faire.oncall instead.
  pillar_equivalent_monitors_enabled = !var.monolith_distributed_monitor_mode

  tags = [
    "service:${local.name}",
    "terraform:true",
    "env:${module.common_local_vars.environment}",
    "pod:${var.tags.pod}",
    "pillar:${var.tags.pillar}",
    "oncall:${var.escalation_policy}"
  ]
}

module "common_local_vars" {
  source  = "spacelift.io/faire/common_local_vars/default"
  version = "6.96.0"

  workspace = terraform.workspace

  pillar       = var.tags.pillar
  pod          = var.tags.pod
  product_area = var.tags.product_area
}
