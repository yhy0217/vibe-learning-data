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
  to = datadog_metric_tag_configuration.faire_runnable_caffeine_backed_data_provider_distribution
  id = "faire.runnable.caffeine_backed_data_provider.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_caffeine_backed_data_provider_distribution" {
  metric_name         = "faire.runnable.caffeine_backed_data_provider.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_checkout_shipping_calculator_distribution
  id = "faire.runnable.checkout_shipping_calculator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_checkout_shipping_calculator_distribution" {
  metric_name         = "faire.runnable.checkout_shipping_calculator.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_insider_free_shipping_service_distribution
  id = "faire.runnable.insider_free_shipping_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_insider_free_shipping_service_distribution" {
  metric_name         = "faire.runnable.insider_free_shipping_service.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_lease_lifecycle_listener_distribution
  id = "faire.runnable.lease_lifecycle_listener.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_lease_lifecycle_listener_distribution" {
  metric_name         = "faire.runnable.lease_lifecycle_listener.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_connected_users_fetcher_v2_distribution
  id = "faire.runnable.real_connected_users_fetcher_v2.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_connected_users_fetcher_v2_distribution" {
  metric_name         = "faire.runnable.real_connected_users_fetcher_v2.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_product_brand_promo_fetcher_distribution
  id = "faire.runnable.real_product_brand_promo_fetcher.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_product_brand_promo_fetcher_distribution" {
  metric_name         = "faire.runnable.real_product_brand_promo_fetcher.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_shared_user_attribute_recorder_distribution
  id = "faire.runnable.real_shared_user_attribute_recorder.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_shared_user_attribute_recorder_distribution" {
  metric_name         = "faire.runnable.real_shared_user_attribute_recorder.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_x_g_boost_model_runner_distribution_production
  id = "faire.runnable.real_x_g_boost_model_runner.distribution.production"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_x_g_boost_model_runner_distribution_production" {
  metric_name         = "faire.runnable.real_x_g_boost_model_runner.distribution.production"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_safe_metric_wrapped_auditor_distribution
  id = "faire.runnable.safe_metric_wrapped_auditor.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_safe_metric_wrapped_auditor_distribution" {
  metric_name         = "faire.runnable.safe_metric_wrapped_auditor.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_two_pass_model_executor_service_features_for_request_size
  id = "faire.runnable.two_pass_model_executor_service.features_for_request_size"
}

resource "datadog_metric_tag_configuration" "faire_runnable_two_pass_model_executor_service_features_for_request_size" {
  metric_name         = "faire.runnable.two_pass_model_executor_service.features_for_request_size"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_omni_search_api_distribution
  id = "faire.runnable.omni_search_api.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_omni_search_api_distribution" {
  metric_name       = "faire.runnable.omni_search_api.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_auto_capitalization_factory_distribution
  id = "faire.runnable.auto_capitalization_factory.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_auto_capitalization_factory_distribution" {
  metric_name       = "faire.runnable.auto_capitalization_factory.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_brand_promo_collection_filter_distribution
  id = "faire.runnable.real_brand_promo_collection_filter.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_brand_promo_collection_filter_distribution" {
  metric_name       = "faire.runnable.real_brand_promo_collection_filter.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_x_g_boost_model_runner_distribution_staging
  id = "faire.runnable.real_x_g_boost_model_runner.distribution.staging"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_x_g_boost_model_runner_distribution_staging" {
  metric_name       = "faire.runnable.real_x_g_boost_model_runner.distribution.staging"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_brand_page_candidates_ranker_distribution
  id = "faire.runnable.brand_page_candidates_ranker.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_brand_page_candidates_ranker_distribution" {
  metric_name       = "faire.runnable.brand_page_candidates_ranker.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_product_search_pagination_and_filter_sections_updater_distribution
  id = "faire.runnable.product_search_pagination_and_filter_sections_updater.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_product_search_pagination_and_filter_sections_updater_distribution" {
  metric_name       = "faire.runnable.product_search_pagination_and_filter_sections_updater.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_faireworks_api_distribution
  id = "faire.runnable.faireworks_api.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_faireworks_api_distribution" {
  metric_name       = "faire.runnable.faireworks_api.distribution"
  metric_type       = "distribution"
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
    "container-type",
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
    "method_name",
    "name",
    "owner",
    "pod_phase",
    "region",
    "security-group",
    "service",
    "service-group",
    "short_image",
    "version",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_brand_continent_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_brand_continent_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_brand_continent_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_brand_continent_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_brand_country_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_brand_country_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_brand_country_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_brand_country_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_brand_feature_store_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_brand_feature_store_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_brand_feature_store_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_brand_feature_store_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_brand_retailer_feature_store_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_brand_retailer_feature_store_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_brand_retailer_feature_store_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_brand_retailer_feature_store_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_brand_retailer_geo_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_brand_retailer_geo_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_brand_retailer_geo_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_brand_retailer_geo_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_order_items_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_order_items_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_order_items_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_order_items_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_postal_code_feature_store_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_postal_code_feature_store_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_postal_code_feature_store_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_postal_code_feature_store_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_products_feature_store_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_products_feature_store_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_products_feature_store_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_products_feature_store_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_retailer_continent_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_retailer_continent_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_retailer_continent_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_retailer_continent_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_retailer_country_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_retailer_country_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_retailer_country_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_retailer_country_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_shipping_cost_prediction_time_series_rule_distribution
  id = "faire.runnable.shipping_cost_prediction_time_series_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_shipping_cost_prediction_time_series_rule_distribution" {
  metric_name         = "faire.runnable.shipping_cost_prediction_time_series_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = local.risk_extended_base_tags
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_admin_add_debug_logged_tokens_response_distribution
  id = "faire.runnable.admin_add_debug_logged_tokens_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_admin_add_debug_logged_tokens_response_distribution" {
  metric_name       = "faire.runnable.admin_add_debug_logged_tokens_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_admin_delete_third_party_billing_profile_response_distribution
  id = "faire.runnable.admin_delete_third_party_billing_profile_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_admin_delete_third_party_billing_profile_response_distribution" {
  metric_name       = "faire.runnable.admin_delete_third_party_billing_profile_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_admin_update_auto_reimbursement_profile_response_distribution
  id = "faire.runnable.admin_update_auto_reimbursement_profile_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_admin_update_auto_reimbursement_profile_response_distribution" {
  metric_name       = "faire.runnable.admin_update_auto_reimbursement_profile_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_brand_restrictions_for_retailer_response_distribution
  id = "faire.runnable.brand_restrictions_for_retailer_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_brand_restrictions_for_retailer_response_distribution" {
  metric_name       = "faire.runnable.brand_restrictions_for_retailer_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_chat_bot_brand_action_response_distribution
  id = "faire.runnable.chat_bot_brand_action_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_chat_bot_brand_action_response_distribution" {
  metric_name       = "faire.runnable.chat_bot_brand_action_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_create_external_products_response_v2_distribution
  id = "faire.runnable.create_external_products_response_v2.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_create_external_products_response_v2_distribution" {
  metric_name       = "faire.runnable.create_external_products_response_v2.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_create_video_response_distribution
  id = "faire.runnable.create_video_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_create_video_response_distribution" {
  metric_name       = "faire.runnable.create_video_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_delete_retailer_address_response_distribution
  id = "faire.runnable.delete_retailer_address_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_delete_retailer_address_response_distribution" {
  metric_name       = "faire.runnable.delete_retailer_address_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_faire_market_promo_brand_collections_count_response_distribution
  id = "faire.runnable.faire_market_promo_brand_collections_count_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_faire_market_promo_brand_collections_count_response_distribution" {
  metric_name       = "faire.runnable.faire_market_promo_brand_collections_count_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_fetch_all_brand_widget_stats_response_distribution
  id = "faire.runnable.fetch_all_brand_widget_stats_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_fetch_all_brand_widget_stats_response_distribution" {
  metric_name       = "faire.runnable.fetch_all_brand_widget_stats_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_retailer_brand_follows_scroll_response_distribution
  id = "faire.runnable.get_retailer_brand_follows_scroll_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_retailer_brand_follows_scroll_response_distribution" {
  metric_name       = "faire.runnable.get_retailer_brand_follows_scroll_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_shop_quality_homepage_tile_response_distribution
  id = "faire.runnable.get_shop_quality_homepage_tile_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_shop_quality_homepage_tile_response_distribution" {
  metric_name       = "faire.runnable.get_shop_quality_homepage_tile_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_top_retailers_for_product_response_distribution
  id = "faire.runnable.get_top_retailers_for_product_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_top_retailers_for_product_response_distribution" {
  metric_name       = "faire.runnable.get_top_retailers_for_product_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_unlisted_products_response_distribution
  id = "faire.runnable.get_unlisted_products_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_unlisted_products_response_distribution" {
  metric_name       = "faire.runnable.get_unlisted_products_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_list_articles_response_distribution
  id = "faire.runnable.list_articles_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_list_articles_response_distribution" {
  metric_name       = "faire.runnable.list_articles_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_manual_payment_response_distribution
  id = "faire.runnable.manual_payment_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_manual_payment_response_distribution" {
  metric_name       = "faire.runnable.manual_payment_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_post_events_response_distribution
  id = "faire.runnable.post_events_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_post_events_response_distribution" {
  metric_name       = "faire.runnable.post_events_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_precompute_checkout_summary_data_response_distribution
  id = "faire.runnable.precompute_checkout_summary_data_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_precompute_checkout_summary_data_response_distribution" {
  metric_name       = "faire.runnable.precompute_checkout_summary_data_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_products_to_import_response_distribution
  id = "faire.runnable.search_products_to_import_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_products_to_import_response_distribution" {
  metric_name       = "faire.runnable.search_products_to_import_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_faire_direct_brand_portal_recommended_task_data_response_distribution
  id = "faire.runnable.faire_direct_brand_portal_recommended_task_data_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_faire_direct_brand_portal_recommended_task_data_response_distribution" {
  metric_name       = "faire.runnable.faire_direct_brand_portal_recommended_task_data_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_faire_pay_edit_preferences_request_distribution
  id = "faire.runnable.faire_pay_edit_preferences_request.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_faire_pay_edit_preferences_request_distribution" {
  metric_name       = "faire.runnable.faire_pay_edit_preferences_request.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_reviewable_products_for_retailer_response_distribution
  id = "faire.runnable.get_reviewable_products_for_retailer_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_reviewable_products_for_retailer_response_distribution" {
  metric_name       = "faire.runnable.get_reviewable_products_for_retailer_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_search_related_queries_response_distribution
  id = "faire.runnable.get_search_related_queries_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_search_related_queries_response_distribution" {
  metric_name       = "faire.runnable.get_search_related_queries_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_modal_message_response_distribution
  id = "faire.runnable.modal_message_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_modal_message_response_distribution" {
  metric_name       = "faire.runnable.modal_message_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_should_verify_bank_account_number_response_distribution
  id = "faire.runnable.should_verify_bank_account_number_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_should_verify_bank_account_number_response_distribution" {
  metric_name       = "faire.runnable.should_verify_bank_account_number_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_admin_enroll_brand_tax_report_info_response_distribution
  id = "faire.runnable.admin_enroll_brand_tax_report_info_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_admin_enroll_brand_tax_report_info_response_distribution" {
  metric_name       = "faire.runnable.admin_enroll_brand_tax_report_info_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_developers_home_resource_response_distribution
  id = "faire.runnable.developers_home_resource_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_developers_home_resource_response_distribution" {
  metric_name       = "faire.runnable.developers_home_resource_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_brand_landing_page_retailer_breakdown_response_distribution
  id = "faire.runnable.get_brand_landing_page_retailer_breakdown_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_brand_landing_page_retailer_breakdown_response_distribution" {
  metric_name       = "faire.runnable.get_brand_landing_page_retailer_breakdown_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_brand_landing_page_search_breakdown_response_distribution
  id = "faire.runnable.get_brand_landing_page_search_breakdown_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_brand_landing_page_search_breakdown_response_distribution" {
  metric_name       = "faire.runnable.get_brand_landing_page_search_breakdown_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_brands_coverage_difference_for_retailer_response_distribution
  id = "faire.runnable.get_brands_coverage_difference_for_retailer_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_brands_coverage_difference_for_retailer_response_distribution" {
  metric_name       = "faire.runnable.get_brands_coverage_difference_for_retailer_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_volume_pricing_progress_response_distribution
  id = "faire.runnable.get_volume_pricing_progress_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_volume_pricing_progress_response_distribution" {
  metric_name       = "faire.runnable.get_volume_pricing_progress_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_volume_pricing_tier_response_distribution
  id = "faire.runnable.get_volume_pricing_tier_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_volume_pricing_tier_response_distribution" {
  metric_name       = "faire.runnable.get_volume_pricing_tier_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_insider_partner_cancel_enrolment_response_distribution
  id = "faire.runnable.insider_partner_cancel_enrolment_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_insider_partner_cancel_enrolment_response_distribution" {
  metric_name       = "faire.runnable.insider_partner_cancel_enrolment_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_mark_brand_marketing_email_link_as_displayed_response_distribution
  id = "faire.runnable.mark_brand_marketing_email_link_as_displayed_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_mark_brand_marketing_email_link_as_displayed_response_distribution" {
  metric_name       = "faire.runnable.mark_brand_marketing_email_link_as_displayed_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_o_auth_page_data_distribution
  id = "faire.runnable.o_auth_page_data.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_o_auth_page_data_distribution" {
  metric_name       = "faire.runnable.o_auth_page_data.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_paid_placement_delete_advertiser_credit_response_distribution
  id = "faire.runnable.paid_placement_delete_advertiser_credit_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_paid_placement_delete_advertiser_credit_response_distribution" {
  metric_name       = "faire.runnable.paid_placement_delete_advertiser_credit_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_pending_mispriced_reseller_review_response_distribution
  id = "faire.runnable.pending_mispriced_reseller_review_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_pending_mispriced_reseller_review_response_distribution" {
  metric_name       = "faire.runnable.pending_mispriced_reseller_review_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_reviewed_brand_orders_response_distribution
  id = "faire.runnable.reviewed_brand_orders_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_reviewed_brand_orders_response_distribution" {
  metric_name       = "faire.runnable.reviewed_brand_orders_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_update_referral_followup_preferences_response_distribution
  id = "faire.runnable.update_referral_followup_preferences_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_update_referral_followup_preferences_response_distribution" {
  metric_name       = "faire.runnable.update_referral_followup_preferences_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_update_shipments_response_distribution
  id = "faire.runnable.update_shipments_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_update_shipments_response_distribution" {
  metric_name       = "faire.runnable.update_shipments_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_common_candidates_retriever_distribution
  id = "faire.runnable.common_candidates_retriever.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_common_candidates_retriever_distribution" {
  metric_name       = "faire.runnable.common_candidates_retriever.distribution"
  metric_type       = "distribution"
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
  include_percentiles = false
}
