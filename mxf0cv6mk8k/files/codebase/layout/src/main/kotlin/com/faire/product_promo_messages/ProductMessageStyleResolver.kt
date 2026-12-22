package com.faire.product_promo_messages

import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.isMarketEvent
import com.faire.proto.data.CurrentPromotionalEventResponse.PromotionalEvent

internal object ProductMessageStyleResolver {
    const val REGULAR_COLOUR = "333333"
    private const val ORANGE_COLOUR = "7D3E1E"

    fun resolveProductMessageStyle(
        brandHasActiveMarketPromo: Boolean,
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent?,
    ): PromotionalEvent.Style {
        if (brandHasActiveMarketPromo) {
            return promotionalEvent?.response?.event?.mainStyle ?: PromotionalEvent.Style(textColor = REGULAR_COLOUR)
        }
        return PromotionalEvent.Style(textColor = ORANGE_COLOUR)
    }

    fun isActiveMarketEvent(promotionalEvent: NullablePromotionalEvent.PromotionalEvent?): Boolean {
        return promotionalEvent?.isShowtimeForRetailer == true &&
            promotionalEvent.type.isMarketEvent &&
            promotionalEvent.response.event != null
    }
}
