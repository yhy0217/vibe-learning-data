package com.faire.catalogs.products.search.query.filters.service

import com.faire.catalogs.products.persistence.queries.BrandProductsQueries
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSearchFilter
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.splitByWhitespace
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy
import com.faire.vendor.elastic.elasticsearch.aggregations.ElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.aggregations.FilterElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOrder
import com.faire.vendor.elastic.elasticsearch.sorting.FieldElasticsearchSortOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds Elasticsearch queries for search-eligible product filtering.
 *
 * This class is a standalone query builder — it does not extend
 * [CatalogsElasticsearchBrandProductQueryBuilder]. All required fields already exist on
 * [IndexedProduct] from P1.G2.2.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchSearchEligibleQueryBuilder @Inject constructor(
    private val queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
) {
    /**
     * Builds the Elasticsearch query for search-eligible product filters.
     *
     * All filter clauses are combined with AND. Selectability filters (preorder, FOR_SALE state)
     * are skipped when [returnUnselectableProducts] is true.
     */
    fun build(
        brandToken: Token<BRAND>,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        selectabilityFilter: ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: ProductSearchFilter,
    ): ElasticsearchQueryBuilder {
        val queryBuilders = mutableListOf<ElasticsearchQueryBuilder>(
            buildBaseQuery(brandToken),
            buildPublishedLifecycleFilter(),
        )

        if (!returnUnselectableProducts) {
            val selectabilityBuilder = buildSelectabilityFilterQuery(selectabilityFilter)
            if (selectabilityBuilder != null) {
                queryBuilders.add(selectabilityBuilder)
            }
        }

        if (!query.isNullOrBlank()) {
            val normalizedQuery = query.trim()
            if (normalizedQuery.isNotEmpty()) {
                queryBuilders.add(buildQueryFilter(normalizedQuery, prefixMatchSkuOnly))
            }
        }

        if (searchFilter.excludeOpenSizingProducts) {
            queryBuilders.add(buildExcludeOpenSizingFilter())
        }

        if (searchFilter.excludeCustomizableProducts) {
            queryBuilders.add(buildExcludeCustomizableFilter())
        }

        if (searchFilter.excludeProductBasedCollectionTokens.isNotEmpty()) {
            queryBuilders.add(
                buildExcludeCollectionTokensFilter(
                    searchFilter.excludeProductBasedCollectionTokens.map { it.id },
                ),
            )
        }

        if (searchFilter.brandProductTagTokens.isNotEmpty()) {
            queryBuilders.add(
                buildBrandProductTagFilter(
                    searchFilter.brandProductTagTokens.map { it.id },
                ),
            )
        }

        return queryBuilders.fold(queryBuilderFactory.create()) { acc, builder ->
            acc.filter(builder)
        }
    }

    /**
     * Returns the selectability conditions as a standalone [ElasticsearchQueryBuilder], suitable for
     * use in `mustNot` to build an unselectable query, or in a sub-filter for a selectable count
     * aggregation.
     *
     * Mirrors [BrandProductsQueries.OptionSelectabilityOrder]:
     *
     * Returns `null` when no selectability conditions apply (all products would be considered
     * selectable), signalling callers that a single-query path suffices.
     */
    fun buildSelectabilityFilterQuery(
        selectabilityFilter: ProductSelectabilityFilter,
    ): ElasticsearchQueryBuilder? {
        val conditions = mutableListOf<ElasticsearchQueryBuilder>()
        if (selectabilityFilter.shippingWindow != null) {
            conditions.add(buildShipWindowFilter(selectabilityFilter.shippingWindow))
        }
        if (selectabilityFilter.excludeNotForSaleProducts) {
            conditions.add(buildForSaleStateFilter())
        }
        val preorderFilter = buildPreorderFilter(selectabilityFilter.preorderFilter)
        if (preorderFilter != null) {
            conditions.add(preorderFilter)
        }
        if (conditions.isEmpty()) return null
        return conditions.fold(queryBuilderFactory.create()) { acc, builder -> acc.filter(builder) }
    }

    /**
     * Converts the [SearchEligibleProductsRequest.SortBy] to the appropriate Elasticsearch sort
     * options. Defaults to [updatedAt DESC][IndexedProduct.PRODUCT_UPDATED_AT] when null or
     * unknown, matching the DB implementation in [BrandProductsQueries].
     */
    fun buildSortOptions(sortBy: SortBy?): List<ElasticsearchSortOption> {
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
            SortBy.RECENTLY_CREATED -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_CREATED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_TOKEN,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
            // SORT_BY_UNKNOWN and null default to updatedAt DESC, matching the DB implementation
            SortBy.SORT_BY_UNKNOWN,
            null,
            -> listOf(
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_UPDATED_AT,
                    sortOrder = ElasticsearchSortOrder.DESC,
                ),
                FieldElasticsearchSortOption(
                    field = IndexedProduct.PRODUCT_TOKEN,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            )
        }
    }

    /**
     * Creates a total-count aggregation wrapping the given [queryBuilder].
     */
    fun buildTotalCountAggregation(queryBuilder: ElasticsearchQueryBuilder): ElasticsearchAggregation {
        return FilterElasticsearchAggregation(
            name = TOTAL_COUNT_AGGREGATION_NAME,
            filter = queryBuilder,
        )
    }

    private fun buildBaseQuery(brandToken: Token<BRAND>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create()
            .addEq(
                fieldName = IndexedProduct.BRAND_TOKEN,
                fieldValue = brandToken.id,
            )
            .addNotEq(
                fieldName = IndexedProduct.LIFECYCLE_STATE,
                fieldValue = Product.LifecycleState.SOFT_DELETED.name,
            )
    }

    private fun buildPublishedLifecycleFilter(): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedProduct.LIFECYCLE_STATE,
            fieldValue = Product.LifecycleState.PUBLISHED.name,
        )
    }

    private fun buildForSaleStateFilter(): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedProduct.STATE,
            fieldValue = Product.State.FOR_SALE.name,
        )
    }

    private fun buildPreorderFilter(preorderFilter: PreorderFilter): ElasticsearchQueryBuilder? {
        return when (preorderFilter) {
            PreorderFilter.ONLY -> queryBuilderFactory.create().addEq(
                fieldName = IndexedProduct.PREORDERABLE,
                fieldValue = true,
            )
            PreorderFilter.EXCEPT -> queryBuilderFactory.create().addEq(
                fieldName = IndexedProduct.PREORDERABLE,
                fieldValue = false,
            )
            PreorderFilter.ALL -> null
        }
    }

    private fun buildQueryFilter(
        query: String,
        prefixMatchSkuOnly: Boolean,
    ): ElasticsearchQueryBuilder {
        val tokens = query.splitByWhitespace().filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return queryBuilderFactory.create()
        }

        val nameQuery = tokens.fold(queryBuilderFactory.create()) { acc, token ->
            acc.filter(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedProduct.NAME_WILDCARD,
                    fieldValue = "*$token*",
                    caseInsensitive = true,
                ),
            )
        }

        val skuPattern = if (prefixMatchSkuOnly) "$query*" else "*$query*"
        return queryBuilderFactory.create()
            .should(nameQuery)
            .should(
                queryBuilderFactory.create().matchWildcard(
                    fieldName = IndexedProduct.OPTION_SKU_WILDCARD,
                    fieldValue = skuPattern,
                    caseInsensitive = true,
                ),
            )
    }

    /**
     * Excludes open-sizing products by requiring [IndexedProduct.PER_STYLE_MIN_ORDER_QUANTITY] == 0.
     *
     * Regular (non-open-sizing) products have this field set to 0.
     * Open-sizing products have this field set to a positive value (e.g. 12).
     */
    private fun buildExcludeOpenSizingFilter(): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addEq(
            fieldName = IndexedProduct.PER_STYLE_MIN_ORDER_QUANTITY,
            fieldValue = 0L,
        )
    }

    private fun buildExcludeCustomizableFilter(): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().mustNot(
            queryBuilderFactory.create().addEq(
                fieldName = IndexedProduct.HAS_ACTIVE_CUSTOMIZATIONS,
                fieldValue = true,
            ),
        )
    }

    private fun buildExcludeCollectionTokensFilter(
        collectionTokens: List<String>,
    ): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().mustNot(
            queryBuilderFactory.create().addIn(
                fieldName = IndexedProduct.PRODUCT_BASED_COLLECTION_TOKENS,
                fieldValues = collectionTokens,
            ),
        )
    }

    private fun buildBrandProductTagFilter(tagTokens: List<String>): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create().addIn(
            fieldName = IndexedProduct.BRAND_PRODUCT_TAGS,
            fieldValues = tagTokens,
        )
    }

    /**
     * Filters products by option-level shipping window. Includes a product when at least one option
     * in the flat [IndexedProduct.OPTION_EXPECTED_SHIP_DATE] / [IndexedProduct.OPTION_EXPECTED_SHIP_WINDOW_DAYS]
     * arrays matches the given window.
     */
    private fun buildShipWindowFilter(window: ShippingWindow): ElasticsearchQueryBuilder {
        return queryBuilderFactory.create()
            .addEq(IndexedProduct.OPTION_EXPECTED_SHIP_DATE, window.start.millis)
            .addEq(IndexedProduct.OPTION_EXPECTED_SHIP_WINDOW_DAYS, window.durationDays.toLong())
    }

    companion object {
        const val TOTAL_COUNT_AGGREGATION_NAME = "total_count"
    }
}
