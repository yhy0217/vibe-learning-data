package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.product.api.BrandProductsApi
import com.faire.product.api.ProductApi
import com.faire.proto.data.GetAvailableReducedTaxRatesResponse
import com.faire.proto.data.GetMarketplaceArrangementProductsResponse
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductTaxonomyAttributesAndValuesResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchBrandProductsThatCanBeAddedToAnOrderRequest
import com.faire.proto.data.SearchBrandProductsThatCanBeAddedToAnOrderResponse
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SuggestProductRecommendationsRequest
import com.faire.proto.data.SuggestProductRecommendationsResponse
import com.faire.users.BrandUserTester

fun BrandUserTester.searchBrandProductsThatCanBeAddedToAnOrder(
    query: String,
    pageNumber: Long = 1L,
    pageSize: Long = 15L,
    preorderFilter: PreorderFilter = PreorderFilter.ALL,
    shippingWindowFilter: ShippingWindow? = null,
    editedBrandOrderToken: String?,
): SearchBrandProductsThatCanBeAddedToAnOrderResponse {
    return api<BrandProductsApi>().searchBrandProductsThatCanBeAddedToAnOrder(
        SearchBrandProductsThatCanBeAddedToAnOrderRequest(
            paginationData = RequestPaginationData(pageNumber = pageNumber, pageSize = pageSize),
            query = query,
            preorderFilter = preorderFilter,
            preorderShippingWindow = shippingWindowFilter?.toProto(),
            editedBrandOrderToken = editedBrandOrderToken,
        ),
    )
}

fun BrandUserTester.suggestProductRecommendations(
    excludeProductTokens: List<String> = listOf(),
    preorderFilter: PreorderFilter = PreorderFilter.ALL,
    preorderShippingWindow: ShippingWindow? = null,
): SuggestProductRecommendationsResponse {
    return api<BrandProductsApi>().suggestProductRecommendations(
        brandToken = brandToken.toToken(),
        request = SuggestProductRecommendationsRequest(
            excludeProductTokens = excludeProductTokens,
            preorderFilter = preorderFilter,
            preorderShippingWindow = preorderShippingWindow?.toProto(),
        ),
    )
}

fun BrandUserTester.getAvailableReducedTaxRates(): GetAvailableReducedTaxRatesResponse {
    return api<BrandProductsApi>().getAvailableReducedTaxRates()
}

fun BrandUserTester.getProduct(
    productToken: String,
    includeInactivePrepacks: Boolean = false,
    includeTranslationOverrides: Boolean = false,
): Product {
    return callService<TestProductFetcher, Product> {
        fetchProduct(
            productToken = productToken.toToken(),
            includeInactivePrepacks = includeInactivePrepacks,
            includeNotForIndividualSaleOptions = true,
            includeBackordered = true,
            includeTranslationOverrides = includeTranslationOverrides,
        )
    }
}

fun BrandUserTester.getPrePacks(
    productToken: String,
    includeInactivePrepacks: Boolean = false,
): List<ProductCollection> {
    return callService<TestProductFetcher, List<ProductCollection>> {
        fetchPrePacks(
            productToken = productToken.toToken(),
            includeInactivePrepacks = includeInactivePrepacks,
        )
    }
}

fun BrandUserTester.getProductTaxonomyAttributesAndValues(
    productToken: Token<PRODUCT>,
): ProductTaxonomyAttributesAndValuesResponse {
    return api<ProductApi>().getProductTaxonomyAttributesAndValues(productToken)
}

fun BrandUserTester.marketplaceArrangement(
    brandToken: Token<BRAND>,
    query: String? = null,
    pageNumber: Int = 1,
    pageSize: Int = 20,
): GetMarketplaceArrangementProductsResponse {
    return api<BrandProductsApi>().marketplaceArrangement(brandToken, query, pageNumber, pageSize)
}
