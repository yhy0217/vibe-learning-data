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

import {
  to = datadog_metric_tag_configuration.faire_cache_client_gets
  id = "faire.cache.client.gets"
}

resource "datadog_metric_tag_configuration" "faire_cache_client_gets" {
  metric_name       = "faire.cache.client.gets"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.SettingsCache_consistentSettingInvalidation
  id = "SettingsCache.consistentSettingInvalidation"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "SettingsCache_consistentSettingInvalidation" {
  metric_name       = "SettingsCache.consistentSettingInvalidation"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.SettingsCache_settingInvalidation
  id = "SettingsCache.settingInvalidation"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "SettingsCache_settingInvalidation" {
  metric_name       = "SettingsCache.settingInvalidation"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_caffeine_average_load_penalty
  id = "faire.caffeine.average_load_penalty"
}

resource "datadog_metric_tag_configuration" "faire_caffeine_average_load_penalty" {
  metric_name       = "faire.caffeine.average_load_penalty"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "canary_role",
    "dd_dedupe_id",
    "pod_name",
    "resource_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_dynamo_setting_change_events_assignments_invalidated
  id = "faire.dynamo_setting_change_events.assignments_invalidated"
}

resource "datadog_metric_tag_configuration" "faire_dynamo_setting_change_events_assignments_invalidated" {
  metric_name       = "faire.dynamo_setting_change_events.assignments_invalidated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_autoscaling_groupname",
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "canary_role",
    "cluster_name",
    "container_type",
    "docker_image",
    "env",
    "environment",
    "git.commit.sha",
    "iam_profile",
    "image",
    "image_id",
    "image_name",
    "image_tag",
    "instance-type",
    "k8s.io/cluster-autoscaler/enabled",
    "k8s.io/cluster-autoscaler/k8s-production",
    "k8s.io/cluster-autoscaler/node-template/label/faire.com/service-group",
    "kernel",
    "kube_app",
    "kube_app_group",
    "kube_cluster_name",
    "kube_container_name",
    "kube_deployment",
    "kube_namespace",
    "kube_ownerref_kind",
    "kube_ownerref_name",
    "kube_qos",
    "kube_replica_set",
    "kube_rollout",
    "kube_service",
    "kubernetes.io/cluster/k8s-production",
    "name",
    "owner",
    "pod_phase",
    "region",
    "security-group",
    "service",
    "service-group",
    "servicegroup",
    "short_image",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_dynamo_setting_change_events_event_lag
  id = "faire.dynamo_setting_change_events.event_lag"
}

resource "datadog_metric_tag_configuration" "faire_dynamo_setting_change_events_event_lag" {
  metric_name       = "faire.dynamo_setting_change_events.event_lag"
  metric_type       = "gauge"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "servicegroup",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_dynamo_setting_change_events_overrides_invalidated
  id = "faire.dynamo_setting_change_events.overrides_invalidated"
}

resource "datadog_metric_tag_configuration" "faire_dynamo_setting_change_events_overrides_invalidated" {
  metric_name       = "faire.dynamo_setting_change_events.overrides_invalidated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = concat(local.infra_base_tags, [
    "servicegroup",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_dynamo_setting_change_events_setting_invalidated
  id = "faire.dynamo_setting_change_events.setting_invalidated"
}

resource "datadog_metric_tag_configuration" "faire_dynamo_setting_change_events_setting_invalidated" {
  metric_name       = "faire.dynamo_setting_change_events.setting_invalidated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.infra_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_redis_command_timeouts
  id = "faire.redis.command.timeouts"
}

resource "datadog_metric_tag_configuration" "faire_redis_command_timeouts" {
  metric_name       = "faire.redis.command.timeouts"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "command",
    "env",
    "region",
    "service",
    "service-group",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_wire_cache_evictions
  id = "faire.wire_cache.evictions"
}

resource "datadog_metric_tag_configuration" "faire_wire_cache_evictions" {
  metric_name       = "faire.wire_cache.evictions"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "cache.name",
    "canary_role",
    "container_type",
    "env",
    "environment",
    "locale.name",
    "name",
    "region",
    "service",
    "service-group",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.lettuce_command_firstresponse
  id = "lettuce.command.firstresponse"
}

resource "datadog_metric_tag_configuration" "lettuce_command_firstresponse" {
  metric_name       = "lettuce.command.firstresponse"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
    "remote",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_active_connections
  id = "faire.hikari.active_connections"
}

resource "datadog_metric_tag_configuration" "faire_hikari_active_connections" {
  metric_name       = "faire.hikari.active_connections"
  metric_type       = "gauge"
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

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_pending_threads
  id = "faire.hikari.pending_threads"
}

resource "datadog_metric_tag_configuration" "faire_hikari_pending_threads" {
  metric_name       = "faire.hikari.pending_threads"
  metric_type       = "gauge"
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
    "pod_phase",
    "vcpu",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_hikari_total_connections
  id = "faire.hikari.total_connections"
}

resource "datadog_metric_tag_configuration" "faire_hikari_total_connections" {
  metric_name       = "faire.hikari.total_connections"
  metric_type       = "gauge"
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

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.settings_cache_assignment_invalidation
  id = "SettingsCache.assignmentInvalidation"
}

resource "datadog_metric_tag_configuration" "settings_cache_assignment_invalidation" {
  metric_name       = "SettingsCache.assignmentInvalidation"
  metric_type       = "rate"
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
    "pod_phase",
    "vcpu",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}
