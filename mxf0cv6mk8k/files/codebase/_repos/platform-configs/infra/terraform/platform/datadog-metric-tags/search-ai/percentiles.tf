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
  to = datadog_metric_tag_configuration.brand_similarity_score
  id = "brand_similarity_score"
}

resource "datadog_metric_tag_configuration" "brand_similarity_score" {
  metric_name       = "brand_similarity_score"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.deep_learning_inference_output
  id = "deep_learning.inference.output"
}

resource "datadog_metric_tag_configuration" "deep_learning_inference_output" {
  metric_name       = "deep_learning.inference.output"
  metric_type       = "distribution"
  exclude_tags_mode = false
  tags = [
    "canary_role",
    "env",
    "environment",
    "model_name",
    "region",
    "service",
    "service-group",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_ads_auction_latency_distribution
  id = "faire.ads.auction.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_ads_auction_latency_distribution" {
  metric_name       = "faire.ads.auction.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_ads_targeting_latency_distribution
  id = "faire.ads.targeting.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_ads_targeting_latency_distribution" {
  metric_name       = "faire.ads.targeting.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_brand_page_search_suggestions_query_latency
  id = "faire.brand_page_search_suggestions.query_latency"
}

resource "datadog_metric_tag_configuration" "faire_brand_page_search_suggestions_query_latency" {
  metric_name       = "faire.brand_page_search_suggestions.query_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_deep_learning_inference_calibrated_output
  id = "faire.deep_learning.inference.calibrated_output"
}

resource "datadog_metric_tag_configuration" "faire_deep_learning_inference_calibrated_output" {
  metric_name       = "faire.deep_learning.inference.calibrated_output"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_encoding_serializer_size
  id = "faire.encoding_serializer.size"
}

resource "datadog_metric_tag_configuration" "faire_encoding_serializer_size" {
  metric_name       = "faire.encoding_serializer.size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_feature_store_transformer
  id = "faire.inference.feature_store_transformer"
}

resource "datadog_metric_tag_configuration" "faire_inference_feature_store_transformer" {
  metric_name       = "faire.inference.feature_store_transformer"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_feature_value
  id = "faire.inference.feature_value"
}

resource "datadog_metric_tag_configuration" "faire_inference_feature_value" {
  metric_name       = "faire.inference.feature_value"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_offline_features_get_offline_features_v2
  id = "faire.inference.offline_features.get_offline_features_v2"
}

resource "datadog_metric_tag_configuration" "faire_inference_offline_features_get_offline_features_v2" {
  metric_name       = "faire.inference.offline_features.get_offline_features_v2"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_real_time_entity_feature_transformer
  id = "faire.inference.real_time_entity_feature_transformer"
}

resource "datadog_metric_tag_configuration" "faire_inference_real_time_entity_feature_transformer" {
  metric_name       = "faire.inference.real_time_entity_feature_transformer"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_test_product_search_pipeline
  id = "faire.inference.test_product_search_pipeline"
}

resource "datadog_metric_tag_configuration" "faire_inference_test_product_search_pipeline" {
  metric_name       = "faire.inference.test_product_search_pipeline"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_knowledge_graph_nux_pinecone_search_score
  id = "faire.knowledge_graph.nux.pinecone_search.score"
}

resource "datadog_metric_tag_configuration" "faire_knowledge_graph_nux_pinecone_search_score" {
  metric_name         = "faire.knowledge_graph.nux.pinecone_search.score"
  metric_type         = "distribution"
  tags                = []
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_knowledge_graph_nux_pinecone_search_latency
  id = "faire.knowledge_graph.nux.pinecone_search.latency"
}

resource "datadog_metric_tag_configuration" "faire_knowledge_graph_nux_pinecone_search_latency" {
  metric_name         = "faire.knowledge_graph.nux.pinecone_search.latency"
  metric_type         = "distribution"
  tags                = []
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_knowledge_graph_nux_voyageai_embedding_latency
  id = "faire.knowledge_graph.nux.voyageai_embedding.latency"
}

resource "datadog_metric_tag_configuration" "faire_knowledge_graph_nux_voyageai_embedding_latency" {
  metric_name         = "faire.knowledge_graph.nux.voyageai_embedding.latency"
  metric_type         = "distribution"
  tags                = []
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_knowledge_graph_website_scrape_latency
  id = "faire.knowledge_graph.website_scrape.latency"
}

resource "datadog_metric_tag_configuration" "faire_knowledge_graph_website_scrape_latency" {
  metric_name         = "faire.knowledge_graph.website_scrape.latency"
  metric_type         = "distribution"
  tags                = ["operation_type"]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_laika_searcher_query_wall_time_ns
  id = "faire.laika.searcher.query.wall_time_ns"
}

resource "datadog_metric_tag_configuration" "faire_laika_searcher_query_wall_time_ns" {
  metric_name       = "faire.laika.searcher.query.wall_time_ns"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_laika_searcher_query_prepare_wall_time_ns
  id = "faire.laika.searcher.query.prepare.wall_time_ns"
}

resource "datadog_metric_tag_configuration" "faire_laika_searcher_query_prepare_wall_time_ns" {
  metric_name       = "faire.laika.searcher.query.prepare.wall_time_ns"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_laika_searcher_query_match_wall_time_ns
  id = "faire.laika.searcher.query.match.wall_time_ns"
}

resource "datadog_metric_tag_configuration" "faire_laika_searcher_query_match_wall_time_ns" {
  metric_name       = "faire.laika.searcher.query.match.wall_time_ns"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_laika_searcher_query_hydrate_wall_time_ns
  id = "faire.laika.searcher.query.hydrate.wall_time_ns"
}

resource "datadog_metric_tag_configuration" "faire_laika_searcher_query_hydrate_wall_time_ns" {
  metric_name       = "faire.laika.searcher.query.hydrate.wall_time_ns"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_laika_searcher_query_encode_wall_time_ns
  id = "faire.laika.searcher.query.encode.wall_time_ns"
}

resource "datadog_metric_tag_configuration" "faire_laika_searcher_query_encode_wall_time_ns" {
  metric_name       = "faire.laika.searcher.query.encode.wall_time_ns"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_layout_server_driven_ui_page_composers_execution_duration
  id = "faire.layout.server_driven_ui_page_composers.execution_duration"
}

resource "datadog_metric_tag_configuration" "faire_layout_server_driven_ui_page_composers_execution_duration" {
  metric_name       = "faire.layout.server_driven_ui_page_composers.execution_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_layout_compiler_layout_step_execution_duration
  id = "faire.layout_compiler.layout_step.execution_duration"
}

resource "datadog_metric_tag_configuration" "faire_layout_compiler_layout_step_execution_duration" {
  metric_name       = "faire.layout_compiler.layout_step.execution_duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_post_order_recommender_product_lead_time
  id = "faire.post_order_recommender.product.lead_time"
}

resource "datadog_metric_tag_configuration" "faire_post_order_recommender_product_lead_time" {
  metric_name       = "faire.post_order_recommender.product.lead_time"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_post_ranking_cache_read_latency
  id = "faire.post_ranking_cache.read_latency"
}

resource "datadog_metric_tag_configuration" "faire_post_ranking_cache_read_latency" {
  metric_name       = "faire.post_ranking_cache.read_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_query_total_length
  id = "faire.query.total_length"
}

resource "datadog_metric_tag_configuration" "faire_query_total_length" {
  metric_name       = "faire.query.total_length"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_query_transformer_transform
  id = "faire.query_transformer.transform"
}

resource "datadog_metric_tag_configuration" "faire_query_transformer_transform" {
  metric_name       = "faire.query_transformer.transform"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_query_context_real_time_inference_total_time
  id = "faire.queryContextRealTimeInference.totalTime"
}

resource "datadog_metric_tag_configuration" "faire_query_context_real_time_inference_total_time" {
  metric_name       = "faire.queryContextRealTimeInference.totalTime"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_recommendation_num_offensive_products_filtered
  id = "faire.recommendation.num_offensive_products_filtered"
}

resource "datadog_metric_tag_configuration" "faire_recommendation_num_offensive_products_filtered" {
  metric_name       = "faire.recommendation.num_offensive_products_filtered"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_search_deep_learning_model_transformer
  id = "faire.inference.search_deep_learning_model_transformer"
}

resource "datadog_metric_tag_configuration" "faire_inference_search_deep_learning_model_transformer" {
  metric_name       = "faire.inference.search_deep_learning_model_transformer"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_bi_supply_validation_distribution
  id = "faire.search.bi_supply_validation.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_bi_supply_validation_distribution" {
  metric_name       = "faire.search.bi_supply_validation.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_cache_elasticsearch_product_catnav_query_latency
  id = "faire.search.cache.elasticsearch.product_catnav_query.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_cache_elasticsearch_product_catnav_query_latency" {
  metric_name       = "faire.search.cache.elasticsearch.product_catnav_query.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_cache_query_processor_recorder_latency
  id = "faire.search.cache.query_processor.recorder_latency"
}

resource "datadog_metric_tag_configuration" "faire_search_cache_query_processor_recorder_latency" {
  metric_name       = "faire.search.cache.query_processor.recorder_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_document_store_load_records_latency
  id = "faire.search.document_store.load_records.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_document_store_load_records_latency" {
  metric_name       = "faire.search.document_store.load_records.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_document_store_update_document_latency
  id = "faire.search.document_store.update_document.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_document_store_update_document_latency" {
  metric_name       = "faire.search.document_store.update_document.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_elasticsearch_document_store_parse_results
  id = "faire.search.elasticsearch.document_store.parse_results"
}

resource "datadog_metric_tag_configuration" "faire_search_elasticsearch_document_store_parse_results" {
  metric_name       = "faire.search.elasticsearch.document_store.parse_results"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_elasticsearch_indexer_debounced_indexing_latency
  id = "faire.search.elasticsearch.indexer.debounced_indexing.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_elasticsearch_indexer_debounced_indexing_latency" {
  metric_name       = "faire.search.elasticsearch.indexer.debounced_indexing.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_elasticsearch_indexer_end_to_end_latency
  id = "faire.search.elasticsearch.indexer.end_to_end_latency"
}

resource "datadog_metric_tag_configuration" "faire_search_elasticsearch_indexer_end_to_end_latency" {
  metric_name       = "faire.search.elasticsearch.indexer.end_to_end_latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_auction_server_bid_persistence_candidate_size_distribution
  id = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.auction_server_bid_persistence.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_auction_server_bid_persistence_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.auction_server_bid_persistence.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_auction_server_bid_persistence_latency_distribution
  id = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.auction_server_bid_persistence.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_auction_server_bid_persistence_latency_distribution" {
  metric_name       = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.auction_server_bid_persistence.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_candidate_size_distribution
  id = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_latency_distribution
  id = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_auction_client_execution_auction_server_execution_latency_distribution" {
  metric_name       = "faire.search.funnel.root.auction.auction_client_execution.auction_server_execution.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_auction_client_execution_candidate_size_distribution
  id = "faire.search.funnel.root.auction.auction_client_execution.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_auction_client_execution_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.auction.auction_client_execution.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_auction_client_execution_latency_distribution
  id = "faire.search.funnel.root.auction.auction_client_execution.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_auction_client_execution_latency_distribution" {
  metric_name       = "faire.search.funnel.root.auction.auction_client_execution.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_candidate_size_distribution
  id = "faire.search.funnel.root.auction.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.auction.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_auction_latency_distribution
  id = "faire.search.funnel.root.auction.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_auction_latency_distribution" {
  metric_name       = "faire.search.funnel.root.auction.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_blending_hydrate_candidates_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.blending.hydrate_candidates.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_blending_hydrate_candidates_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.blending.hydrate_candidates.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_blending_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.blending.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_blending_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.blending.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_pre_query_metadata_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.pre_query_metadata.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_pre_query_metadata_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.pre_query_metadata.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_query_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.query.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_query_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.query.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_query_query_context_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.query.query_context.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_query_query_context_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.query.query_context.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_query_query_execution_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.query.query_execution.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_query_query_execution_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.query.query_execution.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_candidate_retrieval_query_query_plan_latency_distribution
  id = "faire.search.funnel.root.candidate_retrieval.query.query_plan.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_candidate_retrieval_query_query_plan_latency_distribution" {
  metric_name       = "faire.search.funnel.root.candidate_retrieval.query.query_plan.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_latency_distribution
  id = "faire.search.funnel.root.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_latency_distribution" {
  metric_name       = "faire.search.funnel.root.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_post_retrieval_filters_candidate_size_distribution
  id = "faire.search.funnel.root.post_retrieval_filters.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_post_retrieval_filters_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.post_retrieval_filters.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_post_retrieval_filters_latency_distribution
  id = "faire.search.funnel.root.post_retrieval_filters.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_post_retrieval_filters_latency_distribution" {
  metric_name       = "faire.search.funnel.root.post_retrieval_filters.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_ranking_candidate_size_distribution
  id = "faire.search.funnel.root.ranking.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_ranking_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.ranking.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_ranking_execute_ranker_candidate_size_distribution
  id = "faire.search.funnel.root.ranking.execute_ranker.candidate.size.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_ranking_execute_ranker_candidate_size_distribution" {
  metric_name       = "faire.search.funnel.root.ranking.execute_ranker.candidate.size.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_ranking_execute_ranker_latency_distribution
  id = "faire.search.funnel.root.ranking.execute_ranker.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_ranking_execute_ranker_latency_distribution" {
  metric_name       = "faire.search.funnel.root.ranking.execute_ranker.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_funnel_root_ranking_latency_distribution
  id = "faire.search.funnel.root.ranking.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_funnel_root_ranking_latency_distribution" {
  metric_name       = "faire.search.funnel.root.ranking.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_brands_shadow_es_result_size
  id = "faire.search.laika.brands.shadow.es_result_size"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_brands_shadow_es_result_size" {
  metric_name       = "faire.search.laika.brands.shadow.es_result_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_brands_shadow_jaccard
  id = "faire.search.laika.brands.shadow.jaccard"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_brands_shadow_jaccard" {
  metric_name       = "faire.search.laika.brands.shadow.jaccard"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_brands_shadow_laika_result_size
  id = "faire.search.laika.brands.shadow.laika_result_size"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_brands_shadow_laika_result_size" {
  metric_name       = "faire.search.laika.brands.shadow.laika_result_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_brands_shadow_latency_ms
  id = "faire.search.laika.brands.shadow.latency_ms"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_brands_shadow_latency_ms" {
  metric_name       = "faire.search.laika.brands.shadow.latency_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_brands_shadow_spearman
  id = "faire.search.laika.brands.shadow.spearman"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_brands_shadow_spearman" {
  metric_name       = "faire.search.laika.brands.shadow.spearman"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_query_retrieval_latency_ms
  id = "faire.search.laika.query_retrieval.latency_ms"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_query_retrieval_latency_ms" {
  metric_name       = "faire.search.laika.query_retrieval.latency_ms"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_ranking_job_features_compute_job_sampling
  id = "faire.search.ranking.job.features_compute_job_sampling"
}

resource "datadog_metric_tag_configuration" "faire_search_ranking_job_features_compute_job_sampling" {
  metric_name       = "faire.search.ranking.job.features_compute_job_sampling"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_composite_searcher_organic_and_ads_latency_delta
  id = "faire.search.realtimeCompositeSearcher.organicAndAdsLatencyDelta"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_composite_searcher_organic_and_ads_latency_delta" {
  metric_name       = "faire.search.realtimeCompositeSearcher.organicAndAdsLatencyDelta"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_composite_searcher_retrieve_and_rank_latency
  id = "faire.search.realtimeCompositeSearcher.retrieveAndRankLatency"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_composite_searcher_retrieve_and_rank_latency" {
  metric_name       = "faire.search.realtimeCompositeSearcher.retrieveAndRankLatency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_indexing_debouncer_bookkeeping_latency
  id = "faire.search.realtime_indexing.debouncer.bookkeeping.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_indexing_debouncer_bookkeeping_latency" {
  metric_name       = "faire.search.realtime_indexing.debouncer.bookkeeping.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_indexing_debouncer_consume_latency
  id = "faire.search.realtime_indexing.debouncer.consume.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_indexing_debouncer_consume_latency" {
  metric_name       = "faire.search.realtime_indexing.debouncer.consume.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_indexing_debouncer_load_pending_products_latency
  id = "faire.search.realtime_indexing.debouncer.load_pending_products.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_indexing_debouncer_load_pending_products_latency" {
  metric_name       = "faire.search.realtime_indexing.debouncer.load_pending_products.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_indexing_debouncer_publish_latency
  id = "faire.search.realtime_indexing.debouncer.publish.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_indexing_debouncer_publish_latency" {
  metric_name       = "faire.search.realtime_indexing.debouncer.publish.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_realtime_ranker_candidate_size
  id = "faire.search.realtime_ranker.candidate_size"
}

resource "datadog_metric_tag_configuration" "faire_search_realtime_ranker_candidate_size" {
  metric_name       = "faire.search.realtime_ranker.candidate_size"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.xgboost_inference_output
  id = "xgboost.inference.output"
}

resource "datadog_metric_tag_configuration" "xgboost_inference_output" {
  metric_name       = "xgboost.inference.output"
  metric_type       = "distribution"
  exclude_tags_mode = false
  tags = [
    "canary_role",
    "env",
    "environment",
    "model_name",
    "region",
    "service",
    "service-group",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_ranking_two_pass_multi_task_model_executor_latency_distribution
  id = "faire.search.ranking.two_pass_multi_task_model_executor.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_ranking_two_pass_multi_task_model_executor_latency_distribution" {
  metric_name       = "faire.search.ranking.two_pass_multi_task_model_executor.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
    "pod_name",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_ads_candidate_scoring_model_latency_distribution
  id = "faire.search.ads.candidate_scoring_model.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_ads_candidate_scoring_model_latency_distribution" {
  metric_name       = "faire.search.ads.candidate_scoring_model.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_xgboost4j_booster_inplace_predict
  id = "faire.xgboost4j.booster.inplace_predict"
}

resource "datadog_metric_tag_configuration" "faire_xgboost4j_booster_inplace_predict" {
  metric_name       = "faire.xgboost4j.booster.inplace_predict"
  metric_type       = "distribution"
  exclude_tags_mode = false
  tags = [
    "env",
    "model",
    "region",
    "service",
    "service-group",
    "version",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_async_search_request_latency_distribution
  id = "faire.search.async_search_request.latency.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_async_search_request_latency_distribution" {
  metric_name       = "faire.search.async_search_request.latency.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_ads_stoprate_latency_headroom_distribution
  id = "faire.ads.stoprate_latency_headroom.distribution"
}

resource "datadog_metric_tag_configuration" "faire_ads_stoprate_latency_headroom_distribution" {
  metric_name       = "faire.ads.stoprate_latency_headroom.distribution"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_inference_pipeline_lazy_construction_duration
  id = "faire.inference.pipeline.lazy_construction.duration"
}

resource "datadog_metric_tag_configuration" "faire_inference_pipeline_lazy_construction_duration" {
  metric_name       = "faire.inference.pipeline.lazy_construction.duration"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_suggestions_feature_extraction_latency
  id = "faire.search.suggestions.feature_extraction.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_suggestions_feature_extraction_latency" {
  metric_name       = "faire.search.suggestions.feature_extraction.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}

import {
  to = datadog_metric_tag_configuration.faire_search_laika_shadow_all_brands_embedding_latency
  id = "faire.search.laika_shadow.all_brands_embedding.latency"
}

resource "datadog_metric_tag_configuration" "faire_search_laika_shadow_all_brands_embedding_latency" {
  metric_name       = "faire.search.laika_shadow.all_brands_embedding.latency"
  metric_type       = "distribution"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}
