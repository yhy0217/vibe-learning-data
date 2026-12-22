package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.proto.data.GetProductBasedCollectionForDisplayProductResponse
import com.faire.proto.data.RetailerProductBasedCollectionPromoProgressRequest
import com.faire.proto.data.RetailerProductBasedCollectionPromoProgressResponse
import com.faire.users.RetailerUserTester

fun RetailerUserTester.getProductBasedCollectionPromoProgressForRetailer(
    productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
    promoToken: Token<PRODUCT_BASED_COLLECTION_PROMO>,
): RetailerProductBasedCollectionPromoProgressResponse.OrderAmountProgress {
    return api<ProductBasedCollectionApi>().getProductBasedCollectionPromoProgressForRetailer(
        productBasedCollectionToken = productBasedCollectionToken,
        request = RetailerProductBasedCollectionPromoProgressRequest(promoToken = promoToken.id),
    ).orderAmountProgress!!
}

fun RetailerUserTester.getProductBasedCollectionTokenForDisplayProduct(
    displayProductToken: Token<PRODUCT>,
): GetProductBasedCollectionForDisplayProductResponse {
    return api<ProductBasedCollectionApi>().getProductBasedCollectionForDisplayProduct(displayProductToken)
}
