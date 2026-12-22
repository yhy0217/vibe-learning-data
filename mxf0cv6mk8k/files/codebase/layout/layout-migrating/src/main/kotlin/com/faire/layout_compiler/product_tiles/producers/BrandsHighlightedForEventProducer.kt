package com.faire.layout_compiler.product_tiles.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer that provides brands highlighted for the promotional event.
 */
@Singleton
class BrandsHighlightedForEventProducer @Inject internal constructor(
    private val promotionalEventCatalogBrandPromoCollectionCache: PromotionalEventCatalogBrandPromoCollectionCache,
    private val promotionalEventsService: PromotionalEventsService,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) : Producer {
    @Produces
    fun produces(brandTokens: Set<Token<BRAND>>, sessionData: SessionData): Set<Token<BRAND>> {
        val promotionalEvent = nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent
        val promotionalEventType = promotionalEvent?.type ?: return setOf()
        val marketPromoCollectionsByBrand = getFaireMarketPromoCollectionsForBrands(
            brandTokens = brandTokens,
            promotionalEvent = promotionalEvent,
            promotionalEventType = promotionalEventType,
            sessionRetailerToken = sessionData.retailerToken,
        )
        return marketPromoCollectionsByBrand.keys
    }

    private fun getFaireMarketPromoCollectionsForBrands(
        brandTokens: Set<Token<BRAND>>,
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent,
        promotionalEventType: PromotionalEventType,
        sessionRetailerToken: Token<RETAILER>?,
    ): Map<Token<BRAND>, BrandPromoCollection> {
        return if (shouldLoadUpcomingPromosForMarket(promotionalEvent, sessionRetailerToken)) {
            promotionalEventCatalogBrandPromoCollectionCache.getForBrands(brandTokens, promotionalEventType)
        } else {
            mapOf()
        }
    }

    private fun shouldLoadUpcomingPromosForMarket(
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent,
        sessionRetailerToken: Token<RETAILER>?,
    ): Boolean {
        val featuredPromotionalEvent = promotionalEventsService.getFeaturedPromotionalEvent(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(sessionRetailerToken),
        )

        val isPreMarket = featuredPromotionalEvent?.retailerFeatures?.shouldLoadUpcomingPromos == true
        return isPreMarket || promotionalEvent.isShowtimeForRetailer || nextOrActivePromotionalEventFetcher.isDarkReads()
    }
}
