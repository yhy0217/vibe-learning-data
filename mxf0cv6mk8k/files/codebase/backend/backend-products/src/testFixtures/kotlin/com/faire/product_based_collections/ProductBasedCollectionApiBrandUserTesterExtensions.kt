package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.GetProductBasedCollectionForDisplayProductResponse
import com.faire.proto.data.PbcOverlappingPromotionsResponse
import com.faire.proto.data.ProductBasedCollectionSearchRequest
import com.faire.proto.data.ProductBasedCollectionSearchResult
import com.faire.users.BrandUserTester

fun BrandUserTester.getProductBasedCollectionTokenForDisplayProduct(
    displayProductToken: Token<PRODUCT>,
): GetProductBasedCollectionForDisplayProductResponse {
    return api<ProductBasedCollectionApi>().getProductBasedCollectionForDisplayProduct(displayProductToken)
}

fun BrandUserTester.getPbcOverlappingPromos(): PbcOverlappingPromotionsResponse {
    return api<ProductBasedCollectionApi>().getOverlappingPromotions()
}

fun BrandUserTester.searchProductBasedCollections(
    query: String,
    maxResults: Long? = 20,
): List<ProductBasedCollectionSearchResult> {
    val request = ProductBasedCollectionSearchRequest(
        maxResults = maxResults,
        query = query,
    )

    return api<ProductBasedCollectionApi>().search(request).results
}
