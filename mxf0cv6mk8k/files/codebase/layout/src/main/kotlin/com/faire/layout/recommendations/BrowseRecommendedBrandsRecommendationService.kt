package com.faire.layout.recommendations

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared data fetching for the browse recommended-brands carousel served by
 * [com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecommendedBrandsSduiProducerRecommender].
 */
@Singleton
class BrowseRecommendedBrandsRecommendationService @Inject internal constructor(
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val browseExperienceChecker: BrowseExperienceChecker,
    private val genericBrandTokenRecommenderFactory: GenericRecommender.Factory<Token<BRAND>>,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) {
    /**
     * Brand tokens independent of [com.faire.proto.data.LayoutElement].
     */
    fun resolveBrandTokens(
        retailerToken: Token<RETAILER>,
        browseIdentifier: String,
        componentIdentifier: String,
    ): List<Token<BRAND>>? {
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return null
        val rankedBrands = browseConfigFetcher.getRecommendation(
            audience = RecommenderRetailer.fromLayoutRetailer(layoutRetailer),
            browseIdentifier = browseIdentifier,
            componentIdentifier = componentIdentifier,
            genericRecommenderFactory = genericBrandTokenRecommenderFactory,
        )

        return rankedBrands?.takeIf { it.isNotEmpty() }
    }

    /**
     * Per-request brand fetch for the browse recommended-brands carousel, applying eligibility
     * and algotorial registration checks.
     */
    fun resolveBrandTokens(context: LayoutCompilerContext): List<Token<BRAND>>? {
        val pathIdentifier = context.secondaryIdentifier ?: return null
        if (!browseExperienceChecker.isEligible(context.navigationTree, pathIdentifier)) return null

        val retailerToken = context.retailerToken
        val hasComponentConfig = browseConfigFetcher.getComponentConfig(
            retailerToken = retailerToken,
            browseIdentifier = pathIdentifier,
            componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
        ) != null
        if (!hasComponentConfig) return null

        return resolveBrandTokens(
            retailerToken = retailerToken,
            browseIdentifier = pathIdentifier,
            componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
        )
    }
}
