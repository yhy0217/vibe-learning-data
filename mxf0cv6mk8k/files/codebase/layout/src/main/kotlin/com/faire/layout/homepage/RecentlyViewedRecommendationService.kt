package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.inference.features.LastKVisitedProductsFetcher
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val MIN_VISITED_PRODUCTS = 3
private const val LAST_K_VISIT_FETCH_SIZE = 100

/**
 * Shared data fetching for the homepage "recently viewed" product carousel.
 *
 * [resolveCarousel] is independent of [LayoutElement] (used by the SDUI recommender);
 * [getRecentlyViewedCarousel] wraps it back into a [LayoutElement] for the LayoutElement dual-path.
 */
@Singleton
class RecentlyViewedRecommendationService @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val layoutRecommenderUtils: LayoutRecommenderUtils,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
    private val recentlyViewedProductTokenFetcher: RecentlyViewedProductTokenFetcher,
    private val lastKVisitedProductsFetcher: LastKVisitedProductsFetcher,
    private val settings: Settings,
) {

    /**
     * Carousel payload independent of [LayoutElement] so legacy and modernized recommenders can
     * share data fetching during the migration.
     */
    data class Carousel(
        val tokens: List<String>,
        val assignSettingOnClientView: List<String> = listOf(),
    )

    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        offlineRetrievedProductTokens: List<String>,
        maxTokens: Int,
        retailerSessionData: RetailerSessionData? = null,
    ): Carousel? {
        val useLastKVisit = retailerSessionData != null &&
            settings.getAndRecordAssignment(
                retailerSessionData,
                HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022,
            )

        val tokens = if (useLastKVisit) {
            val visits = lastKVisitedProductsFetcher.getLastKVisited(
                retailerToken = retailerToken,
                k = LAST_K_VISIT_FETCH_SIZE,
            )
            recentlyViewedProductTokenFetcher.getRecentlyViewedProductsFromVisits(
                retailerToken = retailerToken,
                visitedProductsWithTime = visits.map { it.productToken to DateTime(it.timestampMillis) },
                offlineRetrievedProductTokens = offlineRetrievedProductTokens,
                maxTokens = maxTokens,
            )
        } else {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(
                retailerToken = retailerToken,
                offlineRetrievedProductTokens = offlineRetrievedProductTokens,
                maxTokens = maxTokens,
            )
        }
        if (tokens.size < MIN_VISITED_PRODUCTS) return null

        return Carousel(tokens = tokens)
    }

    fun getRecentlyViewedCarousel(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val maxTokens = seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(context.displayPage)
        val carousel = resolveCarousel(
            retailerToken = context.retailerToken,
            offlineRetrievedProductTokens = layoutElement.tokens,
            maxTokens = maxTokens,
            retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData),
        ) ?: return null

        val updatedElement = layoutElement.copy(
            tokens = carousel.tokens,
            type = PRODUCT_TILE_CAROUSEL,
            layoutElementDataAssignSettingsOnClientView =
            layoutElement.layoutElementDataAssignSettingsOnClientView + carousel.assignSettingOnClientView,
        )
        return adjustForSeeMoreAndMultiUser(context, updatedElement)
    }

    private fun adjustForSeeMoreAndMultiUser(context: LayoutCompilerContext, element: LayoutElement): LayoutElement {
        val withSeeMore = layoutRecommenderUtils.maybeAdjustLayoutElementForSeeMore(
            layoutElement = element,
            seeMoreRecommenderType = SeeMoreRecommenderType.RECENTLY_VIEWED,
        )
        return if (context.isMultiUserRetailer) {
            withSeeMore.copy(
                mainText = layoutElementTranslator.get("layout.recently_viewed.multi_users_retailer_title"),
            )
        } else {
            withSeeMore
        }
    }
}
