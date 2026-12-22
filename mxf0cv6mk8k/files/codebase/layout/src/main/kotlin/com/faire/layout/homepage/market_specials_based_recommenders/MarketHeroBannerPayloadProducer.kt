package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerRecommendationService.Payload
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class MarketHeroBannerPayloadProducer @Inject internal constructor(
    private val marketHeroBannerRecommendationService: MarketHeroBannerRecommendationService,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): Payload? {
        if (context.displayPage != LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2) return null
        val retailerToken = context.retailerTokenOptional ?: return null
        return try {
            marketHeroBannerRecommendationService.resolveOnlinePayload(retailerToken)
        } catch (e: Exception) {
            logger.error(e, "Failed to resolve the market hero payload")
            null
        }
    }
}
