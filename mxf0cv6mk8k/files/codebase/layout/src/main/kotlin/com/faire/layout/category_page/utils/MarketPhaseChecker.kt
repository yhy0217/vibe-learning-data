package com.faire.layout.category_page.utils

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import faire.promotional_events.PromotionalEventPhase

private val MARKET_PHASES = setOf(
    PromotionalEventPhase.RETAILER_PRE_SHOW,
    PromotionalEventPhase.INSIDER_DAY,
    PromotionalEventPhase.STANDARD_SHOWTIME,
)

internal object MarketPhaseChecker {
    fun isDuringMarket(promotionalEventsService: PromotionalEventsService, retailerToken: Token<RETAILER>?): Boolean {
        val currentPhase = promotionalEventsService.getFeaturedPromotionalEvent(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken),
        )?.currentPhase
        return currentPhase in MARKET_PHASES
    }
}
