# Datadog metric tag configurations: distribution metrics with percentiles enabled.
#
# Split logic
# -----------
# This file contains every metric that has `include_percentiles = true`.
# All other metrics (custom tag rules only, no percentiles) live in tag_rules.tf.
# Shared tag list locals (when needed) are defined in locals.tf.
#
# Tiebreaker: a metric that has BOTH percentiles enabled AND a custom tag rule
# (inclusion/exclusion allowlist) is placed here, in percentiles.tf. The custom
# tag configuration is preserved inline; percentiles is considered the primary
# reason the metric requires a terraform entry.

import {
  to = datadog_metric_tag_configuration.faire_brand_shipping_windows_per_estimate_call
  id = "faire.brand_shipping_windows_per_estimate_call"
}

resource "datadog_metric_tag_configuration" "faire_brand_shipping_windows_per_estimate_call" {
  metric_name       = "faire.brand_shipping_windows_per_estimate_call"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_carts_cart_summary_calculate_order_duration
  id = "faire.carts.cart_summary.calculate_order.duration"
}

resource "datadog_metric_tag_configuration" "faire_carts_cart_summary_calculate_order_duration" {
  metric_name       = "faire.carts.cart_summary.calculate_order.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "aws_ec2_fleet-id",
    "container_type",
    "dd_dedupe_id",
    "exporter",
    "faire.pod",
    "faire.product_area",
    "host",
    "instrumentation.source",
    "instrumentation.version",
    "instrumentation_scope",
    "instrumentation_scope_version",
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
    "region",
    "service-group",
    "vcpu",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_carts_fetch_segmentation
  id = "faire.carts.fetch.segmentation"
}

resource "datadog_metric_tag_configuration" "faire_carts_fetch_segmentation" {
  metric_name       = "faire.carts.fetch.segmentation"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_carts_track_brand_cart_item_size_impact
  id = "faire.carts.track_brand_cart_item_size_impact"
}

resource "datadog_metric_tag_configuration" "faire_carts_track_brand_cart_item_size_impact" {
  metric_name       = "faire.carts.track_brand_cart_item_size_impact"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_autoscaling_groupname",
    "aws_ec2_fleet-id",
    "aws_ec2launchtemplate_id",
    "aws_ec2launchtemplate_version",
    "aws_eks_cluster-name",
    "dd_dedupe_id",
    "git.commit.sha",
    "git.repository_url",
    "host",
    "iam_profile",
    "image",
    "image_id",
    "image_name",
    "image_tag",
    "instance-type",
    "k8s.io/cluster/k8s-prerelease-us-east-1",
    "k8s.io/cluster/k8s-production",
    "k8s.io/cluster/k8s-staging-v2",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "kernel",
    "kube_app",
    "kube_app_group",
    "kube_app_infra_exp",
    "kube_cluster_name",
    "kube_container_name",
    "kube_deployment",
    "kube_namespace",
    "kube_node",
    "kube_node_role",
    "kube_ownerref_kind",
    "kube_ownerref_name",
    "kube_qos",
    "kube_replica_set",
    "kube_rollout",
    "kube_service",
    "kubernetes.io/cluster/k8s-prerelease-us-east-1",
    "kubernetes.io/cluster/k8s-production",
    "kubernetes.io/cluster/k8s-staging-v2",
    "name",
    "orch_cluster_id",
    "pod_name",
    "pod_phase",
    "resource_id",
    "security-group",
    "short_image",
    "vcpu",
    "version",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_incentives_gated_foi_dependency_duration
  id = "faire.incentives.gated_foi.dependency.duration"
}

resource "datadog_metric_tag_configuration" "faire_incentives_gated_foi_dependency_duration" {
  metric_name       = "faire.incentives.gated_foi.dependency.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_compound_event_service_latency_distribution
  id = "faire.insider.compound.event_service.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_compound_event_service_latency_distribution" {
  metric_name       = "faire.insider.compound.event_service.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_free_shipping_retrieve_benefits_execution_time
  id = "faire.insider.free_shipping.retrieve_benefits.execution_time"
}

resource "datadog_metric_tag_configuration" "faire_insider_free_shipping_retrieve_benefits_execution_time" {
  metric_name       = "faire.insider.free_shipping.retrieve_benefits.execution_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_inside_free_shipping_service_latency_distribution
  id = "faire.insider.inside_free_shipping_service.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_inside_free_shipping_service_latency_distribution" {
  metric_name       = "faire.insider.inside_free_shipping_service.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_product_change_history_entry_recording_latency_distribution
  id = "faire.product_change_history.entry_recording_latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_product_change_history_entry_recording_latency_distribution" {
  metric_name       = "faire.product_change_history.entry_recording_latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_real_shipping_cost_estimator_duration
  id = "faire.real_shipping_cost_estimator.duration"
}

resource "datadog_metric_tag_configuration" "faire_real_shipping_cost_estimator_duration" {
  metric_name       = "faire.real_shipping_cost_estimator.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_real_shipping_cost_estimator_feature_store_feature_fetching_duration
  id = "faire.real_shipping_cost_estimator.feature_store_feature_fetching.duration"
}

resource "datadog_metric_tag_configuration" "faire_real_shipping_cost_estimator_feature_store_feature_fetching_duration" {
  metric_name       = "faire.real_shipping_cost_estimator.feature_store_feature_fetching.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_real_shipping_cost_estimator_switcher_rates_assisted_estimation_duration
  id = "faire.real_shipping_cost_estimator.switcher.rates_assisted_estimation.duration"
}

resource "datadog_metric_tag_configuration" "faire_real_shipping_cost_estimator_switcher_rates_assisted_estimation_duration" {
  metric_name       = "faire.real_shipping_cost_estimator.switcher.rates_assisted_estimation.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_retailers_nux_popular_with_stores_like_yours_latency
  id = "faire.retailers.nux.popular_with_stores_like_yours.latency"
}

resource "datadog_metric_tag_configuration" "faire_retailers_nux_popular_with_stores_like_yours_latency" {
  metric_name       = "faire.retailers.nux.popular_with_stores_like_yours.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_retailers_nux_products_you_might_know_latency
  id = "faire.retailers.nux.products_you_might_know.latency"
}

resource "datadog_metric_tag_configuration" "faire_retailers_nux_products_you_might_know_latency" {
  metric_name       = "faire.retailers.nux.products_you_might_know.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_transaction_run_duration_ms
  id = "faire.transaction.run.duration_ms"
}

resource "datadog_metric_tag_configuration" "faire_transaction_run_duration_ms" {
  metric_name       = "faire.transaction.run.duration_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "faire.product_area",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_shop_integration_retailer_match_coverage
  id = "faire.shop_integration.retailer.match_coverage"
}

resource "datadog_metric_tag_configuration" "faire_shop_integration_retailer_match_coverage" {
  metric_name       = "faire.shop_integration.retailer.match_coverage"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_shop_integration_retailer_match_dataset
  id = "faire.shop_integration.retailer.match_dataset"
}

resource "datadog_metric_tag_configuration" "faire_shop_integration_retailer_match_dataset" {
  metric_name       = "faire.shop_integration.retailer.match_dataset"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_shop_integration_retailer_matcher_runtime
  id = "faire.shop_integration.retailer.matcher_runtime"
}

resource "datadog_metric_tag_configuration" "faire_shop_integration_retailer_matcher_runtime" {
  metric_name       = "faire.shop_integration.retailer.matcher_runtime"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_signup_shopping_intent_categories_category_count
  id = "faire.signup.shopping_intent.categories.category_count"
}

resource "datadog_metric_tag_configuration" "faire_signup_shopping_intent_categories_category_count" {
  metric_name       = "faire.signup.shopping_intent.categories.category_count"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_signup_shopping_intent_categories_category_score
  id = "faire.signup.shopping_intent.categories.category_score"
}

resource "datadog_metric_tag_configuration" "faire_signup_shopping_intent_categories_category_score" {
  metric_name       = "faire.signup.shopping_intent.categories.category_score"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_signup_suspicious_retailer_signup_rate
  id = "faire.signup.suspicious_retailer_signup_rate"
}

resource "datadog_metric_tag_configuration" "faire_signup_suspicious_retailer_signup_rate" {
  metric_name       = "faire.signup.suspicious_retailer_signup_rate"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_signup_suspicious_retailer_signup_realtime_evaluation_latency
  id = "faire.signup.suspicious_retailer_signup_realtime_evaluation_latency"
}

resource "datadog_metric_tag_configuration" "faire_signup_suspicious_retailer_signup_realtime_evaluation_latency" {
  metric_name       = "faire.signup.suspicious_retailer_signup_realtime_evaluation_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_free_shipping_legacy_write_operation_time_distribution
  id = "faire.insider.free_shipping.legacy_write_operation_time.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_free_shipping_legacy_write_operation_time_distribution" {
  metric_name       = "faire.insider.free_shipping.legacy_write_operation_time.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_free_shipping_mapping_table_read_time_distribution
  id = "faire.insider.free_shipping.mapping_table.read_time.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_free_shipping_mapping_table_read_time_distribution" {
  metric_name       = "faire.insider.free_shipping.mapping_table.read_time.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_free_shipping_v2_table_read_time_distribution
  id = "faire.insider.free_shipping.v2_table.read_time.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_free_shipping_v2_table_read_time_distribution" {
  metric_name       = "faire.insider.free_shipping.v2_table.read_time.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_free_shipping_v2_table_write_time_distribution
  id = "faire.insider.free_shipping.v2_table.write_time.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_free_shipping_v2_table_write_time_distribution" {
  metric_name       = "faire.insider.free_shipping.v2_table.write_time.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_insider_free_shipping_write_operation_time_distribution
  id = "faire.insider.free_shipping.write_operation_time.distribution"
}

resource "datadog_metric_tag_configuration" "faire_insider_free_shipping_write_operation_time_distribution" {
  metric_name       = "faire.insider.free_shipping.write_operation_time.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_model_easy_post_rates_rule_switcher_shipment_service_call_duration
  id = "faire.model_easy_post_rates_rule.switcher.shipment_service_call.duration"
}

resource "datadog_metric_tag_configuration" "faire_model_easy_post_rates_rule_switcher_shipment_service_call_duration" {
  metric_name       = "faire.model_easy_post_rates_rule.switcher.shipment_service_call.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_avalara_dark_read_delta_cents
  id = "faire.avalara.dark_read.delta_cents"
}

resource "datadog_metric_tag_configuration" "faire_avalara_dark_read_delta_cents" {
  metric_name       = "faire.avalara.dark_read.delta_cents"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_checkout_shipping_estimate_cache_read_age
  id = "faire.checkout.shipping_estimate_cache_read_age"
}

resource "datadog_metric_tag_configuration" "faire_checkout_shipping_estimate_cache_read_age" {
  metric_name       = "faire.checkout.shipping_estimate_cache_read_age"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_avalara_dtf_request_latency
  id = "faire.avalara.dtf.request_latency"
}

resource "datadog_metric_tag_configuration" "faire_avalara_dtf_request_latency" {
  metric_name       = "faire.avalara.dtf.request_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_retailer_savings_m2_task_response_latency_ms
  id = "faire.retailer_savings.m2.task_response_latency_ms"
}

resource "datadog_metric_tag_configuration" "faire_retailer_savings_m2_task_response_latency_ms" {
  metric_name       = "faire.retailer_savings.m2.task_response_latency_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_carts_dtf_e2e_latency
  id = "faire.carts.dtf.e2e_latency"
}

resource "datadog_metric_tag_configuration" "faire_carts_dtf_e2e_latency" {
  metric_name       = "faire.carts.dtf.e2e_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_real_dtf_estimator_duration
  id = "faire.real_dtf_estimator.duration"
}

resource "datadog_metric_tag_configuration" "faire_real_dtf_estimator_duration" {
  metric_name       = "faire.real_dtf_estimator.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_risk_brand_payout_rule_runner_duration
  id = "faire.risk.brand_payout_rule_runner.duration"
}

resource "datadog_metric_tag_configuration" "faire_risk_brand_payout_rule_runner_duration" {
  metric_name       = "faire.risk.brand_payout_rule_runner.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_brand_order_shipping_reestimate_latency
  id = "faire.brand_order_shipping_reestimate.latency"
}

resource "datadog_metric_tag_configuration" "faire_brand_order_shipping_reestimate_latency" {
  metric_name       = "faire.brand_order_shipping_reestimate.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_brand_order_shipping_reestimate_estimate_duration
  id = "faire.brand_order_shipping_reestimate.estimate_duration"
}

resource "datadog_metric_tag_configuration" "faire_brand_order_shipping_reestimate_estimate_duration" {
  metric_name       = "faire.brand_order_shipping_reestimate.estimate_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_brand_order_shipping_reestimate_vp_to_current_cost_ratio
  id = "faire.brand_order_shipping_reestimate.vp_to_current_cost_ratio"
}

resource "datadog_metric_tag_configuration" "faire_brand_order_shipping_reestimate_vp_to_current_cost_ratio" {
  metric_name       = "faire.brand_order_shipping_reestimate.vp_to_current_cost_ratio"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_products_api_request
  id = "faire.products_api.request"
}

resource "datadog_metric_tag_configuration" "faire_products_api_request" {
  metric_name       = "faire.products_api.request"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}
