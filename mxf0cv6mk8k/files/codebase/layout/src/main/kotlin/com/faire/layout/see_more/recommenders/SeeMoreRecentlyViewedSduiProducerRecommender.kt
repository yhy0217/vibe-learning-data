package com.faire.layout.see_more.recommenders

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.OnClickEventNames.SEE_MORE_RECENTLY_VIEWED
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.RecentlyViewedProductsSduiDataV2
import com.faire.layout.homepage.RecentlyViewedRecommendationService
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.see_more.SeeMoreProductGridBuilder
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.layout_compiler.toComponentPlatform
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the see-more recently-viewed grid as an SDUI [com.faire.proto.data.Component] directly, reading the
 * offline product tokens persisted by the homepage recently-viewed recommender.
 */
@Singleton
@TagProductArea(ProductArea.SEE_MORE_PAGE)
class SeeMoreRecentlyViewedSduiProducerRecommender @Inject internal constructor(
    private val seeMoreProductGridBuilder: SeeMoreProductGridBuilder,
    private val recentlyViewedRecommendationService: RecentlyViewedRecommendationService,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
    private val dynamoDataProvider: ComponentRecommenderDataDynamoProvider,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<SeeMoreSduiData>() {

    override val config = RecommenderConfig(
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val offlineTokens = loadOfflineProductTokens(context) ?: return@produced null
            val maxTokens = seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(context.displayPage)
            val tokens = recentlyViewedRecommendationService.resolveCarousel(
                retailerToken = context.retailerToken,
                offlineRetrievedProductTokens = offlineTokens,
                maxTokens = maxTokens,
                retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData),
            )?.tokens ?: return@produced null

            if (!seeMoreLayoutRecommenderUtils.hasEnoughForSeeMorePage(tokens.size)) return@produced null

            SeeMoreSduiData(
                recommenderClassName = getRecommenderClassName(),
                onClickEventName = SEE_MORE_RECENTLY_VIEWED,
                recoveryKeys = tokens.map { ProductForEnrichment(token = it.toToken()) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: SeeMoreSduiData,
        batch: TileBatch,
    ): List<Component> {
        return seeMoreProductGridBuilder.build(
            context = context,
            data = data,
            batch = batch,
            webTitle = {
                if (context.isMultiUserRetailer) {
                    stringTranslator.get("layout.recently_viewed.multi_users_retailer_title")
                } else {
                    stringTranslator.get("layout.recently_viewed.title")
                }
            },
        )
    }

    private fun loadOfflineProductTokens(context: LayoutCompilerContext): List<String>? {
        val identifier = context.identifier ?: return null
        val dynamoData = dynamoDataProvider.list(
            identifier = identifier,
            secondaryIdentifier = context.secondaryIdentifier,
            displayPage = HOMEPAGE.toComponentDisplayPage(),
            platforms = setOf(null, context.platform?.toComponentPlatform()),
        )
        return dynamoData
            .filterIsInstance<RecentlyViewedProductsSduiDataV2>()
            .firstOrNull()
            ?.recoveryKeys?.map { it.token.id }
    }
}
