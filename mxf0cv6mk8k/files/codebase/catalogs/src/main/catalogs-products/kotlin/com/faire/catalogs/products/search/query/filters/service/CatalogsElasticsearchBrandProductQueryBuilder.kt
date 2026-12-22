package com.faire.catalogs.products.search.query.filters.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductSelection
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.ACTIVE
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.BACKORDERED
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.DRAFT
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.INACTIVE
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.LOW_STOCK
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.OUT_OF_STOCK
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.PUBLISHED
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.SELLING_FAST
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.STATE_CATEGORY_UNKNOWN
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory.UNPUBLISHED
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import com.faire.vendor.elastic.elasticsearch.aggregations.ElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.aggregations.FilterElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.aggregations.TermsElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOrder
import com.faire.vendor.elastic.elasticsearch.sorting.FieldElasticsearchSortOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This class is responsible for building the [ElasticsearchQueryBuilder] for the
 * [BrandProductFilter]s in the [InternalProductFilters].
 *
 * It will build a query for each filter and combine them with AND.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchBrandProductQueryBuilder @Inject constructor(
    private val queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
    private val settings: Settings,
) {
    /**
     * Builds the Elasticsearch query for the brand product filters.
     *
     * @param brandToken The token representing the brand.
     * @param filters The internal product filters containing brand product filters.
     * @return An [ElasticsearchQueryBuilder] that represents the combined query.
     */
    fun build(
        brandToken: Token<BRAND>,
        filters: InternalProductFilters = InternalProductFilters(),
    ): ElasticsearchQueryBuilder {
        val queryBuilders = mutableListOf<ElasticsearchQueryBuilder>(
            buildBaseQuery(brandToken),
        )

        if (filters.state != null) {
            val excludeDormant = filters.state == OUT_OF_STOCK && excludesDormantFromOutOfStock(brandToken)
            queryBuilders.add(buildStateFilter(filters.state, excludeDormant))
        }

        if (filters.webBridgeImportJobTokens.isNotEmpty()) {
            queryBuilders.add(buildWebBridgeImportJobTokensFilter(filters.webBridgeImportJobTokens))
        }

        if (filters.productTokens.isNotEmpty()) {
            queryBuilders.add(buildProductTokensFilter(filters.productTokens))
        }

        if (filters.selection != null) {
            queryBuilders.addAll(buildSelectionFilters(brandToken, filters.selection))
        }

        val (preorderableFilters, otherFilters) = filters.brandProductFilters
            .partition { it.productViewColumn == BrandProductFilter.ProductViewColumn.PREORDERABLE }
        val (fulfilledByFilters, remainingFilters) = otherFilters
            .partition { it.productViewColumn == BrandProductFilter.ProductViewColumn.FULFILLED_BY }
        val (publishReadinessFilters, columnFilters) = remainingFilters
            .partition { it.productViewColumn == BrandProductFilter.ProductViewColumn.IS_READY_TO_PUBLISH }
        queryBuilders.addAll(columnFilters.mapNotNull { it.toElasticsearchQueryBuilder() })
        if (fulfilledByFilters.isNotEmpty() && !isFbfMultiLocationEnabled(brandToken)) {
            queryBuilders.addAll(FulfilledByFilterQueryResolver.resolve(fulfilledByFilters, queryBuilderFactory))
        }
        val preorderableQuery = PreorderableFilterQueryResolver.resolve(preorderableFilters, queryBuilderFactory)
        if (preorderableQuery != null) {
            queryBuilders.add(preorderableQuery)
        }
        val publishReadinessQuery = PublishReadinessFilterQueryResolver.resolve(publishReadinessFilters, queryBuilderFactory)
        if (publishReadinessQuery != null) {
            queryBuilders.add(publishReadinessQuery)
        }

        if (!filters.query.isNullOrEmpty()) {
            queryBuilders.add(buildQueryFilter(filters))
        }

        if (filters.isBrandBestseller != null) {
            queryBuilders.add(buildBrandBestsellerFilter(filters.isBrandBestseller))
        }

        return queryBuilders.fold(queryBuilderFactory.create()) { queryBuilder, newQueryBuilder ->
            queryBuilder.filter(newQueryBuilder)
        }
    }

    /**
     * Creates an aggregation configuration for getting counts by state category.
     *
     * @param brandToken The token representing the brand, used to read per-brand state-filter gates.
     * @return A list of [ElasticsearchAggregation] for state category counts.
     */
    fun buildStateAggregations(brandToken: Token<BRAND>): List<ElasticsearchAggregation> {
        val excludeDormant = excludesDormantFromOutOfStock(brandToken)
        return STATE_CATEGORIES.map { stateCategory ->
            val stateFilter = buildStateFilter(stateCategory, excludeDormant)
            FilterElasticsearchAggregation(
                name = stateCategory.name,
                filter = stateFilter,
            )
        }
    }

    /**
     * Converts the SortBy enum to appropriate Elasticsearch sort options.
     *
     * @param sortBy The SortBy enum value determining how to sort results.
     * @return A list of ElasticsearchSortOption used for sorting query results.
     */
    fun buildSortOptions(sortBy: SortBy): List<ElasticsearchSortOption> {
        return when (sortBy) {
            SortBy.A_TO_Z -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.NAME_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            SortBy.Z_TO_A -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.NAME_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            SortBy.LAST_MODIFIED -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_UPDATED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            SortBy.PUBLISHED_FIRST -> listOf(
                // First sort by published state - PUBLISHED = 1, others = 0
                FieldElasticsearchSortOption(
                    field = IndexedProduct.LIFECYCLE_STATE,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                // Then sort by creation date
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            SortBy.CREATED_FIRST -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
            )
            SortBy.PRODUCT_ARRANGEMENT -> buildKeysetSortOptions(sortBy)
            // Legacy sorting options (kept for backward compatibility)
            SortBy.BEST_SCORE_FIRST, SortBy.BEST_SCORE_LAST -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.NAME_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
        }
    }

    /**
     * Sort options for keyset pagination. Every sort ends in a unique tie-breaker so export paging matches
     * monolith bulk export ordering (`BrandCatalogIterator`). A_TO_Z is kept separate from [buildSortOptions]
     * so offset-paginated brand portal search is unchanged.
     */
    fun buildKeysetSortOptions(sortBy: SortBy): List<ElasticsearchSortOption> {
        return when (sortBy) {
            SortBy.A_TO_Z -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.NAME_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_TOKEN,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            SortBy.PRODUCT_ARRANGEMENT -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.MAKER_RELATIVE_POSITION,
                    sortOrder = ElasticsearchSortOrder.ASC,
                    missing = FieldElasticsearchSortOption.MISSING_LAST,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.NAME_KEYWORD,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_TOKEN,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            else -> throw IllegalArgumentException("Keyset pagination is only supported for A_TO_Z and PRODUCT_ARRANGEMENT")
        }
    }

    private fun buildBaseQuery(
        brandToken: Token<BRAND>,
    ): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedProduct.BRAND_TOKEN,
            fieldValue = brandToken.id,
        ).addNotEq(
            fieldName = IndexedProduct.LIFECYCLE_STATE,
            fieldValue = Product.LifecycleState.SOFT_DELETED.name,
        )
    }

    private fun buildQueryFilter(filters: InternalProductFilters): ElasticsearchQueryBuilder {
        val query = filters.query ?: return queryBuilderFactory.create()

        return queryBuilderFactory.create()
            .should(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedProduct.NAME_WILDCARD,
                    fieldValue = "*$query*",
                    caseInsensitive = true,
                ),
            )
            .should(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedProduct.OPTION_NAME_WILDCARD,
                    fieldValue = "*$query*",
                    caseInsensitive = true,
                ),
            )
            .should(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedProduct.OPTION_SKU_WILDCARD,
                    fieldValue = "*$query*",
                    caseInsensitive = true,
                ),
            )
    }

    /**
     * Builds a filter query for a specific state category.
     *
     * @param stateCategory The state category to filter by.
     * @param excludeDormant Whether [OUT_OF_STOCK] drops products whose dormancy eligibility is `true`. Ignored by
     *   every other category.
     * @return An [ElasticsearchQueryBuilder] that represents the state filter.
     */
    private fun buildStateFilter(stateCategory: StateCategory, excludeDormant: Boolean): ElasticsearchQueryBuilder {
        return when (stateCategory) {
            DRAFT -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.DRAFT.name,
                )
            ACTIVE -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.PUBLISHED.name,
                )
                .addEq(
                    fieldName = IndexedProduct.STATE,
                    fieldValue = Product.State.FOR_SALE.name,
                )
            INACTIVE -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.UNPUBLISHED.name,
                )
            OUT_OF_STOCK -> buildOutOfStockFilter(excludeDormant)
            BACKORDERED -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.PUBLISHED.name,
                )
                .addEq(
                    fieldName = IndexedProduct.STATE,
                    fieldValue = Product.State.SALES_PAUSED.name,
                )
                .addEq(
                    fieldName = IndexedProduct.BACKORDERABLE,
                    fieldValue = true,
                )
            PUBLISHED -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.PUBLISHED.name,
                )
            UNPUBLISHED -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.UNPUBLISHED.name,
                )
            LOW_STOCK -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.INVENTORY_STATUS,
                    fieldValue = ProductInventoryStatus.LOW_STOCK.name,
                )
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.PUBLISHED.name,
                )
                // STATE = FOR_SALE (not just != NOT_FOR_SALE). Mirrors the JVM-side eligibility
                // predicate in `ProductSignalsBuilder.isLowStockChipEligible` so chip count =
                // badge count. A LOW_STOCK signal on a SALES_PAUSED product belongs in
                // OUT_OF_STOCK / BACKORDERED, not in the actionable LOW_STOCK alert.
                .addEq(
                    fieldName = IndexedProduct.STATE,
                    fieldValue = Product.State.FOR_SALE.name,
                )
                // Reject only the `true` case so documents indexed before
                // `allowSalesWhenOutOfStock` was added (where the field is absent) still match
                // `LOW_STOCK`. ES term queries do not match missing fields, so an
                // `addEq(false)` would silently drop those products until they were
                // reindexed.
                .mustNot(
                    queryBuilderFactory.create().addEq(
                        fieldName = IndexedProduct.ALLOW_SALES_WHEN_OUT_OF_STOCK,
                        fieldValue = true,
                    ),
                )
                .addEq(
                    fieldName = IndexedProduct.PREORDERABLE,
                    fieldValue = false,
                )
            SELLING_FAST -> queryBuilderFactory.create()
                .addEq(
                    fieldName = IndexedProduct.IS_SELLING_FAST,
                    fieldValue = true,
                )
                .addEq(
                    fieldName = IndexedProduct.LIFECYCLE_STATE,
                    fieldValue = Product.LifecycleState.PUBLISHED.name,
                )
                // STATE = FOR_SALE (not just != NOT_FOR_SALE). Mirrors the JVM-side eligibility
                // predicate in `ProductSignalsBuilder.isSellingFastChipEligible`. A product with
                // prior-window velocity but currently SALES_PAUSED (auto-paused OOS or backorder
                // state) belongs in OUT_OF_STOCK / BACKORDERED, not the SELLING_FAST chip.
                .addEq(
                    fieldName = IndexedProduct.STATE,
                    fieldValue = Product.State.FOR_SALE.name,
                )
            STATE_CATEGORY_UNKNOWN -> queryBuilderFactory.create()
        }
    }

    private fun isFbfMultiLocationEnabled(brandToken: Token<BRAND>): Boolean =
        settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)

    private fun excludesDormantFromOutOfStock(brandToken: Token<BRAND>): Boolean =
        settings.getAndRecordAssignment(brandToken, EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927)

    private fun buildOutOfStockFilter(excludeDormant: Boolean): ElasticsearchQueryBuilder {
        val outOfStockFilter = queryBuilderFactory.create()
            .addEq(
                fieldName = IndexedProduct.LIFECYCLE_STATE,
                fieldValue = Product.LifecycleState.PUBLISHED.name,
            )
            .addEq(
                fieldName = IndexedProduct.STATE,
                fieldValue = Product.State.SALES_PAUSED.name,
            )
            .addEq(
                fieldName = IndexedProduct.BACKORDERABLE,
                fieldValue = false,
            )
        if (!excludeDormant) return outOfStockFilter

        // Reject only `true` so documents indexed before `isDormant` existed (field absent) still count.
        return outOfStockFilter.mustNot(
            queryBuilderFactory.create().addEq(
                fieldName = IndexedProduct.IS_DORMANT,
                fieldValue = true,
            ),
        )
    }

    private fun buildWebBridgeImportJobTokensFilter(
        webBridgeImportJobTokens: List<Token<WEB_BRIDGE_IMPORT_JOB>>,
    ): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedProduct.WEB_BRIDGE_IMPORT_JOB_TOKEN,
            fieldValues = webBridgeImportJobTokens.map { it.id },
        )
    }

    private fun buildProductTokensFilter(productTokens: Set<Token<PRODUCT>>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedProduct.PRODUCT_TOKEN,
            fieldValues = productTokens.map { it.id },
        )
    }

    private fun buildSelectionFilters(
        brandToken: Token<BRAND>,
        selection: InternalProductSelection,
    ): List<ElasticsearchQueryBuilder> {
        val selectedQueries = selection.groups.map { group -> build(brandToken, group) } +
            listOfNotNull(
                selection.includedProductTokens.takeIf { it.isNotEmpty() }?.let { buildProductTokensFilter(it) },
            )
        val selectedFilter = queryBuilderFactory.create().should(selectedQueries)
        if (selection.excludedProductTokens.isEmpty()) {
            return listOf(selectedFilter)
        }
        return listOf(
            selectedFilter,
            queryBuilderFactory.create().addNotIn(
                fieldName = IndexedProduct.PRODUCT_TOKEN,
                fieldValues = selection.excludedProductTokens.map { it.id },
            ),
        )
    }

    private fun buildBrandBestsellerFilter(isBrandBestseller: Boolean): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedProduct.IS_BRAND_BESTSELLER,
            fieldValue = isBrandBestseller,
        )
    }

    private fun BrandProductFilter.toElasticsearchQueryBuilder(): ElasticsearchQueryBuilder? {
        val fieldValue = fieldValue ?: return null
        val fieldName = productViewColumn?.fieldName(comparator) ?: return null

        return comparator?.apply(
            fieldValue = fieldValue,
            fieldName = fieldName,
            queryBuilderFactory = queryBuilderFactory,
        )
    }

    /**
     * Creates an aggregation for taxonomy type tokens.
     *
     * @return An [ElasticsearchAggregation] for taxonomy type tokens.
     */
    fun buildTaxonomyTypeAggregation(): ElasticsearchAggregation {
        return TermsElasticsearchAggregation(
            name = TAXONOMY_TYPE_AGGREGATION_NAME,
            field = IndexedProduct.TAXONOMY_TYPE_TOKEN,
            size = MAX_TAXONOMY_TYPES,
        )
    }

    companion object {
        val STATE_CATEGORIES = listOf(
            DRAFT,
            ACTIVE,
            OUT_OF_STOCK,
            BACKORDERED,
            INACTIVE,
            PUBLISHED,
            UNPUBLISHED,
        )

        private const val TAXONOMY_TYPE_AGGREGATION_NAME = "taxonomy_types"
        private const val MAX_TAXONOMY_TYPES = 500
    }
}
