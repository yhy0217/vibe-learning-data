package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import faire.promotional_events.FeaturedPromotionalEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FeaturedPromotionalEventProducer @Inject constructor(
    private val promotionalEventsService: PromotionalEventsService,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): FeaturedPromotionalEvent? {
        val tokenForPromotionalEvent = TokenForPromotionalEvent.fromNullableRetailerToken(sessionData.retailerToken)

        return promotionalEventsService.getFeaturedPromotionalEvent(tokenForPromotionalEvent)
    }
}
