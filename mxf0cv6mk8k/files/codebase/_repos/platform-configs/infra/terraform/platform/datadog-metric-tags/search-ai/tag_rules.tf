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
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_extractFeatureInputs
  id = "FeaturesComputeJobHandler.extractFeatureInputs"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_extractFeatureInputs" {
  metric_name       = "FeaturesComputeJobHandler.extractFeatureInputs"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_extractUserInteractionFeatureInputs
  id = "FeaturesComputeJobHandler.extractUserInteractionFeatureInputs"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_extractUserInteractionFeatureInputs" {
  metric_name       = "FeaturesComputeJobHandler.extractUserInteractionFeatureInputs"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_getUserInteractionFeaturesContext
  id = "FeaturesComputeJobHandler.getUserInteractionFeaturesContext"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_getUserInteractionFeaturesContext" {
  metric_name       = "FeaturesComputeJobHandler.getUserInteractionFeaturesContext"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_getAllIdentifiers
  id = "FeaturesComputeJobHandler.getAllIdentifiers"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_getAllIdentifiers" {
  metric_name       = "FeaturesComputeJobHandler.getAllIdentifiers"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_getCandidates
  id = "FeaturesComputeJobHandler.getCandidates"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_getCandidates" {
  metric_name       = "FeaturesComputeJobHandler.getCandidates"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_getFeaturesContext
  id = "FeaturesComputeJobHandler.getFeaturesContext"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_getFeaturesContext" {
  metric_name       = "FeaturesComputeJobHandler.getFeaturesContext"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_getNUXFeaturesContext
  id = "FeaturesComputeJobHandler.getNUXFeaturesContext"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_getNUXFeaturesContext" {
  metric_name       = "FeaturesComputeJobHandler.getNUXFeaturesContext"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.FeaturesComputeJobHandler_createRankingContextFromMetaData
  id = "FeaturesComputeJobHandler.createRankingContextFromMetaData"
}

# trunk-ignore(tflint/terraform_naming_convention): legacy camelCase resource label preserved verbatim — renaming would break Datadog state binding
resource "datadog_metric_tag_configuration" "FeaturesComputeJobHandler_createRankingContextFromMetaData" {
  metric_name       = "FeaturesComputeJobHandler.createRankingContextFromMetaData"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags
}

import {
  to = datadog_metric_tag_configuration.pmml_inference_missing_feature
  id = "pmml.inference.missing_feature"
}

resource "datadog_metric_tag_configuration" "pmml_inference_missing_feature" {
  metric_name       = "pmml.inference.missing_feature"
  metric_type       = "rate"
  exclude_tags_mode = true
  tags              = local.common_excluded_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_ads_server_budget_balancing_segments_lookup
  id = "faire.ads_server.budget_balancing_segments_lookup"
}

resource "datadog_metric_tag_configuration" "faire_ads_server_budget_balancing_segments_lookup" {
  metric_name       = "faire.ads_server.budget_balancing_segments_lookup"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "name",
    "segment",
    "service",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_audience_profile_cache_loads
  id = "faire.audience_profile.cache.loads"
}

resource "datadog_metric_tag_configuration" "faire_audience_profile_cache_loads" {
  metric_name       = "faire.audience_profile.cache.loads"
  metric_type       = "count"
  exclude_tags_mode = false
  tags              = local.audience_profile_cache_full_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_audience_profile_cache_not_founds
  id = "faire.audience_profile.cache.not_founds"
}

resource "datadog_metric_tag_configuration" "faire_audience_profile_cache_not_founds" {
  metric_name       = "faire.audience_profile.cache.not_founds"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_ec2_fleet-id",
    "canary_role",
    "container_type",
    "department",
    "env",
    "environment",
    "index_logs",
    "name",
    "node_group",
    "product_area",
    "region",
    "service",
    "service-group",
    "type",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_audience_profile_cache_requests
  id = "faire.audience_profile.cache.requests"
}

resource "datadog_metric_tag_configuration" "faire_audience_profile_cache_requests" {
  metric_name       = "faire.audience_profile.cache.requests"
  metric_type       = "count"
  exclude_tags_mode = false
  tags              = local.audience_profile_cache_full_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_audience_profile_update_events
  id = "faire.audience_profile.update_events"
}

resource "datadog_metric_tag_configuration" "faire_audience_profile_update_events" {
  metric_name       = "faire.audience_profile.update_events"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags = [
    "argo_rollouts_pod_template_hash",
    "availability-zone",
    "aws_ec2_fleet-id",
    "canary_role",
    "container_type",
    "department",
    "env",
    "environment",
    "event",
    "index_logs",
    "name",
    "node_group",
    "product_area",
    "region",
    "service",
    "service-group",
    "type",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_inference_feature_store_transformer_fetches
  id = "faire.inference.feature_store_transformer.fetches"
}

resource "datadog_metric_tag_configuration" "faire_inference_feature_store_transformer_fetches" {
  metric_name       = "faire.inference.feature_store_transformer.fetches"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "cached",
    "deprioritized",
    "env",
    "feature_identifier_type",
    "high_cardinality_cache_enabled",
    "pipeline",
    "region",
    "service",
    "timed_out",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_inference_feature_validation
  id = "faire.inference.feature_validation"
}

resource "datadog_metric_tag_configuration" "faire_inference_feature_validation" {
  metric_name       = "faire.inference.feature_validation"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "feature_name",
    "matches",
    "region",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_inference_pipeline_request_feature_comparison
  id = "faire.inference_pipeline_request.feature.comparison"
}

resource "datadog_metric_tag_configuration" "faire_inference_pipeline_request_feature_comparison" {
  metric_name       = "faire.inference_pipeline_request.feature.comparison"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "feature_name",
    "level",
    "matches",
    "pipeline_name",
    "region",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_post_order_recommender_taxonomy_match_count
  id = "faire.post_order_recommender.taxonomy_match.count"
}

resource "datadog_metric_tag_configuration" "faire_post_order_recommender_taxonomy_match_count" {
  metric_name       = "faire.post_order_recommender.taxonomy_match.count"
  metric_type       = "rate"
  exclude_tags_mode = false
  tags              = local.infra_base_tags

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_post_order_recommender_taxonomy_match_fail
  id = "faire.post_order_recommender.taxonomy_match.fail"
}

resource "datadog_metric_tag_configuration" "faire_post_order_recommender_taxonomy_match_fail" {
  metric_name       = "faire.post_order_recommender.taxonomy_match.fail"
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
    "short_image",
    "version",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_search_bi_suggestion_assembly_count
  id = "faire.search.bi_suggestion_assembly.count"
}

resource "datadog_metric_tag_configuration" "faire_search_bi_suggestion_assembly_count" {
  metric_name       = "faire.search.bi_suggestion_assembly.count"
  metric_type       = "count"
  exclude_tags_mode = false
  tags = [
    "env",
    "suggestion_count",
    "suggestion_type",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_search_reorder_hub_post_ranking_cache_counter
  id = "faire.search.reorder_hub_post_ranking_cache_counter"
}

resource "datadog_metric_tag_configuration" "faire_search_reorder_hub_post_ranking_cache_counter" {
  metric_name       = "faire.search.reorder_hub_post_ranking_cache_counter"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_vendor_matching_match_found
  id = "faire.vendor_matching.match_found"
}

resource "datadog_metric_tag_configuration" "faire_vendor_matching_match_found" {
  metric_name       = "faire.vendor_matching.match_found"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.xgboost_inference_feature_value
  id = "xgboost.inference.feature_value"
}

resource "datadog_metric_tag_configuration" "xgboost_inference_feature_value" {
  metric_name       = "xgboost.inference.feature_value"
  metric_type       = "distribution"
  exclude_tags_mode = false
  tags = [
    "canary_role",
    "container_type",
    "department",
    "env",
    "environment",
    "feature_name",
    "model_name",
    "pod_phase",
    "product_area",
    "region",
    "service",
    "service-group",
    "version",
  ]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_core_ml_model_items
  id = "faire.core_ml.model.items"
}

resource "datadog_metric_tag_configuration" "faire_core_ml_model_items" {
  metric_name       = "faire.core_ml.model.items"
  metric_type       = "count"
  exclude_tags_mode = false
  tags              = ["env"]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_core_ml_model_item_missing_features
  id = "faire.core_ml.model.item_missing_features"
}

resource "datadog_metric_tag_configuration" "faire_core_ml_model_item_missing_features" {
  metric_name       = "faire.core_ml.model.item_missing_features"
  metric_type       = "count"
  exclude_tags_mode = false
  tags              = ["env"]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_core_ml_model_score
  id = "faire.core_ml.model.score"
}

resource "datadog_metric_tag_configuration" "faire_core_ml_model_score" {
  metric_name         = "faire.core_ml.model.score"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = ["env"]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_core_ml_model_calibrated_score
  id = "faire.core_ml.model.calibrated_score"
}

resource "datadog_metric_tag_configuration" "faire_core_ml_model_calibrated_score" {
  metric_name         = "faire.core_ml.model.calibrated_score"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = ["env"]
  include_percentiles = false
}

import {
  to = datadog_metric_tag_configuration.faire_core_ml_model_feature_value
  id = "faire.core_ml.model.feature_value"
}

resource "datadog_metric_tag_configuration" "faire_core_ml_model_feature_value" {
  metric_name         = "faire.core_ml.model.feature_value"
  metric_type         = "distribution"
  exclude_tags_mode   = false
  tags                = ["env"]
  include_percentiles = false
}

# Scylla offline feature store hot partition detection.
#
# Four gauges emitted once per sampling window per pod, 7 tag combinations in total. No partition
# key is ever a tag — hot partition keys go to logs only, because the partition key space is in the
# billions. `version` is disabled on these in code, so dd_dedupe_id is the only per-pod tag left to
# exclude; without this config the indexed cardinality would be 7 x regions x pods.

import {
  to = datadog_metric_tag_configuration.faire_inference_offline_features_store_hot_partition_top_share
  id = "faire.inference.offline_features.store.hot_partition.top_share"
}

resource "datadog_metric_tag_configuration" "faire_inference_offline_features_store_hot_partition_top_share" {
  metric_name       = "faire.inference.offline_features.store.hot_partition.top_share"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_inference_offline_features_store_hot_partition_hottest_rate
  id = "faire.inference.offline_features.store.hot_partition.hottest_rate"
}

resource "datadog_metric_tag_configuration" "faire_inference_offline_features_store_hot_partition_hottest_rate" {
  metric_name       = "faire.inference.offline_features.store.hot_partition.hottest_rate"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_inference_offline_features_store_hot_partition_window_reads
  id = "faire.inference.offline_features.store.hot_partition.window_reads"
}

resource "datadog_metric_tag_configuration" "faire_inference_offline_features_store_hot_partition_window_reads" {
  metric_name       = "faire.inference.offline_features.store.hot_partition.window_reads"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.faire_inference_offline_features_store_hot_partition_sketch_eviction_share
  id = "faire.inference.offline_features.store.hot_partition.sketch_eviction_share"
}

resource "datadog_metric_tag_configuration" "faire_inference_offline_features_store_hot_partition_sketch_eviction_share" {
  metric_name       = "faire.inference.offline_features.store.hot_partition.sketch_eviction_share"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}

import {
  to = datadog_metric_tag_configuration.xgboost_inference_unable_to_calibrate_model_prediction
  id = "xgboost.inference.unable_to_calibrate.model_prediction"
}

resource "datadog_metric_tag_configuration" "xgboost_inference_unable_to_calibrate_model_prediction" {
  metric_name       = "xgboost.inference.unable_to_calibrate.model_prediction"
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
