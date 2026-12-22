package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.product_based_collections.LeanProductBasedCollection

interface ProductPageMiniShopLayoutHelper {
    fun searchMoreFromBrand(
        productToken: Token<TokenType.PRODUCT>,
        brandToken: Token<TokenType.BRAND>?,
        retailerToken: Token<TokenType.RETAILER>?,
        requestId: String?,
        maxResults: Int?,
    ): List<Token<TokenType.PRODUCT>>

    fun searchMoreFromBrandRecommendations(
        productToken: Token<TokenType.PRODUCT>,
        brandToken: Token<TokenType.BRAND>?,
        retailerToken: Token<TokenType.RETAILER>?,
        requestId: String?,
        maxResults: Int?,
        expandCandidatePool: Boolean = false,
    ): MoreFromBrandRecommendations = MoreFromBrandRecommendations(
        productTokens = searchMoreFromBrand(
            productToken = productToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            requestId = requestId,
            maxResults = maxResults,
        ),
        postSlottingCandidateSetIdByProductToken = mapOf(),
    )

    /**
     * Returns the most relevant [LeanProductBasedCollection] to surface in the mini-shop collection
     * carousel for [productToken]. Prefers [referringProductBasedCollectionToken] when provided
     * (deep-link context), otherwise falls back to the first published collection that contains the
     * product. The viewed product itself is always excluded from the returned token list.
     * Returns null when no eligible collection exists.
     */
    fun getRelevantCollection(
        referringProductBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>?,
        productToken: Token<TokenType.PRODUCT>,
    ): LeanProductBasedCollection?

    companion object {
        const val MAXIMUM_NUMBER_OF_PRODUCTS_FOR_GRID = 20
        const val MORE_FROM_BRAND_MAX_RESULTS = 40
    }
}
