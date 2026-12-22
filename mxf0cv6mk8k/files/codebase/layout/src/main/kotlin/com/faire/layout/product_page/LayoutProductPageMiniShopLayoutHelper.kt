package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.events.ImpressionsRecorder
import com.faire.product_based_collections.LeanProductBasedCollection
import com.faire.product_based_collections.RetailerProductBasedCollectionReadService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductPageMiniShopLayoutHelper @Inject constructor(
    private val moreFromBrandRecommendationService: MoreFromBrandRecommendationService,
    private val retailerProductBasedCollectionReadService: RetailerProductBasedCollectionReadService,
) : ProductPageMiniShopLayoutHelper {
    override fun searchMoreFromBrand(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>?,
        retailerToken: Token<RETAILER>?,
        requestId: String?,
        maxResults: Int?,
    ): List<Token<PRODUCT>> = searchMoreFromBrandRecommendations(
        productToken = productToken,
        brandToken = brandToken,
        retailerToken = retailerToken,
        requestId = requestId,
        maxResults = maxResults,
    ).productTokens

    override fun searchMoreFromBrandRecommendations(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>?,
        retailerToken: Token<RETAILER>?,
        requestId: String?,
        maxResults: Int?,
        expandCandidatePool: Boolean,
    ): MoreFromBrandRecommendations {
        // logged-in experience requires retailerToken and brandToken to show more from brand
        if (retailerToken == null || brandToken == null) {
            return MoreFromBrandRecommendations(productTokens = listOf(), postSlottingCandidateSetIdByProductToken = mapOf())
        }
        val recommendations = moreFromBrandRecommendationService.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = productToken,
            brandToken = brandToken,
            requestId = requestId ?: ImpressionsRecorder.generateRequestId(),
            expandCandidatePool = expandCandidatePool,
        )
        return recommendations.copy(productTokens = recommendations.productTokens.take(maxResults ?: Int.MAX_VALUE))
    }

    override fun getRelevantCollection(
        referringProductBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>?,
        productToken: Token<PRODUCT>,
    ): LeanProductBasedCollection? {
        val maxProducts = MoreFromBrandRecommendationService.MINI_SHOP_CAROUSEL_MAX_PRODUCTS
        val collection = if (referringProductBasedCollectionToken != null) {
            retailerProductBasedCollectionReadService.getPublishedLeanProductBasedCollection(
                productBasedCollectionToken = referringProductBasedCollectionToken,
                maxProducts = maxProducts,
            )
        } else {
            retailerProductBasedCollectionReadService.getFirstPublishedLeanProductBasedCollectionForProduct(
                productToken = productToken,
                maxProducts = maxProducts,
            )
        }
        val tokensWithoutCurrent = collection
            ?.unfilteredProductTokens
            ?.filterNot { it == productToken }
            ?: return null
        return collection.copy(unfilteredProductTokens = tokensWithoutCurrent)
    }
}
