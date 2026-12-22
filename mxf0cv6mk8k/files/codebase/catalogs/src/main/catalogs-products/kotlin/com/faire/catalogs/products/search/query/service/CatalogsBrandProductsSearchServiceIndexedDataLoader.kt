package com.faire.catalogs.products.search.query.service

import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchSearchEligibleQueryBuilder
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.catalogs.products.service.CatalogsBrandProductsSearchServiceDataLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.vendor.elastic.elasticsearch.aggregations.ElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.aggregations.FilterElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsBrandProductsSearchServiceIndexedDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val brandProductQueryBuilder: CatalogsElasticsearchBrandProductQueryBuilder,
    private val searchEligibleQueryBuilder: CatalogsElasticsearchSearchEligibleQueryBuilder,
    private val indexedProductsHelper: CatalogsIndexedProductsSearchHelper,
) : BrandProductsSearchService.SearchDataLoader {
    @Trace
    override fun queryProducts(
        request: GetProductsRequest,
    ): BrandProductsSearchService.ProductQueryResult {
        val queryContext = buildQueryContext(request)
        val aggregatedCounts = indexedProductsHelper.getAggregatedCounts(
            queryBuilder = queryContext.queryBuilder,
            aggregations = queryContext.aggregations,
        )
        val totalCount = aggregatedCounts.getCount("total_count") ?: 0L
        val bestsellerCount = aggregatedCounts.getCount("bestseller_count") ?: 0L

        val requestedPageSize = request.pageSize.toInt()
        val initialOffset = (request.pageNumber.toInt() - 1) * requestedPageSize

        if (indexedProductsHelper.isOffsetOutOfBounds(initialOffset, requestedPageSize)) {
            return BrandProductsSearchService.ProductQueryResult(
                products = listOf(),
                totalCount = totalCount,
                bestsellerCount = bestsellerCount,
            )
        }

        val productsWithSignals = indexedProductsHelper.fetchProductsWithSignalsAndBackfill(
            queryBuilder = queryContext.queryBuilder,
            sortOptions = queryContext.sortOptions,
            requestedPageSize = requestedPageSize,
            initialOffset = initialOffset,
            totalCount = totalCount,
            overrideLocaleKey = request.overrideLocaleKey,
        )

        return BrandProductsSearchService.ProductQueryResult(
            products = productsWithSignals.products,
            totalCount = totalCount,
            bestsellerCount = bestsellerCount,
            signalsByProductToken = productsWithSignals.signalsByProductToken,
        )
    }

    @Trace
    override fun getCountsByRequestedState(
        request: GetProductsRequest,
    ): Map<StateCategory, Long> {
        val aggregations = indexedProductsHelper.getAggregatedCounts(
            queryBuilder = brandProductQueryBuilder.build(
                brandToken = request.brandToken,
                // Set state to null to get counts for all states
                filters = request.productFilters.copy(state = null),
            ),
            aggregations = brandProductQueryBuilder.buildStateAggregations(request.brandToken),
        )

        return CatalogsElasticsearchBrandProductQueryBuilder.STATE_CATEGORIES
            .associateWith { aggregations.getCount(it.name) ?: 0L }
    }

    @Trace
    override fun getProductTaxonomyTypes(
        request: GetProductsRequest,
        wireAdapterGenerator: () -> WireAdapter,
    ): List<TaxonomyType> {
        val queryBuilder = brandProductQueryBuilder.build(
            brandToken = request.brandToken,
            filters = request.productFilters,
        )

        val taxonomyTypeAggregation = brandProductQueryBuilder.buildTaxonomyTypeAggregation()
        val aggregations = indexedProductsHelper.getAggregatedCounts(
            queryBuilder = queryBuilder,
            aggregations = listOf(taxonomyTypeAggregation),
        )

        val taxonomyTypeTokens = aggregations
            .extractFacet(taxonomyTypeAggregation.name).keys
            .mapToSet { it.toToken<TAXONOMY_TYPE>() }

        if (taxonomyTypeTokens.isEmpty()) {
            return listOf()
        }

        return transactor.callPrimaryReadOnly { session ->
            TaxonomyTypeQueries.findAllByTokens(
                session = session,
                tokens = taxonomyTypeTokens,
            ).map { wireAdapterGenerator().toWire(it) }
        }
    }

    @Trace
    override fun getPaginatedProducts(
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        enableOptionLevelFiltering: Boolean,
        selectabilityFilter: BrandProductsSearchService.ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: BrandProductsSearchService.ProductSearchFilter,
        sortBy: SearchEligibleProductsRequest.SortBy?,
    ): QueryResultWithTotalCount<Product> {
        // enableOptionLevelFiltering is intentionally unused: IndexedProduct already has
        // flattened option-level data, so the ES query inherently handles this.

        val selectableQueryBuilder = searchEligibleQueryBuilder.build(
            brandToken = brandToken,
            query = query,
            prefixMatchSkuOnly = prefixMatchSkuOnly,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
        )
        val totalQueryBuilder = if (returnUnselectableProducts) {
            searchEligibleQueryBuilder.build(
                brandToken = brandToken,
                query = query,
                prefixMatchSkuOnly = prefixMatchSkuOnly,
                selectabilityFilter = selectabilityFilter,
                returnUnselectableProducts = true,
                searchFilter = searchFilter,
            )
        } else {
            selectableQueryBuilder
        }
        val sortOptions = searchEligibleQueryBuilder.buildSortOptions(sortBy)

        val totalCountAggregation = searchEligibleQueryBuilder.buildTotalCountAggregation(totalQueryBuilder)
        val aggregations = indexedProductsHelper.getAggregatedCounts(
            queryBuilder = totalQueryBuilder,
            aggregations = listOf(totalCountAggregation),
        )
        val totalCount = aggregations.getCount(
            CatalogsElasticsearchSearchEligibleQueryBuilder.TOTAL_COUNT_AGGREGATION_NAME,
        ) ?: 0L

        val initialOffset = (pageNumber - 1) * pageSize

        if (indexedProductsHelper.isOffsetOutOfBounds(initialOffset, pageSize)) {
            return QueryResultWithTotalCount(totalCount = totalCount, results = listOf())
        }

        /**
         * mirrors branching off based on returnUnselectableProducts
         * from [CatalogsBrandProductsSearchServiceDataLoader.getPaginatedProducts]
         */
        if (returnUnselectableProducts) {
            val selectabilitySubQuery = searchEligibleQueryBuilder.buildSelectabilityFilterQuery(selectabilityFilter)

            // No active selectability conditions — all products are selectable; single-query path.
            if (selectabilitySubQuery == null) {
                val products = indexedProductsHelper.fetchProductsWithBackfill(
                    queryBuilder = totalQueryBuilder,
                    sortOptions = sortOptions,
                    requestedPageSize = pageSize,
                    initialOffset = initialOffset,
                    totalCount = totalCount,
                )

                // all brand products selectable - avoid an extra query for unselectable
                return QueryResultWithTotalCount(totalCount = totalCount, results = products)
            }

            /**
             * 2-query approach: compute page offsets across the selectable/unselectable boundary,
             * fetch only the current page's slice from each query, then concatenate (selectables first).
             *
             * This mirrors OptionSelectabilityOrder.toSqlString (CASE WHEN ... THEN 1 ELSE 2 END).
             */
            val selectableCountAggregation = searchEligibleQueryBuilder.buildTotalCountAggregation(selectableQueryBuilder)
            val selectableAggregations = indexedProductsHelper.getAggregatedCounts(
                queryBuilder = selectableQueryBuilder,
                aggregations = listOf(selectableCountAggregation),
            )
            val selectableCount = selectableAggregations.getCount(
                CatalogsElasticsearchSearchEligibleQueryBuilder.TOTAL_COUNT_AGGREGATION_NAME,
            ) ?: 0L

            // total: selectable + unselectable (returnUnselectableProducts == true)
            // selectable subset: selectable (returnUnselectableProducts == false)
            // Unselectable query = total - selectable
            val unselectableQueryBuilder = totalQueryBuilder.mustNot(selectabilitySubQuery)
            val unselectableCount = maxOf(0L, totalCount - selectableCount)

            val selectableOffset = initialOffset.toLong()
            val selectableNeeded = maxOf(0L, minOf(pageSize.toLong(), selectableCount - selectableOffset)).toInt()
            val unselectableOffset = maxOf(0L, selectableOffset - selectableCount)

            val selectableProducts = indexedProductsHelper.fetchProductsWithBackfill(
                queryBuilder = selectableQueryBuilder,
                sortOptions = sortOptions,
                requestedPageSize = selectableNeeded,
                initialOffset = selectableOffset.toInt(),
                totalCount = selectableCount,
            ).takeIf { selectableNeeded > 0 } ?: listOf()

            val unselectableNeeded = pageSize - selectableProducts.size

            val unselectableProducts = indexedProductsHelper.fetchProductsWithBackfill(
                queryBuilder = unselectableQueryBuilder,
                sortOptions = sortOptions,
                requestedPageSize = unselectableNeeded,
                initialOffset = unselectableOffset.toInt(),
                totalCount = unselectableCount,
            ).takeIf { unselectableNeeded > 0 } ?: listOf()

            val processedProducts = ProductShipWindowSelectabilityEvaluator.reorderBySelectability(
                products = selectableProducts + unselectableProducts,
                filter = selectabilityFilter,
            )

            return QueryResultWithTotalCount(totalCount = totalCount, results = processedProducts)
        } else { // return only selectable products
            val products = indexedProductsHelper.fetchProductsWithBackfill(
                queryBuilder = selectableQueryBuilder,
                sortOptions = sortOptions,
                requestedPageSize = pageSize,
                initialOffset = initialOffset,
                totalCount = totalCount,
            )

            val filteredResults = ProductShipWindowSelectabilityEvaluator.filterFalsePositives(
                products = products,
                filter = selectabilityFilter,
            )

            val adjustedTotal = if (products.size < pageSize) {
                (initialOffset + filteredResults.size).toLong()
            } else {
                totalCount
            }
            return QueryResultWithTotalCount(totalCount = adjustedTotal, results = filteredResults)
        }
    }

    /**
     * Builds the query context including query builders, aggregations, and sort options.
     */
    private fun buildQueryContext(request: GetProductsRequest): QueryContext {
        val queryBuilder = brandProductQueryBuilder.build(
            brandToken = request.brandToken,
            filters = request.productFilters,
        )

        val bestsellerQueryBuilder = brandProductQueryBuilder.build(
            brandToken = request.brandToken,
            filters = request.productFilters.copy(isBrandBestseller = true),
        )

        val sortOptions = brandProductQueryBuilder.buildSortOptions(request.sortBy)

        val aggregations = listOf(
            FilterElasticsearchAggregation(
                name = "total_count",
                filter = queryBuilder,
            ),
            FilterElasticsearchAggregation(
                name = "bestseller_count",
                filter = bestsellerQueryBuilder,
            ),
        )

        return QueryContext(
            queryBuilder = queryBuilder,
            aggregations = aggregations,
            sortOptions = sortOptions,
        )
    }

    /**
     * Context containing query builder, aggregations, and sort options for a product search.
     */
    private data class QueryContext(
        val queryBuilder: ElasticsearchQueryBuilder,
        val aggregations: List<ElasticsearchAggregation>,
        val sortOptions: List<ElasticsearchSortOption>,
    )
}
