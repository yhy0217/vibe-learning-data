package com.faire.product_detail_page.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.brand.promos.isMarketEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.excludesPreordersFromDiscount
import com.faire.core.protos.isPreorder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.IsHighlightedProductForPromotionalEvent
import com.faire.proto.data.ProductOption
import faire.promotional_events.FeaturedPromotionalEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsHighlightedProductForPromotionalEventProducer @Inject constructor(
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val promotionalEventCatalogBrandPromoCollectionCache: PromotionalEventCatalogBrandPromoCollectionCache,
) : Producer {
    @Produces
    @IsHighlightedProductForPromotionalEvent
    fun produces(
        brandToken: Token<BRAND>,
        featuredPromotionalEvent: FeaturedPromotionalEvent?,
        productOptions: Map<Token<PRODUCT_OPTION>, ProductOption>,
    ): Boolean {
        val promotionalEvent = nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent ?: return false
        val promotionalEventType = promotionalEvent.type ?: return false
        if (!promotionalEventType.isMarketEvent) return false

        val isPreMarket = featuredPromotionalEvent?.retailerFeatures?.shouldLoadUpcomingPromos == true
        val shouldLoadMarketPromos =
            isPreMarket || promotionalEvent.isShowtimeForRetailer || nextOrActivePromotionalEventFetcher.isDarkReads()
        if (!shouldLoadMarketPromos) return false

        val marketPromoCollection = promotionalEventCatalogBrandPromoCollectionCache.getForBrand(
            brandToken = brandToken,
            promotionalEventType = promotionalEventType,
        ) ?: return false

        return !(marketPromoCollection.excludesPreordersFromDiscount && productOptions.values.any { it.isPreorder() })
    }
}
