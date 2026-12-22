package com.faire.catalogs

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.schema_validators.IndexNamesListIncludedColumnsSuppression
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression
import com.faire.persistence.schema_validators.NoAutoIncrementColumnsSuppression
import com.faire.persistence.schema_validators.NoLargeDataTypesSuppression
import com.faire.persistence.schema_validators.NoRedundantIndexSuppression
import com.faire.persistence.schema_validators.NoUnmappedTableSuppression
import com.faire.persistence.schema_validators.UniqueIndexesAreProperlyNamedSuppression

object CatalogsSchemaValidatorModule : KAbstractModule() {
    override fun configure() {
        bindNoRedundantIndexSuppressions()
        bindUniqueIndexNameSuppressions()
        bindNoAutoIncrementColumnsSuppressions()
        bindNoUnmappedTableSuppressions()
        bindNoLargeDataTypesSuppressions()
        bindIndexNamesListIncludedColumnsSuppressions()
        bindIndexesStartWithAllowedColumnTypesSuppressions()
    }

    private fun bindNoRedundantIndexSuppressions() {
        bindSet<NoRedundantIndexSuppression> {
            toInstance(NoRedundantIndexSuppression("product_options", "idx__product_token__lifecycle_state"))
            toInstance(NoRedundantIndexSuppression("products", "idx_brand_token__preorderable_published"))
            toInstance(NoRedundantIndexSuppression("products", "idx_brand_token__lower_trim_name"))
            // Temporary during FD-315628 key migration rollout: idx_product_token intentionally overlaps
            // with the new composite unique index and will be removed after migration finalization.
            toInstance(NoRedundantIndexSuppression("product_customizations", "idx_product_token"))
            // Temporary during FD-315628 key migration rollout: idx_product_token intentionally overlaps
            // with the new composite unique index and will be removed after migration finalization.
            toInstance(NoRedundantIndexSuppression("listing_quality_hero_image_suggestions", "idx_product_token"))
            toInstance(NoRedundantIndexSuppression("product_listing_quality_recommendations", "idx_product_token"))
            // Keep the existing path_identifier index while rolling out the more selective composite index.
            toInstance(NoRedundantIndexSuppression("category_tree_nodes", "idx_path_identifier"))
            // BEGIN temporary suppression for stacked migration PR
            // Context: https://fairewholesale/atlassian.net/browse/FD-315628
            toInstance(NoRedundantIndexSuppression("internal_product_reviews", "unq_product_token__id"))
            toInstance(NoRedundantIndexSuppression("listing_quality_hero_image_suggestions", "unq_product_token__id"))
            toInstance(NoRedundantIndexSuppression("product_certifications", "unq_product_token__token"))
            toInstance(NoRedundantIndexSuppression("product_change_history_entries", "unq_product_token__token"))
            toInstance(NoRedundantIndexSuppression("product_option_available_inventory_units", "unq_product_token__id"))
            toInstance(NoRedundantIndexSuppression("product_listing_quality_metrics", "unq_product_token__id"))
            toInstance(NoRedundantIndexSuppression("product_listing_quality_recommendations", "unq_product_token__id"))
            toInstance(NoRedundantIndexSuppression("product_variation_map_entry_attributes", "unq_product_token__id"))
            toInstance(NoRedundantIndexSuppression("product_taxonomy_type_sources", "unq_product_token__id"))
            toInstance(
                NoRedundantIndexSuppression(
                    "product_variation_map_entry_value_attribute_values",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_creation_sources",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_information",
                    "unq_product_token__id",
                ),
            )
            toInstance(NoRedundantIndexSuppression("product_variation_attribute_optimistic_locks", "unq_product_token__id"))
            toInstance(
                NoRedundantIndexSuppression(
                    "product_swatch_promotion_banner_dismissed",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "products_localized_data",
                    "unq_product_token__locale_id__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_customizations_localized_data",
                    "unq_product_customization_id__locale_id__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_customization_allowed_values_localized_data",
                    "unq_product_customization_allowed_value_id__locale_id__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_geo_restrictions",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_variation_map_entries",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_universe_product_option_prices",
                    "unq_product_token__token",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_variation_map_entry_values",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_taxonomy_attribute_values",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_customizations",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_options",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_tester_prices",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_option_price_violations",
                    "unq_product_token__product_option_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_information_localized_data",
                    "unq_product_information_id__locale_id__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_variation_maps",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_orderability_counts",
                    "unq_product_token__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_variation_map_entry_values_localized_data",
                    "unq_product_variation_map_entry_value_id__locale_id__id",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "products",
                    "unq_token",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "products",
                    "idx_brand_token__token",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_option_creation_sources",
                    "unq_product_option_token",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_option_tax_profiles",
                    "unq_product_option_token",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_option_fulfillment_strategy",
                    "unq__product_option_token",
                ),
            )
            toInstance(
                NoRedundantIndexSuppression(
                    "product_option_fulfillment_preferences",
                    "unq__product_option_token",
                ),
            )
            // Context (FD-315628 PK migration): unq_token__id (token, id) supersedes unq_token (token)
            // on brands until the shorter index is dropped after migration finalization.
            toInstance(NoRedundantIndexSuppression("brands", "unq_token"))
            // END FD-315628 suppressions
        }
    }

    private fun bindUniqueIndexNameSuppressions() {
        bindSet<UniqueIndexesAreProperlyNamedSuppression> {
            // BEGIN FD-315628 suppressions
            // After primary-key promotion, CockroachDB may keep generated unique
            // `*_id_key` indexes. We intentionally suppress naming validation for
            // these generated indexes instead of renaming via index recreation to
            // avoid migration/index-churn overhead in production.
            // Context: https://fairewholesale/atlassian.net/browse/FD-315628
            toInstance(UniqueIndexesAreProperlyNamedSuppression("admin_delisted_products", "admin_delisted_products_id_key"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression("internal_product_reviews", "internal_product_reviews_id_key"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "listing_quality_hero_image_suggestions",
                    "listing_quality_hero_image_suggestions_id_key",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression("product_certifications", "product_certifications_token_key"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_listing_quality_metrics",
                    "product_listing_quality_metrics_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_listing_quality_recommendations",
                    "product_listing_quality_recommendations_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_option_available_inventory_units",
                    "product_option_available_inventory_units_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_taxonomy_type_sources",
                    "product_taxonomy_type_sources_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_attribute_optimistic_locks",
                    "product_variation_attribute_optimistic_locks_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_map_entry_attributes",
                    "product_variation_map_entry_attributes_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_map_entry_value_attribute_values",
                    "product_variation_map_entry_value_attribute_values_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_creation_sources",
                    "product_creation_sources_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_information",
                    "product_information_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_swatch_promotion_banner_dismissed",
                    "product_swatch_promotion_banner_dismissed_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "products_localized_data",
                    "products_localized_data_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_customizations_localized_data",
                    "product_customizations_localized_data_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_customization_allowed_values_localized_data",
                    "product_customization_allowed_values_localized_data_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_geo_restrictions",
                    "product_geo_restrictions_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_map_entries",
                    "product_variation_map_entries_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_universe_product_option_prices",
                    "product_universe_product_option_prices_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_map_entry_values",
                    "product_variation_map_entry_values_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_taxonomy_attribute_values",
                    "product_taxonomy_attribute_values_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_customizations",
                    "product_customizations_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_options",
                    "product_options_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_tester_prices",
                    "product_tester_prices_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_option_price_violations",
                    "product_option_price_violations_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_information_localized_data",
                    "product_information_localized_data_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_maps",
                    "product_variation_maps_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_orderability_counts",
                    "product_orderability_counts_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "product_variation_map_entry_values_localized_data",
                    "product_variation_map_entry_values_localized_data_id_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    "products",
                    "products_id_key",
                ),
            )
            // END FD-315628 suppressions
        }
    }

    private fun bindNoAutoIncrementColumnsSuppressions() {
        bindSet<NoAutoIncrementColumnsSuppression> {
            // These join tables have unmapped ID columns, but we aren't using them.  We could drop if we wanted.
            toInstance(NoAutoIncrementColumnsSuppression("product_image_joins"))
            toInstance(NoAutoIncrementColumnsSuppression("product_option_image_joins"))
            // web_bridge_runs uses token as PK; id column added for Backfila range partitioning
            toInstance(NoAutoIncrementColumnsSuppression("web_bridge_runs"))
        }
    }

    private fun bindNoUnmappedTableSuppressions() {
        bindSet<NoUnmappedTableSuppression> {
            // post_transaction_work is intentionally query-only for the hot durable-work path.
            toInstance(NoUnmappedTableSuppression("post_transaction_work"))
            toInstance(NoUnmappedTableSuppression("inventory_operation_idempotency_keys"))
            // Test tables created by product-change-history integration test fixtures.
            toInstance(NoUnmappedTableSuppression("test_product_change_history_entity"))
            toInstance(NoUnmappedTableSuppression("test_product_reference_entities"))
            toInstance(NoUnmappedTableSuppression("test_product_and_option_reference_entities"))
        }
    }

    private fun bindNoLargeDataTypesSuppressions() {
        bindSet<NoLargeDataTypesSuppression> {
            toInstance(NoLargeDataTypesSuppression("admin_delisted_products", "delist_comment"))
            toInstance(NoLargeDataTypesSuppression("admin_delisted_products", "relist_comment"))
            toInstance(NoLargeDataTypesSuppression("product_collections", "description"))
            toInstance(NoLargeDataTypesSuppression("product_information", "field_content"))
            toInstance(NoLargeDataTypesSuppression("products", "description"))
            toInstance(NoLargeDataTypesSuppression("products", "machine_translated_english_description"))
            toInstance(NoLargeDataTypesSuppression("translated_strings", "text"))
        }
    }

    private fun bindIndexNamesListIncludedColumnsSuppressions() {
        bindSet<IndexNamesListIncludedColumnsSuppression> {
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_options",
                    indexName = "idx_brand_token__gtin__lifecycle_state__token",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_variation_map_entry_values",
                    indexName = "unq_product_token__entry_name__value",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "translations",
                    indexName = "idx__entity_mapping_id__string_id__locale_id__source__id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "batch_operation_items",
                    indexName = "unq_batch_operation_id",
                ),
            )
        }
    }

    private fun bindIndexesStartWithAllowedColumnTypesSuppressions() {
        bindSet<IndexesStartWithAllowedColumnTypesSuppression> {
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "admin_delisted_products",
                    indexName = "idx_relisted_at__brand_token__product_token",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "batch_operation_items",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "batch_operations",
                    indexName = "idx_updated_at",
                ),
            )
            // idx_next_expiration_at is hash-sharded, so the sequential timestamp is not a hotspot, but the
            // validator only sees the user-declared columns and not the leading shard column.
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "brand_pricing_issue_cooldowns",
                    indexName = "idx_next_expiration_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "msrp_violation_appeals",
                    indexName = "idx_decided_at__decision_email_sent_at__token",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "pricing_violation_audits",
                    indexName = "idx_updated_at__brand_token__token",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_based_collection_items",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_based_collections",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_creation_sources",
                    indexName = "product_creation_sources_created_at_idx",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_creation_sources",
                    indexName = "product_creation_sources_updated_at_idx",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_listing_quality_recommendation_batches",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_listing_quality_recommendation_descriptions",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_listing_quality_recommendation_hero_images",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_listing_quality_recommendation_titles",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_listing_quality_recommendations",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_option_gmv",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_option_tax_profiles",
                    indexName = "idx_updated_at",
                ),
            )

            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_options",
                    indexName = "idx_backordered_until_date__state",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_tax_profile_entries",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_tax_profiles",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_taxonomy_attribute_values_localized_data",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "product_universe_product_option_prices",
                    indexName = "idx_updated_at__brand_token__token",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "products",
                    indexName = "idx__expected_ship_date",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "products",
                    indexName = "idx__order_by_date",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "products",
                    indexName = "idx_backordered_until_date__state",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "products",
                    indexName = "idx_created_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "products",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "task_runs",
                    indexName = "idx_name_completed_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "task_runs",
                    indexName = "idx_started_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "test_localizable_entities",
                    indexName = "idx_created_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "test_localizable_entities",
                    indexName = "idx_updated_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "test_localizable_entities_localized_data",
                    indexName = "idx_updated_at",
                ),
            )
        }
    }
}
