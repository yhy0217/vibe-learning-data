package com.faire.carts

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.schema_validators.IndexNamesListIncludedColumnsSuppression
import com.faire.persistence.schema_validators.IndexesOnTokensAreUniqueSuppression
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression
import com.faire.persistence.schema_validators.NoAutoIncrementColumnsSuppression
import com.faire.persistence.schema_validators.NoRedundantIndexSuppression
import com.faire.persistence.schema_validators.NoUnmappedTableSuppression
import com.faire.persistence.schema_validators.UniqueIndexesAreProperlyNamedSuppression

internal object CartsSchemaValidatorSuppressionsModule : KAbstractModule() {
    override fun configure() {
        bindSet<NoRedundantIndexSuppression> {
            toInstance(
                NoRedundantIndexSuppression(
                    tableName = "promotional_discount_matching_caps",
                    indexName = "promotional_discount_matching_caps_promotional_event_key_idx",
                ),
            )
        }
        bindSet<IndexesOnTokensAreUniqueSuppression> {
            toInstance(
                IndexesOnTokensAreUniqueSuppression(
                    tableName = "product_customizations",
                    indexName = "product_customizations_token_idx",
                ),
            )
        }
        bindSet<IndexNamesListIncludedColumnsSuppression> {
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_carts",
                    indexName = "brand_carts_state_cart_token_last_updated_by_retailer_at_idx",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_carts",
                    indexName = "idx__cart_token__brand_token",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_orders",
                    indexName = "brand_orders_retailer_token_shipping_address_country_idx",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "cart_items",
                    indexName = "idx_cart_token__has_positive_quantity__added_to_cart_at",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "cart_items",
                    indexName = "idx_cart_token__has_positive_quantity__brand_token",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "cart_items",
                    indexName = "idx_cart_token__quantity__brand_token",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "offers",
                    indexName = "offers_retailer_token_name_state_expire_at_idx",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_customizations",
                    indexName = "product_customizations_token_idx",
                ),
            )
        }
        bindSet<UniqueIndexesAreProperlyNamedSuppression> {
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "account_users",
                    indexName = "account_users_brand_token_user_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "account_users",
                    indexName = "account_users_retailer_token_user_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "brand_cart_collaborators",
                    indexName = "brand_cart_collaborators_brand_cart_token_user_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "brand_cart_requested_reviewers",
                    indexName = "brand_cart_requested_reviewers_review_event_token_requested_from_token_key",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "brand_carts", indexName = "brand_carts_id_key"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "brand_carts",
                    indexName = "brand_carts_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "brand_customers",
                    indexName = "brand_customers_email_address_brand_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "brand_orders",
                    indexName = "brand_orders_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "brand_relationships",
                    indexName = "brand_relationships_token_key",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "cart_items", indexName = "cart_items_id_key"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "cart_items", indexName = "cart_items_token_key"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "carts", indexName = "carts_id_key"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "offers", indexName = "offers_token_key"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "orders", indexName = "orders_token_key"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "product_based_collection_items",
                    indexName = "product_based_collection_items_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "product_based_collection_promo",
                    indexName = "product_based_collection_promo_token_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "product_collection_items",
                    indexName = "product_collection_items_token_key",
                ),
            )
            @Suppress("MaxLineLength")
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "promotional_discount_matching_caps",
                    indexName = "promotional_discount_matching_caps_promotional_event_key_configuration_type_brand_audience_criteria_retailer_audience_criteria_key",
                ),
            )
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "shipping_regions",
                    indexName = "shipping_regions_country_state_or_province_key",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression(tableName = "tax_details", indexName = "idx_token"))
        }

        bindSet<NoAutoIncrementColumnsSuppression> {
            toInstance(NoAutoIncrementColumnsSuppression("task_runs"))
            toInstance(NoAutoIncrementColumnsSuppression("global_holidays", "rowid"))
        }

        bindSet<NoUnmappedTableSuppression> {
            toInstance(NoUnmappedTableSuppression("category_tree_node_brands_v2"))
        }

        bindSet<IndexesStartWithAllowedColumnTypesSuppression> {
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "auto_moved_brand_carts_cooldown",
                    indexName = "auto_moved_brand_carts_cooldown_undo_date_idx",
                ),
            )
            // Tier-3 of CartsNewArrivalsBrandFetcherDataLoader
            // (BrandQueries.findNonFeaturedBrandsWithFDIncentive) filters brand_accounts on
            // featured_new_arrivals_start_at IS NULL AND fd_adoption_incentive_completed_at >= cutoff.
            // None of the existing brand_accounts indexes (pkey on token, composite on
            // brand_token+featured_new_arrivals_start_at) cover this filter, so we add a
            // single-column index on fd_adoption_incentive_completed_at. The index is
            // intentionally timestamp-leading; suppress the CRDB validator for it, matching
            // the equivalent fix in the monolith (#254178), search (#254925) and layout
            // (#254926) services.
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "brand_accounts",
                    indexName = "idx_brand_accounts_fd_adoption_incentive_completed_at",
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
                    tableName = "task_runs",
                    indexName = "idx_name_completed_at",
                ),
            )
            toInstance(IndexesStartWithAllowedColumnTypesSuppression(tableName = "task_runs", indexName = "idx_started_at"))
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "cart_shipping_cost_estimates",
                    indexName = "idx_last_estimated_at",
                ),
            )
        }
    }
}
