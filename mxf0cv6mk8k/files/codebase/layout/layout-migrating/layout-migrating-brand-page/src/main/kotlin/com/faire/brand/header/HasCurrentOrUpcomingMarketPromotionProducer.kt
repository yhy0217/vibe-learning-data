package com.faire.brand.header

import com.faire.brand.promos.NextOrActiveEventBrandPromoCollectionResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class HasCurrentOrUpcomingMarketPromotionProducer @Inject internal constructor(
    private val promotionalEventsService: PromotionalEventsService,
    private val nextOrActiveEventBrandPromoCollectionResolver: NextOrActiveEventBrandPromoCollectionResolver,
) : Producer {
    @Produces
    fun produce(brandToken: Token<BRAND>, retailer: Retailer?): Boolean {
        val retailerToken = retailer?.token?.toToken<RETAILER>()
        val promotionalEventToken = TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken)
        val featuredPromotionalEvent = promotionalEventsService.getFeaturedPromotionalEvent(promotionalEventToken) ?: return false
        if (featuredPromotionalEvent.retailerFeatures?.isMarketListEnabled != true) return false

        val eligiblePromoCollection = nextOrActiveEventBrandPromoCollectionResolver
            .getEligiblePromoCollectionOfBrandForNextOrActivePromotionalEventFromCache(brandToken, retailerToken)

        return eligiblePromoCollection != null
    }
}
