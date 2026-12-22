package com.faire.catalogs.products.search.query.service

import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsAfterRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductTokensAfterResult
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductsAfterResult
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Pages through a brand's products in keyset order on Elasticsearch.
 */
@Singleton
internal class CatalogsBrandProductsKeysetSearcher @Inject constructor(
    private val brandProductQueryBuilder: CatalogsElasticsearchBrandProductQueryBuilder,
    private val indexedProductsHelper: CatalogsIndexedProductsSearchHelper,
) : BrandProductsSearchService.KeysetSearchDataLoader {
    override fun queryProductsAfter(request: GetProductsAfterRequest): ProductsAfterResult {
        val sortOptions = getSortOptions(request)
        val page = indexedProductsHelper.fetchProductsAfter(
            brandToken = request.brandToken,
            queryBuilder = brandProductQueryBuilder.build(
                brandToken = request.brandToken,
                filters = request.productFilters,
            ),
            sortOptions = sortOptions,
            pageSize = request.pageSize,
            searchAfter = request.searchAfter,
            overrideLocaleKey = request.overrideLocaleKey,
        )

        return ProductsAfterResult(products = page.products, nextSearchAfter = page.nextSearchAfter)
    }

    override fun queryProductTokensAfter(request: GetProductsAfterRequest): ProductTokensAfterResult {
        val page = indexedProductsHelper.fetchProductTokensAfter(
            queryBuilder = brandProductQueryBuilder.build(
                brandToken = request.brandToken,
                filters = request.productFilters,
            ),
            sortOptions = getSortOptions(request),
            pageSize = request.pageSize,
            searchAfter = request.searchAfter,
        )
        return ProductTokensAfterResult(productTokens = page.productTokens, nextSearchAfter = page.nextSearchAfter)
    }

    private fun getSortOptions(request: GetProductsAfterRequest): List<ElasticsearchSortOption> {
        val sortOptions = brandProductQueryBuilder.buildKeysetSortOptions(request.sortBy)
        require(request.searchAfter.isEmpty() || request.searchAfter.size == sortOptions.size) {
            "searchAfter has ${request.searchAfter.size} sort values, expected ${sortOptions.size}"
        }
        return sortOptions
    }
}
