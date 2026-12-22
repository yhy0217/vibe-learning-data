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
  to = datadog_metric_tag_configuration.faire_runnable_brand_incrementality_exclusion_rule_distribution
  id = "faire.runnable.brand_incrementality_exclusion_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_brand_incrementality_exclusion_rule_distribution" {
  metric_name         = "faire.runnable.brand_incrementality_exclusion_rule.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_bump_entity_version_job_handler_distribution
  id = "faire.runnable.bump_entity_version_job_handler.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_bump_entity_version_job_handler_distribution" {
  metric_name         = "faire.runnable.bump_entity_version_job_handler.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_product_cat_nav_candidates_retriever_distribution
  id = "faire.runnable.product_cat_nav_candidates_retriever.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_product_cat_nav_candidates_retriever_distribution" {
  metric_name         = "faire.runnable.product_cat_nav_candidates_retriever.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_product_manager_distribution
  id = "faire.runnable.product_manager.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_product_manager_distribution" {
  metric_name         = "faire.runnable.product_manager.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_query_products_candidates_retriever_distribution
  id = "faire.runnable.query_products_candidates_retriever.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_query_products_candidates_retriever_distribution" {
  metric_name         = "faire.runnable.query_products_candidates_retriever.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_badges_service_distribution
  id = "faire.runnable.real_badges_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_badges_service_distribution" {
  metric_name         = "faire.runnable.real_badges_service.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_time_composite_product_cat_nav_searcher_distribution
  id = "faire.runnable.real_time_composite_product_cat_nav_searcher.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_time_composite_product_cat_nav_searcher_distribution" {
  metric_name         = "faire.runnable.real_time_composite_product_cat_nav_searcher.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_time_composite_product_search_searcher_distribution
  id = "faire.runnable.real_time_composite_product_search_searcher.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_time_composite_product_search_searcher_distribution" {
  metric_name         = "faire.runnable.real_time_composite_product_search_searcher.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_candidates_retriever_distribution
  id = "faire.runnable.search_candidates_retriever.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_candidates_retriever_distribution" {
  metric_name         = "faire.runnable.search_candidates_retriever.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_federator_distribution
  id = "faire.runnable.search_federator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_federator_distribution" {
  metric_name         = "faire.runnable.search_federator.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_suggester_v2_distribution
  id = "faire.runnable.search_suggester_v2.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_suggester_v2_distribution" {
  metric_name         = "faire.runnable.search_suggester_v2.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_tracking_query_planner_distribution
  id = "faire.runnable.tracking_query_planner.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_tracking_query_planner_distribution" {
  metric_name         = "faire.runnable.tracking_query_planner.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_transformer_pipeline_distribution
  id = "faire.runnable.transformer_pipeline.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_transformer_pipeline_distribution" {
  metric_name         = "faire.runnable.transformer_pipeline.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_two_pass_multi_task_model_executor_service_distribution
  id = "faire.runnable.two_pass_multi_task_model_executor_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_two_pass_multi_task_model_executor_service_distribution" {
  metric_name         = "faire.runnable.two_pass_multi_task_model_executor_service.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags                = local.common_excluded_tags
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_restricted_product_rule_distribution
  id = "faire.runnable.restricted_product_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_restricted_product_rule_distribution" {
  metric_name       = "faire.runnable.restricted_product_rule.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_brand_loyalty_eligibility_service_distribution
  id = "faire.runnable.real_brand_loyalty_eligibility_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_brand_loyalty_eligibility_service_distribution" {
  metric_name       = "faire.runnable.real_brand_loyalty_eligibility_service.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_product_document_store_refresher_distribution
  id = "faire.runnable.product_document_store_refresher.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_product_document_store_refresher_distribution" {
  metric_name       = "faire.runnable.product_document_store_refresher.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_navigation_tree_service_distribution
  id = "faire.runnable.search_navigation_tree_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_navigation_tree_service_distribution" {
  metric_name       = "faire.runnable.search_navigation_tree_service.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_checkout_order_calculator_distribution
  id = "faire.runnable.real_checkout_order_calculator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_checkout_order_calculator_distribution" {
  metric_name       = "faire.runnable.real_checkout_order_calculator.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_brand_page_candidates_retriever_distribution
  id = "faire.runnable.brand_page_candidates_retriever.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_brand_page_candidates_retriever_distribution" {
  metric_name       = "faire.runnable.brand_page_candidates_retriever.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_backend_navigation_tree_service_distribution
  id = "faire.runnable.backend_navigation_tree_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_backend_navigation_tree_service_distribution" {
  metric_name       = "faire.runnable.backend_navigation_tree_service.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_candidates_aggregator_distribution
  id = "faire.runnable.candidates_aggregator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_candidates_aggregator_distribution" {
  metric_name       = "faire.runnable.candidates_aggregator.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_suggester_suggested_brands_distribution
  id = "faire.runnable.search_suggester_suggested_brands.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_suggester_suggested_brands_distribution" {
  metric_name       = "faire.runnable.search_suggester_suggested_brands.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "pod_name",
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_elasticsearch_blender_and_parser_distribution
  id = "faire.runnable.real_elasticsearch_blender_and_parser.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_elasticsearch_blender_and_parser_distribution" {
  metric_name       = "faire.runnable.real_elasticsearch_blender_and_parser.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = false
  tags = [
    "retrieval_target",
    "retrieval_purpose",
    "method_name",
    "service",
    "env",
    "retrieval_strategy",
    "query_name",
    "region",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_common_cache_loader_distribution
  id = "faire.runnable.common_cache_loader.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_common_cache_loader_distribution" {
  metric_name       = "faire.runnable.common_cache_loader.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.runnable_exclude_base_tags, [
    "availability-zone",
    "k8s.io/cluster/k8s-staging2-us-east-1",
    "kubernetes.io/cluster/k8s-staging2-us-east-1",
    "method_name",
    "resource_id",
    "security-group",
    "version",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_sagemaker_model_distribution
  id = "faire.runnable.real_sagemaker_model.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_sagemaker_model_distribution" {
  metric_name       = "faire.runnable.real_sagemaker_model.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = concat(local.runnable_exclude_base_tags, [
    "aws_account",
    "cluster_name",
  ])
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_two_pass_model_executor_service_distribution
  id = "faire.runnable.two_pass_model_executor_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_two_pass_model_executor_service_distribution" {
  metric_name       = "faire.runnable.two_pass_model_executor_service.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "argo_rollouts_pod_template_hash",
    "aws_autoscaling_groupname",
    "aws_ec2_fleet-id",
    "aws_ec2launchtemplate_id",
    "dd_dedupe_id",
    "host",
    "iam_profile",
    "image_id",
    "image_tag",
    "karpenter.k8s.aws/ec2nodeclass",
    "karpenter.sh/nodeclaim",
    "karpenter.sh/nodepool",
    "karpenter_node_class",
    "karpenter_node_pool",
    "karpenter_node_pool_uid",
    "karpenter_nodepool",
    "kube_namespace",
    "kube_node",
    "kube_ownerref_name",
    "kube_replica_set",
    "kube_service",
    "name",
    "orch_cluster_id",
    "pod_name",
    "pod_phase",
    "resource_id",
    "vcpu",
    "version",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_automatically_confirmed_retailer_brand_order_rule_distribution
  id = "faire.runnable.automatically_confirmed_retailer_brand_order_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_automatically_confirmed_retailer_brand_order_rule_distribution" {
  metric_name       = "faire.runnable.automatically_confirmed_retailer_brand_order_rule.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_brand_view_helper_distribution
  id = "faire.runnable.brand_view_helper.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_brand_view_helper_distribution" {
  metric_name       = "faire.runnable.brand_view_helper.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_braze_api_distribution
  id = "faire.runnable.braze_api.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_braze_api_distribution" {
  metric_name       = "faire.runnable.braze_api.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_caffeine_redis_reader_distribution
  id = "faire.runnable.caffeine_redis_reader.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_caffeine_redis_reader_distribution" {
  metric_name       = "faire.runnable.caffeine_redis_reader.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_cart_item_issues_calculator_distribution
  id = "faire.runnable.cart_item_issues_calculator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_cart_item_issues_calculator_distribution" {
  metric_name       = "faire.runnable.cart_item_issues_calculator.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_cat_nav_executor_distribution
  id = "faire.runnable.cat_nav_executor.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_cat_nav_executor_distribution" {
  metric_name       = "faire.runnable.cat_nav_executor.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_checkout_summary_calculator_v2_distribution
  id = "faire.runnable.checkout_summary_calculator_v2.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_checkout_summary_calculator_v2_distribution" {
  metric_name       = "faire.runnable.checkout_summary_calculator_v2.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_dynamo_backed_data_provider_distribution
  id = "faire.runnable.dynamo_backed_data_provider.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_dynamo_backed_data_provider_distribution" {
  metric_name       = "faire.runnable.dynamo_backed_data_provider.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_dynamo_db_settings_data_accessor_distribution
  id = "faire.runnable.dynamo_db_settings_data_accessor.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_dynamo_db_settings_data_accessor_distribution" {
  metric_name       = "faire.runnable.dynamo_db_settings_data_accessor.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_elasticsearch_products_searcher_distribution
  id = "faire.runnable.elasticsearch_products_searcher.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_elasticsearch_products_searcher_distribution" {
  metric_name       = "faire.runnable.elasticsearch_products_searcher.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_faire_direct_brand_order_rule_distribution
  id = "faire.runnable.faire_direct_brand_order_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_faire_direct_brand_order_rule_distribution" {
  metric_name       = "faire.runnable.faire_direct_brand_order_rule.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_get_empty_cart_layout_elements_response_distribution
  id = "faire.runnable.get_empty_cart_layout_elements_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_get_empty_cart_layout_elements_response_distribution" {
  metric_name       = "faire.runnable.get_empty_cart_layout_elements_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_impact_api_distribution
  id = "faire.runnable.impact_api.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_impact_api_distribution" {
  metric_name       = "faire.runnable.impact_api.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_insider_brand_coverage_service_distribution
  id = "faire.runnable.insider_brand_coverage_service.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_insider_brand_coverage_service_distribution" {
  metric_name       = "faire.runnable.insider_brand_coverage_service.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_online_model_easy_post_rates_rule_distribution
  id = "faire.runnable.online_model_easy_post_rates_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_online_model_easy_post_rates_rule_distribution" {
  metric_name       = "faire.runnable.online_model_easy_post_rates_rule.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_order_submission_time_distribution
  id = "faire.runnable.order_submission_time.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_order_submission_time_distribution" {
  metric_name       = "faire.runnable.order_submission_time.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_query_inferencer_distribution
  id = "faire.runnable.query_inferencer.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_query_inferencer_distribution" {
  metric_name       = "faire.runnable.query_inferencer.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_rate_limit_policy_filter_distribution
  id = "faire.runnable.rate_limit_policy_filter.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_rate_limit_policy_filter_distribution" {
  metric_name       = "faire.runnable.rate_limit_policy_filter.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_rate_limit_policy_filter_factory_distribution
  id = "faire.runnable.rate_limit_policy_filter_factory.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_rate_limit_policy_filter_factory_distribution" {
  metric_name       = "faire.runnable.rate_limit_policy_filter_factory.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_checkout_auth_hold_calculator_distribution
  id = "faire.runnable.real_checkout_auth_hold_calculator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_checkout_auth_hold_calculator_distribution" {
  metric_name       = "faire.runnable.real_checkout_auth_hold_calculator.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_h_captcha_client_distribution
  id = "faire.runnable.real_h_captcha_client.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_h_captcha_client_distribution" {
  metric_name       = "faire.runnable.real_h_captcha_client.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_retailer_idv_rule_runner_distribution
  id = "faire.runnable.real_retailer_idv_rule_runner.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_retailer_idv_rule_runner_distribution" {
  metric_name       = "faire.runnable.real_retailer_idv_rule_runner.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_showroom_product_count_utils_distribution
  id = "faire.runnable.real_showroom_product_count_utils.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_showroom_product_count_utils_distribution" {
  metric_name       = "faire.runnable.real_showroom_product_count_utils.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_suspicious_login_heuristics_validator_distribution
  id = "faire.runnable.real_suspicious_login_heuristics_validator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_suspicious_login_heuristics_validator_distribution" {
  metric_name       = "faire.runnable.real_suspicious_login_heuristics_validator.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_time_composite_searcher_distribution
  id = "faire.runnable.real_time_composite_searcher.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_time_composite_searcher_distribution" {
  metric_name       = "faire.runnable.real_time_composite_searcher.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_time_ranker_distribution
  id = "faire.runnable.real_time_ranker.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_time_ranker_distribution" {
  metric_name       = "faire.runnable.real_time_ranker.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_time_spell_check_inferencer_distribution
  id = "faire.runnable.real_time_spell_check_inferencer.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_time_spell_check_inferencer_distribution" {
  metric_name       = "faire.runnable.real_time_spell_check_inferencer.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_real_top_shop_cached_active_enrollment_lookup_distribution
  id = "faire.runnable.real_top_shop_cached_active_enrollment_lookup.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_real_top_shop_cached_active_enrollment_lookup_distribution" {
  metric_name       = "faire.runnable.real_top_shop_cached_active_enrollment_lookup.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_brands_v2_response_distribution
  id = "faire.runnable.search_brands_v2_response.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_brands_v2_response_distribution" {
  metric_name       = "faire.runnable.search_brands_v2_response.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_query_products_action_v3_distribution
  id = "faire.runnable.search_query_products_action_v3.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_query_products_action_v3_distribution" {
  metric_name       = "faire.runnable.search_query_products_action_v3.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_request_latency_distribution
  id = "faire.runnable.search_request_latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_request_latency_distribution" {
  metric_name       = "faire.runnable.search_request_latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_search_suggestions_v2_action_distribution
  id = "faire.runnable.search_suggestions_v2_action.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_search_suggestions_v2_action_distribution" {
  metric_name       = "faire.runnable.search_suggestions_v2_action.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_send_marketing_email_job_handler_distribution
  id = "faire.runnable.send_marketing_email_job_handler.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_send_marketing_email_job_handler_distribution" {
  metric_name       = "faire.runnable.send_marketing_email_job_handler.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_stockists_brand_application_rule_distribution
  id = "faire.runnable.stockists_brand_application_rule.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_stockists_brand_application_rule_distribution" {
  metric_name       = "faire.runnable.stockists_brand_application_rule.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_runnable_terms_limit_reached_order_validator_distribution
  id = "faire.runnable.terms_limit_reached_order_validator.distribution"
}

resource "datadog_metric_tag_configuration" "faire_runnable_terms_limit_reached_order_validator_distribution" {
  metric_name       = "faire.runnable.terms_limit_reached_order_validator.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}
