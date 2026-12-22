package com.faire.product_detail_page.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent.PromotionalEvent
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import faire.promotional_events.FeaturedPromotionalEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NextOrActivePromotionalEventProducer @Inject constructor(
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) : Producer {
    @Produces
    fun produces(featuredPromotionalEvent: FeaturedPromotionalEvent?): PromotionalEvent? {
        if (featuredPromotionalEvent?.retailerFeatures?.shouldLoadUpcomingPromos != true) return null

        return nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent
    }
}
