# Datadog metric tag configurations for the legacy faire.pete.* metrics emitted by inalytics,
# which forwards information from PETE events emitted by the frontend. Therefore, most of the
# common, auto-generated labels don't matter except `faire.pete.*`.

locals {
  common_exclude_tags = [
    "version",
    "canary_role",
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_autoscaling_groupname",
    "aws_ec2_fleet-id",
    "dd_dedupe_id",
    "git.commit.sha",
    "host",
    "iam_profile",
    "image",
    "image_id",
    "image_tag",
    "instance-type",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "kube_app",
    "kube_app_component",
    "kube_app_group",
    "kube_app_infra_exp",
    "kube_app_instance",
    "kube_app_managed_by",
    "kube_app_name",
    "kube_app_part_of",
    "kube_app_version",
    "kube_cluster_name",
    "kube_container_name",
    "kube_cronjob",
    "kube_daemon_set",
    "kube_deployment",
    "kube_endpoint",
    "kube_endpoint_ip",
    "kube_ingress",
    "kube_ingress_host",
    "kube_ingress_path",
    "kube_job",
    "kube_namespace",
    "kube_node",
    "kube_node_role",
    "kube_ownerref_kind",
    "kube_ownerref_name",
    "kube_priority_class",
    "kube_qos",
    "kube_ready",
    "kube_region",
    "kube_replica_set",
    "kube_rollout",
    "kube_service",
    "kube_service_port",
    "kube_stateful_set",
    "kube_zone",
    "kubernetes.io/cluster/k8s-prerelease-us-east-1",
    "kubernetes.io/cluster/k8s-production",
    "kubernetes.io/cluster/k8s-production-eu-central-1",
    "kubernetes.io/cluster/k8s-production2-us-east-1",
    "kubernetes.io/cluster/k8s-staging",
    "kubernetes.io/cluster/k8s-staging-eu-central-1",
    "kubernetes.io/cluster/k8s-staging-v2",
    "kubernetes.io/cluster/k8s-staging2-us-east-1",
    "kubernetes.io/cluster/k8s-tools2-us-east-1",
    "kubernetes.io/cluster/sandbox-faire",
    "kubernetes.io/created-for/pv/name",
    "kubernetes.io/created-for/pvc/name",
    "kubernetes.io/created-for/pvc/namespace",
    "kubernetes.io/service-name",
    "kubernetescluster",
    "orch_cluster_id",
    "pod_phase",
    "security-group",
    "vcpu",
  ]
}

import {
  to = datadog_metric_tag_configuration.faire_pete_apparel_collections_video_failed_to_play
  id = "faire.pete.apparel_collections_video_failed_to_play"
}

resource "datadog_metric_tag_configuration" "faire_pete_apparel_collections_video_failed_to_play" {
  metric_name       = "faire.pete.apparel_collections_video_failed_to_play"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "kernel",
    "name",
    "pod_name",
    "short_image",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_auth_account_logout_confirm
  id = "faire.pete.auth_account_logout_confirm"
}

resource "datadog_metric_tag_configuration" "faire_pete_auth_account_logout_confirm" {
  metric_name       = "faire.pete.auth_account_logout_confirm"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_html_init
  id = "faire.pete.brand_html_init"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_html_init" {
  metric_name       = "faire.pete.brand_html_init"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_reviews_review_page_view
  id = "faire.pete.brand_reviews_review_page_view"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_reviews_review_page_view" {
  metric_name       = "faire.pete.brand_reviews_review_page_view"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_widget_v1_cta_click
  id = "faire.pete.brand_widget_v1_cta_click"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_widget_v1_cta_click" {
  metric_name       = "faire.pete.brand_widget_v1_cta_click"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_widget_v1_view
  id = "faire.pete.brand_widget_v1_view"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_widget_v1_view" {
  metric_name       = "faire.pete.brand_widget_v1_view"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_widget_v2_cta_click
  id = "faire.pete.brand_widget_v2_cta_click"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_widget_v2_cta_click" {
  metric_name       = "faire.pete.brand_widget_v2_cta_click"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_widget_v2_view
  id = "faire.pete.brand_widget_v2_view"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_widget_v2_view" {
  metric_name       = "faire.pete.brand_widget_v2_view"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_cli_command
  id = "faire.pete.cli.command"
}

resource "datadog_metric_tag_configuration" "faire_pete_cli_command" {
  metric_name       = "faire.pete.cli.command"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_client_side_error
  id = "faire.pete.client_side_error"
}

resource "datadog_metric_tag_configuration" "faire_pete_client_side_error" {
  metric_name       = "faire.pete.client_side_error"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_cumulative_layout_shift
  id = "faire.pete.cumulative_layout_shift"
}

resource "datadog_metric_tag_configuration" "faire_pete_cumulative_layout_shift" {
  metric_name       = "faire.pete.cumulative_layout_shift"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "pod_name",
    "short_image",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_direct_load_server_init
  id = "faire.pete.direct_load_server_init"
}

resource "datadog_metric_tag_configuration" "faire_pete_direct_load_server_init" {
  metric_name       = "faire.pete.direct_load_server_init"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_enter_fd_widget_signup_flow
  id = "faire.pete.enter_fd_widget_signup_flow"
}

resource "datadog_metric_tag_configuration" "faire_pete_enter_fd_widget_signup_flow" {
  metric_name       = "faire.pete.enter_fd_widget_signup_flow"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_impersonate
  id = "faire.pete.extension.impersonate"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_impersonate" {
  metric_name       = "faire.pete.extension.impersonate"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_log_in_as
  id = "faire.pete.extension.log_in_as"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_log_in_as" {
  metric_name       = "faire.pete.extension.log_in_as"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_mock_response
  id = "faire.pete.extension.mock_response"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_mock_response" {
  metric_name       = "faire.pete.extension.mock_response"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_override_country
  id = "faire.pete.extension.override_country"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_override_country" {
  metric_name       = "faire.pete.extension.override_country"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_override_language
  id = "faire.pete.extension.override_language"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_override_language" {
  metric_name       = "faire.pete.extension.override_language"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_override_setting
  id = "faire.pete.extension.override_setting"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_override_setting" {
  metric_name       = "faire.pete.extension.override_setting"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_extension_share
  id = "faire.pete.extension.share"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_share" {
  metric_name       = "faire.pete.extension.share"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "canary_role",
    "env",
    "environment",
    "faire.pete.canary_role",
    "faire.pete.client_release",
    "faire.pete.is_admin",
    "faire.pete.is_brand",
    "faire.pete.is_logged_in",
    "faire.pete.is_retailer",
    "faire.pete.platform",
    "faire.pete.pod_template_hash",
    "faire.pete.session_type",
    "faire.pete.tab",
    "name",
    "product_area",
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
  to = datadog_metric_tag_configuration.faire_pete_extension_switch_env
  id = "faire.pete.extension.switch_env"
}

resource "datadog_metric_tag_configuration" "faire_pete_extension_switch_env" {
  metric_name       = "faire.pete.extension.switch_env"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_faire_direct_first_order_incentives_modal_click
  id = "faire.pete.faire_direct_first_order_incentives_modal_click"
}

resource "datadog_metric_tag_configuration" "faire_pete_faire_direct_first_order_incentives_modal_click" {
  metric_name       = "faire.pete.faire_direct_first_order_incentives_modal_click"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_faire_direct_first_order_incentives_modal_dismiss
  id = "faire.pete.faire_direct_first_order_incentives_modal_dismiss"
}

resource "datadog_metric_tag_configuration" "faire_pete_faire_direct_first_order_incentives_modal_dismiss" {
  metric_name       = "faire.pete.faire_direct_first_order_incentives_modal_dismiss"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_faire_direct_first_order_incentives_modal_view
  id = "faire.pete.faire_direct_first_order_incentives_modal_view"
}

resource "datadog_metric_tag_configuration" "faire_pete_faire_direct_first_order_incentives_modal_view" {
  metric_name       = "faire.pete.faire_direct_first_order_incentives_modal_view"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_first_contentful_paint
  id = "faire.pete.first_contentful_paint"
}

resource "datadog_metric_tag_configuration" "faire_pete_first_contentful_paint" {
  metric_name       = "faire.pete.first_contentful_paint"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_hcaptcha_api_latency_timing_pair
  id = "faire.pete.hcaptcha_api_latency_timing_pair"
}

resource "datadog_metric_tag_configuration" "faire_pete_hcaptcha_api_latency_timing_pair" {
  metric_name       = "faire.pete.hcaptcha_api_latency_timing_pair"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_interaction_to_next_paint
  id = "faire.pete.interaction_to_next_paint"
}

resource "datadog_metric_tag_configuration" "faire_pete_interaction_to_next_paint" {
  metric_name       = "faire.pete.interaction_to_next_paint"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_app_memory_usage
  id = "faire.pete.mobile_app_memory_usage"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_app_memory_usage" {
  metric_name       = "faire.pete.mobile_app_memory_usage"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "faire.pete.session_time_string",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank
  id = "faire.pete.mobile_performance_frame_jank"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank" {
  metric_name       = "faire.pete.mobile_performance_frame_jank"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view
  id = "faire.pete.mobile_performance_screen_view"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view" {
  metric_name       = "faire.pete.mobile_performance_screen_view"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_assign_reviewer
  id = "faire.pete.pr_bot.assign_reviewer"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_assign_reviewer" {
  metric_name       = "faire.pete.pr_bot.assign_reviewer"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_auto_label
  id = "faire.pete.pr_bot.auto_label"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_auto_label" {
  metric_name       = "faire.pete.pr_bot.auto_label"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_auto_merge
  id = "faire.pete.pr_bot.auto_merge"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_auto_merge" {
  metric_name       = "faire.pete.pr_bot.auto_merge"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_code_coverage_bypassed
  id = "faire.pete.pr_bot.code_coverage_bypassed"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_code_coverage_bypassed" {
  metric_name       = "faire.pete.pr_bot.code_coverage_bypassed"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_jira_nagger
  id = "faire.pete.pr_bot.jira_nagger"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_jira_nagger" {
  metric_name       = "faire.pete.pr_bot.jira_nagger"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_jira_notification
  id = "faire.pete.pr_bot.jira_notification"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_jira_notification" {
  metric_name       = "faire.pete.pr_bot.jira_notification"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_slack_message
  id = "faire.pete.pr_bot.slack_message"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_slack_message" {
  metric_name       = "faire.pete.pr_bot.slack_message"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pr_bot_zendesk_macro_migrated
  id = "faire.pete.pr_bot.zendesk_macro_migrated"
}

resource "datadog_metric_tag_configuration" "faire_pete_pr_bot_zendesk_macro_migrated" {
  metric_name       = "faire.pete.pr_bot.zendesk_macro_migrated"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "canary_role",
    "env",
    "environment",
    "faire.pete.canary_role",
    "faire.pete.client_release",
    "faire.pete.is_admin",
    "faire.pete.is_brand",
    "faire.pete.is_logged_in",
    "faire.pete.is_retailer",
    "faire.pete.platform",
    "faire.pete.pod_template_hash",
    "faire.pete.session_type",
    "name",
    "product_area",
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
  to = datadog_metric_tag_configuration.faire_pete_prefetch_miss
  id = "faire.pete.prefetch_miss"
}

resource "datadog_metric_tag_configuration" "faire_pete_prefetch_miss" {
  metric_name       = "faire.pete.prefetch_miss"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_prefetch_unused
  id = "faire.pete.prefetch_unused"
}

resource "datadog_metric_tag_configuration" "faire_pete_prefetch_unused" {
  metric_name       = "faire.pete.prefetch_unused"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_promo_modals_modal_view_view
  id = "faire.pete.promo_modals_modal_view_view"
}

resource "datadog_metric_tag_configuration" "faire_pete_promo_modals_modal_view_view" {
  metric_name       = "faire.pete.promo_modals_modal_view_view"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_release_reloaded
  id = "faire.pete.release_reloaded"
}

resource "datadog_metric_tag_configuration" "faire_pete_release_reloaded" {
  metric_name       = "faire.pete.release_reloaded"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_retailer_browser_unsupported
  id = "faire.pete.retailer_browser_unsupported"
}

resource "datadog_metric_tag_configuration" "faire_pete_retailer_browser_unsupported" {
  metric_name       = "faire.pete.retailer_browser_unsupported"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_retailer_html_complete
  id = "faire.pete.retailer_html_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_retailer_html_complete" {
  metric_name       = "faire.pete.retailer_html_complete"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_retailer_html_init
  id = "faire.pete.retailer_html_init"
}

resource "datadog_metric_tag_configuration" "faire_pete_retailer_html_init" {
  metric_name       = "faire.pete.retailer_html_init"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_retailer_load_complete
  id = "faire.pete.retailer_load_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_retailer_load_complete" {
  metric_name       = "faire.pete.retailer_load_complete"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_retailer_react_init
  id = "faire.pete.retailer_react_init"
}

resource "datadog_metric_tag_configuration" "faire_pete_retailer_react_init" {
  metric_name       = "faire.pete.retailer_react_init"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_retailer_resource_complete
  id = "faire.pete.retailer_resource_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_retailer_resource_complete" {
  metric_name       = "faire.pete.retailer_resource_complete"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_rotating_top_banner
  id = "faire.pete.rotating_top_banner"
}

resource "datadog_metric_tag_configuration" "faire_pete_rotating_top_banner" {
  metric_name       = "faire.pete.rotating_top_banner"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_session_abandoned
  id = "faire.pete.session_abandoned"
}

resource "datadog_metric_tag_configuration" "faire_pete_session_abandoned" {
  metric_name       = "faire.pete.session_abandoned"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_shopify_address_failure
  id = "faire.pete.shopify_address_failure"
}

resource "datadog_metric_tag_configuration" "faire_pete_shopify_address_failure" {
  metric_name       = "faire.pete.shopify_address_failure"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_shopify_address_retry
  id = "faire.pete.shopify_address_retry"
}

resource "datadog_metric_tag_configuration" "faire_pete_shopify_address_retry" {
  metric_name       = "faire.pete.shopify_address_retry"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_shopify_address_timeout
  id = "faire.pete.shopify_address_timeout"
}

resource "datadog_metric_tag_configuration" "faire_pete_shopify_address_timeout" {
  metric_name       = "faire.pete.shopify_address_timeout"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_uplt_v1_1
  id = "faire.pete.uplt_v1.1"
}

resource "datadog_metric_tag_configuration" "faire_pete_uplt_v1_1" {
  metric_name       = "faire.pete.uplt_v1.1"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_user_perceived_load_time
  id = "faire.pete.user_perceived_load_time"
}

resource "datadog_metric_tag_configuration" "faire_pete_user_perceived_load_time" {
  metric_name       = "faire.pete.user_perceived_load_time"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_vscode_command
  id = "faire.pete.vscode.command"
}

resource "datadog_metric_tag_configuration" "faire_pete_vscode_command" {
  metric_name       = "faire.pete.vscode.command"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_wardrobe_handle_payload
  id = "faire.pete.wardrobe_handle_payload"
}

resource "datadog_metric_tag_configuration" "faire_pete_wardrobe_handle_payload" {
  metric_name       = "faire.pete.wardrobe_handle_payload"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_wardrobe_server_connection
  id = "faire.pete.wardrobe_server_connection"
}

resource "datadog_metric_tag_configuration" "faire_pete_wardrobe_server_connection" {
  metric_name       = "faire.pete.wardrobe_server_connection"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_exclude_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_html_init_html_complete
  id = "faire.pete.brand_html_init_html_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_html_init_html_complete" {
  metric_name         = "faire.pete.brand_html_init_html_complete"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_html_init_load_complete
  id = "faire.pete.brand_html_init_load_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_html_init_load_complete" {
  metric_name         = "faire.pete.brand_html_init_load_complete"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_html_init_resource_complete
  id = "faire.pete.brand_html_init_resource_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_html_init_resource_complete" {
  metric_name         = "faire.pete.brand_html_init_resource_complete"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_cli_command_ual_complete
  id = "faire.pete.cli.command_ual_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_cli_command_ual_complete" {
  metric_name         = "faire.pete.cli.command_ual_complete"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_cumulative_layout_shift_cls
  id = "faire.pete.cumulative_layout_shift.cls"
}

resource "datadog_metric_tag_configuration" "faire_pete_cumulative_layout_shift_cls" {
  metric_name       = "faire.pete.cumulative_layout_shift.cls"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_first_contentful_paint_fcp
  id = "faire.pete.first_contentful_paint.fcp"
}

resource "datadog_metric_tag_configuration" "faire_pete_first_contentful_paint_fcp" {
  metric_name       = "faire.pete.first_contentful_paint.fcp"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_interaction_to_next_paint_inp
  id = "faire.pete.interaction_to_next_paint.inp"
}

resource "datadog_metric_tag_configuration" "faire_pete_interaction_to_next_paint_inp" {
  metric_name       = "faire.pete.interaction_to_next_paint.inp"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_app_memory_usage_memory_used_string
  id = "faire.pete.mobile_app_memory_usage.memory_used_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_app_memory_usage_memory_used_string" {
  metric_name       = "faire.pete.mobile_app_memory_usage.memory_used_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "faire.pete.session_time_string",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank_average_jank_duration_string
  id = "faire.pete.mobile_performance_frame_jank.average_jank_duration_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank_average_jank_duration_string" {
  metric_name       = "faire.pete.mobile_performance_frame_jank.average_jank_duration_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank_dropped_frames_string
  id = "faire.pete.mobile_performance_frame_jank.dropped_frames_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank_dropped_frames_string" {
  metric_name       = "faire.pete.mobile_performance_frame_jank.dropped_frames_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank_max_jank_duration_string
  id = "faire.pete.mobile_performance_frame_jank.max_jank_duration_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank_max_jank_duration_string" {
  metric_name       = "faire.pete.mobile_performance_frame_jank.max_jank_duration_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank_p50_string
  id = "faire.pete.mobile_performance_frame_jank.p50_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank_p50_string" {
  metric_name       = "faire.pete.mobile_performance_frame_jank.p50_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank_p75_string
  id = "faire.pete.mobile_performance_frame_jank.p75_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank_p75_string" {
  metric_name       = "faire.pete.mobile_performance_frame_jank.p75_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_frame_jank_p95_string
  id = "faire.pete.mobile_performance_frame_jank.p95_string"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_frame_jank_p95_string" {
  metric_name       = "faire.pete.mobile_performance_frame_jank.p95_string"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_custom_milestone
  id = "faire.pete.mobile_performance_screen_view_custom_milestone"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_custom_milestone" {
  metric_name       = "faire.pete.mobile_performance_screen_view_custom_milestone"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_data_request_initiated
  id = "faire.pete.mobile_performance_screen_view_data_request_initiated"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_data_request_initiated" {
  metric_name       = "faire.pete.mobile_performance_screen_view_data_request_initiated"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_data_response_errored
  id = "faire.pete.mobile_performance_screen_view_data_response_errored"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_data_response_errored" {
  metric_name       = "faire.pete.mobile_performance_screen_view_data_response_errored"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_data_response_received
  id = "faire.pete.mobile_performance_screen_view_data_response_received"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_data_response_received" {
  metric_name       = "faire.pete.mobile_performance_screen_view_data_response_received"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_image_rendering_errored
  id = "faire.pete.mobile_performance_screen_view_image_rendering_errored"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_image_rendering_errored" {
  metric_name       = "faire.pete.mobile_performance_screen_view_image_rendering_errored"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "faire.pete.contentid",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_image_rendering_initiated
  id = "faire.pete.mobile_performance_screen_view_image_rendering_initiated"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_image_rendering_initiated" {
  metric_name       = "faire.pete.mobile_performance_screen_view_image_rendering_initiated"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "faire.pete.contentid",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_image_rendering_success
  id = "faire.pete.mobile_performance_screen_view_image_rendering_success"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_image_rendering_success" {
  metric_name       = "faire.pete.mobile_performance_screen_view_image_rendering_success"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "faire.pete.contentid",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "name",
    "pod_name",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_intent_to_navigate
  id = "faire.pete.mobile_performance_screen_view_intent_to_navigate"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_intent_to_navigate" {
  metric_name       = "faire.pete.mobile_performance_screen_view_intent_to_navigate"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_navigation_initiated
  id = "faire.pete.mobile_performance_screen_view_navigation_initiated"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_navigation_initiated" {
  metric_name       = "faire.pete.mobile_performance_screen_view_navigation_initiated"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_screen_created
  id = "faire.pete.mobile_performance_screen_view_screen_created"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_screen_created" {
  metric_name       = "faire.pete.mobile_performance_screen_view_screen_created"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_tti_end
  id = "faire.pete.mobile_performance_screen_view_tti_end"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_tti_end" {
  metric_name       = "faire.pete.mobile_performance_screen_view_tti_end"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_tti_interrupted
  id = "faire.pete.mobile_performance_screen_view_tti_interrupted"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_tti_interrupted" {
  metric_name         = "faire.pete.mobile_performance_screen_view_tti_interrupted"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_ui_state_ready
  id = "faire.pete.mobile_performance_screen_view_ui_state_ready"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_ui_state_ready" {
  metric_name       = "faire.pete.mobile_performance_screen_view_ui_state_ready"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_user_left_screen
  id = "faire.pete.mobile_performance_screen_view_user_left_screen"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_user_left_screen" {
  metric_name       = "faire.pete.mobile_performance_screen_view_user_left_screen"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_mobile_performance_screen_view_view_drawn
  id = "faire.pete.mobile_performance_screen_view_view_drawn"
}

resource "datadog_metric_tag_configuration" "faire_pete_mobile_performance_screen_view_view_drawn" {
  metric_name       = "faire.pete.mobile_performance_screen_view_view_drawn"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_pete_event_search_search_results_returned
  id = "faire.pete.pete_event_search_search_results_returned"
}

resource "datadog_metric_tag_configuration" "faire_pete_pete_event_search_search_results_returned" {
  metric_name         = "faire.pete.pete_event_search_search_results_returned"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_uplt_v1_1_page_loaded
  id = "faire.pete.uplt_v1.1_page_loaded"
}

resource "datadog_metric_tag_configuration" "faire_pete_uplt_v1_1_page_loaded" {
  metric_name       = "faire.pete.uplt_v1.1_page_loaded"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_uplt_v1_1_page_ready
  id = "faire.pete.uplt_v1.1_page_ready"
}

resource "datadog_metric_tag_configuration" "faire_pete_uplt_v1_1_page_ready" {
  metric_name       = "faire.pete.uplt_v1.1_page_ready"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_uplt_v1_1_user_interactions
  id = "faire.pete.uplt_v1.1_user_interactions"
}

resource "datadog_metric_tag_configuration" "faire_pete_uplt_v1_1_user_interactions" {
  metric_name       = "faire.pete.uplt_v1.1_user_interactions"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
    "short_image",
    "version",
  ])
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_user_perceived_load_time_measurementcompleted
  id = "faire.pete.user_perceived_load_time_measurementcompleted"
}

resource "datadog_metric_tag_configuration" "faire_pete_user_perceived_load_time_measurementcompleted" {
  metric_name       = "faire.pete.user_perceived_load_time_measurementcompleted"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_user_perceived_load_time_pageready
  id = "faire.pete.user_perceived_load_time_pageready"
}

resource "datadog_metric_tag_configuration" "faire_pete_user_perceived_load_time_pageready" {
  metric_name       = "faire.pete.user_perceived_load_time_pageready"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.common_exclude_tags, [
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "cluster_name",
    "git.repository_url",
    "image_name",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "kernel",
    "name",
    "pod_name",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_pete_vscode_command_ual_complete
  id = "faire.pete.vscode.command_ual_complete"
}

resource "datadog_metric_tag_configuration" "faire_pete_vscode_command_ual_complete" {
  metric_name         = "faire.pete.vscode.command_ual_complete"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_exclude_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_pete_brand_page_search_suggestions_load_time
  id = "faire.pete.brand_page_search_suggestions_load_time"
}

resource "datadog_metric_tag_configuration" "faire_pete_brand_page_search_suggestions_load_time" {
  metric_name       = "faire.pete.brand_page_search_suggestions_load_time"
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
