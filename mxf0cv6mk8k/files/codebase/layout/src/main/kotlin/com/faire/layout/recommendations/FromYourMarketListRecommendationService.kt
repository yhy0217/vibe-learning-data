package com.faire.layout.recommendations

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.BrandSurfaceContainer.HOME_MARKET_LIST_CAROUSEL
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * LayoutElement-free fetch logic for the markets-homepage "From Your Market List" carousel.
 */
@Singleton
class FromYourMarketListRecommendationService @Inject internal constructor(
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val promotionalEventsService: PromotionalEventsService,
    private val retailerMarketListBrandFetcher: RetailerMarketListBrandFetcher,
) {
    data class Carousel(
        val brandTokens: List<Token<BRAND>>,
        val promotionalEventType: PromotionalEventType,
        val marketListLayoutElementColors: ConfigurableLayoutElementColors?,
        val marketPrefixIconType: FaireIcon.Type?,
        val loggingData: ComponentLoggingData,
    )

    fun resolveCarousel(
        context: LayoutCalculatorContext,
        retailerToken: Token<RETAILER>,
    ): Carousel? {
        if (context.displayPage != LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2) return null

        val identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken)
        val promotionalEventType = nextOrActivePromotionalEventFetcher
            .getNextOrActive(identifier).promotionalEvent?.type ?: return null

        val brandTokens = retailerMarketListBrandFetcher.getBrandTokens(
            retailerToken = retailerToken,
            eventType = promotionalEventType,
        ).take(MAX_BRAND_COUNT)
        if (brandTokens.size < MIN_BRAND_COUNT) return null

        val featuredEvent = promotionalEventsService.getFeaturedPromotionalEvent(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken),
        )
        val marketListLayoutElementColors = featuredEvent?.promotionalEvent?.style?.marketListlayoutElementColors
        val marketPrefixIconType = featuredEvent?.promotionalEvent?.style?.componentTitlePrefixIconType

        return Carousel(
            brandTokens = brandTokens,
            promotionalEventType = promotionalEventType,
            marketListLayoutElementColors = marketListLayoutElementColors,
            marketPrefixIconType = marketPrefixIconType,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinition(
                    brandContainerDefinition = BrandContainerDefinition(
                        brandSurfaceContainer = HOME_MARKET_LIST_CAROUSEL,
                        brandContainerVariant = BRAND_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
        )
    }

    companion object {
        const val MIN_BRAND_COUNT = 5
        private const val MAX_BRAND_COUNT = 20
    }
}
