package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.catalogs.brand.api.BrandsCache
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSearchFilter
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.protos.fromProto
import com.faire.core.session.SessionDataProvider
import com.faire.core.toPagination
import com.faire.core.validateAndFillDefaults
import com.faire.money.MoneyChanger
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.product.ProductOptionPriceProvider
import com.faire.products.ProductDetailConverter
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper class for the search-eligible API.
 */
@Singleton
internal class SearchEligibleProductsApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val brandProductsSearchService: BrandProductsSearchService,
    private val productDetailConverter: ProductDetailConverter,
    private val moneyChanger: MoneyChanger,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    private val brandsCache: BrandsCache,
) {
    fun searchEligibleProducts(request: SearchEligibleProductsRequest): SearchEligibleProductsResponse {
        requireRequest(request.preorderFilter != null) { "preorderFilter is required" }

        val brandToken = sessionDataProvider.get()?.brandOrEditAsBrandToken
            ?: throw unauthorized("Only brands can access this endpoint")
        val paginationData = request.paginationData.validateAndFillDefaults(defaultPageSize = 10L)
        val shippingWindow = request.preorderShippingWindow?.fromProto()

        val selectabilityFilter = ProductSelectabilityFilter(
            request.excludeNotForSaleProducts ?: false,
            request.preorderFilter!!,
            shippingWindow,
        )
        val searchFilter = ProductSearchFilter(
            request.excludeOpenSizingProducts ?: false,
            request.excludeCustomizableProducts ?: false,
            request.brandProductTagTokensFilter.map { it.toToken() },
            request.excludeProductBasedCollectionTokens.map { it.toToken() },
        )

        val paginatedResults = searchEligibleProducts(
            brandToken = brandToken,
            pageNumber = paginationData.pageNumber!!.toInt(),
            pageSize = paginationData.pageSize!!.toInt(),
            query = request.query,
            prefixMatchSkuOnly = request.prefixMatchSkuOnly ?: true,
            searchFilter = searchFilter,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = request.returnUnselectableProducts ?: false,
            sortBy = request.sortBy,
            mergePrePacksIntoOptions = request.mergePrePacksIntoOptions ?: false,
            includeAllProductOptions = request.includeAllProductOptions ?: false,
        )

        val inventoryKeys = paginatedResults.results.flatMap { productDetail ->
            productDetail.optionDetails.mapNotNull { optionDetail ->
                if (productDetail.productToken == null ||
                    optionDetail.productOptionToken == null
                ) {
                    return@mapNotNull null
                }
                OptionInventoryKey(productDetail.productToken!!.toToken(), optionDetail.productOptionToken!!.toToken())
            }
        }.toSet()

        val productOptionAvailableInventory = productOptionAvailableInventoryFetcher.getAvailableUnits(inventoryKeys)

        return SearchEligibleProductsResponse(
            paginationData = paginationData.toPagination(totalResults = paginatedResults.totalCount),
            results = paginatedResults.results,
            productOptionAvailableInventory = productOptionAvailableInventory.entries.associate { (key, inventory) ->
                key.optionToken.id to inventory.toProto()
            },
        )
    }

    private fun searchEligibleProducts(
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        selectabilityFilter: ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: ProductSearchFilter,
        sortBy: SearchEligibleProductsRequest.SortBy?,
        mergePrePacksIntoOptions: Boolean,
        includeAllProductOptions: Boolean,
    ): QueryResultWithTotalCount<ProductDetail> {
        val (totalCount, products) = brandProductsSearchService.searchEligibleProducts(
            brandToken = brandToken,
            pageNumber = pageNumber,
            pageSize = pageSize,
            query = query,
            enableOptionLevelFiltering = true,
            prefixMatchSkuOnly = prefixMatchSkuOnly,
            searchFilter = searchFilter,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = returnUnselectableProducts,
            sortBy = sortBy,
            mergePrePacksIntoOptions = mergePrePacksIntoOptions,
        )

        val shopCurrency = brandsCache.getBrand(brandToken).shopCurrency
        val productDetails = products
            .asSequence()
            .map { product ->
                productDetailConverter.productToProductSearchResult(
                    product = product,
                    preorderFilter = selectabilityFilter.preorderFilter,
                    shippingWindow = selectabilityFilter.shippingWindow,
                    includeAllProductOptions = includeAllProductOptions,
                    excludeNotForSaleProducts = selectabilityFilter.excludeNotForSaleProducts,
                    query = query,
                    enableOptionLevelFiltering = true,
                    getProductOptionWholesalePrice = { option ->
                        // This only returns null when there is no rate between the currency of the wholesalePrice and
                        // the shop currency which should never happen, so it should be fine to assert that it
                        // is not null
                        moneyChanger.convert(productOptionPriceProvider.get(option)?.wholesalePrice!!, shopCurrency)
                    },
                )
            }
            .filter { it.optionDetails.isNotEmpty() }
            .toList()

        return QueryResultWithTotalCount(totalCount = totalCount, results = productDetails)
    }
}
