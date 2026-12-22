package com.faire.catalogs.products.search.query.service

import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductsFilterRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_PORTAL_SEARCH)

@Singleton
internal class CatalogsBrandProductsSearchServiceShadowDataLoader @Inject constructor(
    private val indexedDataLoader: CatalogsBrandProductsSearchServiceIndexedDataLoader,
) : BrandProductsSearchService.SearchDataLoader {
    override fun getCountsByRequestedState(
        request: BrandProductsSearchService.GetProductsRequest,
    ): Map<BrandProductsFilterRequest.StateCategory, Long> =
        executeSearch(
            brandToken = request.brandToken,
            action = { getCountsByRequestedState(request) },
        )

    override fun queryProducts(
        request: BrandProductsSearchService.GetProductsRequest,
    ): BrandProductsSearchService.ProductQueryResult =
        executeSearch(
            brandToken = request.brandToken,
            action = {
                queryProducts(request)
            },
        )

    override fun getProductTaxonomyTypes(
        request: BrandProductsSearchService.GetProductsRequest,
        wireAdapterGenerator: () -> WireAdapter,
    ): List<TaxonomyType> =
        executeSearch(
            brandToken = request.brandToken,
            action = {
                getProductTaxonomyTypes(request, wireAdapterGenerator)
            },
        )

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
    ): QueryResultWithTotalCount<Product> = indexedDataLoader.getPaginatedProducts(
        brandToken = brandToken,
        pageNumber = pageNumber,
        pageSize = pageSize,
        query = query,
        prefixMatchSkuOnly = prefixMatchSkuOnly,
        enableOptionLevelFiltering = enableOptionLevelFiltering,
        selectabilityFilter = selectabilityFilter,
        returnUnselectableProducts = returnUnselectableProducts,
        searchFilter = searchFilter,
        sortBy = sortBy,
    )

    private fun <R> executeSearch(
        brandToken: Token<BRAND>,
        action: BrandProductsSearchService.SearchDataLoader.() -> R,
    ): R {
        logger.info(
            message = "[BrandFacingSearch] Using ES as source of truth for brand token: $brandToken",
            metadata = mapOf(
                "brandToken" to brandToken,
            ),
        )

        return indexedDataLoader.action()
    }

    companion object {
        internal const val CATALOGS_APP_NAME = "catalogs"
    }
}
