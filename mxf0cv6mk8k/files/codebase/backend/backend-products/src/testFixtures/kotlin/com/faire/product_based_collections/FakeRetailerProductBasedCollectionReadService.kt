package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.proto.data.GetProductBasedCollectionPreviewsResponse
import com.faire.proto.data.RetailerProductBasedCollectionResponse
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeRetailerProductBasedCollectionReadService @Inject internal constructor() :
    RetailerProductBasedCollectionReadService {
    var returnableCollectionToken: Token<PRODUCT_BASED_COLLECTION>? = null
    var collectionProductTokens: List<Token<PRODUCT>> = listOf()

    fun reset() {
        returnableCollectionToken = null
        collectionProductTokens = listOf()
    }

    override fun getRetailerProductBasedCollectionResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
        pageNumber: Int?,
        pageSize: Int?,
    ): RetailerProductBasedCollectionResponse {
        TODO("Not yet implemented")
    }

    override fun getPublishedLeanProductBasedCollection(
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        if (returnableCollectionToken == null || collectionProductTokens.isEmpty()) return null

        return LeanProductBasedCollection(
            token = productBasedCollectionToken,
            name = "Test collection",
            unfilteredProductTokens = collectionProductTokens,
        )
    }

    override fun getFirstPublishedLeanProductBasedCollectionForProduct(
        productToken: Token<PRODUCT>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        if (collectionProductTokens.isEmpty()) return null

        return LeanProductBasedCollection(
            token = "pbc_123".toToken(),
            name = "Test collection",
            unfilteredProductTokens = collectionProductTokens + productToken,
        )
    }

    override fun fetchCollectionPreviews(
        brandToken: Token<BRAND>,
        collectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
        retailerToken: Token<RETAILER>?,
    ): GetProductBasedCollectionPreviewsResponse {
        return GetProductBasedCollectionPreviewsResponse(collectionPreviews = listOf())
    }
}
