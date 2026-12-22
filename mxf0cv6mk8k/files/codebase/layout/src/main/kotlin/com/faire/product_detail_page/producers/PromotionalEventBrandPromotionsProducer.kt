package com.faire.product_detail_page.producers

import com.faire.brand.promos.LayoutBrandPromoCollectionService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.retailers.retailerToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.layout.LayoutRetailer
import faire.promotional_events.FeaturedPromotionalEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Takes the replicated [LayoutRetailer] and derives the token from it, rather than reading
 * `sessionData.retailerToken` directly. Both would usually agree, but they differ when the session names a
 * retailer whose row is absent from Layout's replica: the monolith producer receives a null `Retailer` in that
 * case and returns the collections unfiltered, so deriving the token from the same producer output preserves
 * that behavior instead of filtering against a retailer Layout cannot see.
 */
@Singleton
internal class PromotionalEventBrandPromotionsProducer @Inject constructor(
    private val layoutBrandPromoCollectionService: LayoutBrandPromoCollectionService,
) : Producer {
    @Produces
    fun produces(
        retailer: LayoutRetailer?,
        featuredPromotionalEvent: FeaturedPromotionalEvent?,
    ): Map<Token<BRAND>, BrandPromoCollection> {
        if (featuredPromotionalEvent?.retailerFeatures?.shouldLoadUpcomingPromos != true) return mapOf()

        return layoutBrandPromoCollectionService.getEligiblePromoCollectionsForNextOrActivePromotionalEventFromCache(
            retailerToken = retailer?.retailerToken(),
        )
    }
}
