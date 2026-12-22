package com.faire.layout.recommendations.landing

import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.layout.LayoutEntitiesProvider
import com.faire.product.ProductRecommendationHelper
import com.faire.product.metrics.SimilarProductsFromOtherBrandsLabelScope
import com.faire.proto.data.RecommendationsLandingPageType
import com.faire.proto.data.RecommendationsLandingPageType.BUY_IT_AGAIN_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECENTLY_VIEWED_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN
import com.faire.proto.data.RecommendationsLandingPageType.SIMILAR_PRODUCTS_V2
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.data_providers.ProductPointwiseMutualInformationRecommendationsProvider
import com.faire.recommendations.fromLayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_PRODUCTS = 24
private const val MAX_RANKING_CANDIDATES = MAX_PRODUCTS * 3

@Singleton
internal class RecommendationResolutionService @Inject internal constructor(
    private val productRecommendationHelper: ProductRecommendationHelper,
    private val previouslyOrderedProductFetcher: RecommendationsLandingPreviouslyOrderedProductFetcher,
    private val frequentlyBoughtTogetherProvider: ProductPointwiseMutualInformationRecommendationsProvider,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) {
    fun resolveProductTokens(
        retailerToken: Token<RETAILER>,
        type: RecommendationsLandingPageType,
        seedToken: Token<PRODUCT>?,
        requestId: String,
    ): List<Token<PRODUCT>> {
        return when (type) {
            RECENTLY_VIEWED_PRODUCTS -> resolveRecentlyViewed(retailerToken, requestId)
            BUY_IT_AGAIN_PRODUCTS -> resolveBuyItAgain(retailerToken, requestId)
            SIMILAR_PRODUCTS_V2 -> resolveSimilarProducts(retailerToken, requireSeed(type, seedToken), requestId)
            FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS ->
                resolveFrequentlyBoughtTogether(retailerToken, requireSeed(type, seedToken), requestId)
            RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN -> listOf()
        }.distinct().take(MAX_PRODUCTS)
    }

    private fun requireSeed(type: RecommendationsLandingPageType, seedToken: Token<PRODUCT>?): Token<PRODUCT> =
        requireRequestNotNull(seedToken) { "seedToken is required for recommendation type ${type.name}" }

    private fun resolveRecentlyViewed(retailerToken: Token<RETAILER>, requestId: String): List<Token<PRODUCT>> {
        return productRecommendationHelper.getRecentlyViewedProductsAndBrands(
            retailerToken = retailerToken,
            excludedProduct = null,
            numResults = MAX_PRODUCTS.toLong(),
            sourceName = SOURCE_NAME,
            requestId = requestId,
        ).products.mapNotNull { it.token?.toToken<PRODUCT>() }
    }

    private fun resolveBuyItAgain(retailerToken: Token<RETAILER>, requestId: String): List<Token<PRODUCT>> {
        val candidates = previouslyOrderedProductFetcher.getMostRecentlyOrderedProductTokens(
            retailerToken = retailerToken,
            maxProducts = MAX_RANKING_CANDIDATES,
        )
        return rank(retailerToken, candidates, requestId)
    }

    private fun resolveSimilarProducts(
        retailerToken: Token<RETAILER>,
        seedToken: Token<PRODUCT>,
        requestId: String,
    ): List<Token<PRODUCT>> {
        return productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
            productToken = seedToken.id,
            maxNumSimilarProducts = MAX_PRODUCTS,
            minNumSimilarProducts = 1,
            shouldFilterOffensiveProducts = true,
            requestId = requestId,
            retailerToken = retailerToken,
            sourceName = SOURCE_NAME,
            page = SimilarProductsFromOtherBrandsLabelScope.Page.RECOMMENDATIONS_LANDING_PAGE,
        ).orEmpty().mapNotNull { it.token?.toToken<PRODUCT>() }
    }

    private fun resolveFrequentlyBoughtTogether(
        retailerToken: Token<RETAILER>,
        seedToken: Token<PRODUCT>,
        requestId: String,
    ): List<Token<PRODUCT>> {
        val candidates = frequentlyBoughtTogetherProvider.getRecommendations(seedToken)
            .filter { it != seedToken }
            .take(MAX_RANKING_CANDIDATES)
        return rank(retailerToken, candidates, requestId)
    }

    private fun rank(
        retailerToken: Token<RETAILER>,
        candidates: List<Token<PRODUCT>>,
        requestId: String,
    ): List<Token<PRODUCT>> {
        if (candidates.isEmpty()) return listOf()
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return candidates
        return productRecommendationHelper.rankProductsInRealTime(
            productTokens = candidates.map { it.id },
            retailerToken = retailerToken,
            retailer = RecommenderRetailer.fromLayoutRetailer(layoutRetailer),
            requestId = requestId,
            sourceName = SOURCE_NAME,
            minProducts = 0,
            maxProducts = MAX_PRODUCTS,
        ).map { it.toToken<PRODUCT>() }
    }

    companion object {
        const val SOURCE_NAME = "RecommendationsLandingPage"
    }
}
