package com.faire.brand.promos

import com.faire.carts.CartSetting.INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020
import com.faire.core.session.SessionDataProvider
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.common.PromotionalEventType.PROMOTIONAL_EVENT_TYPE_UNKNOWN
import com.faire.retailers.dark_reads.PerfDarkReadsSetting.DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsDarkReadPendingPromoEventResolver @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) {
    fun resolve(): PromotionalEventType? {
        if (!nextOrActivePromotionalEventFetcher.isDarkReads()) return null
        if (!nextOrActivePromotionalEventFetcher.canLoadUpcomingPromos()) return null
        if (!settings.get(INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020)) return null

        val retailerToken = sessionDataProvider.get()?.retailerToken
        return settings.get(retailerToken, DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE)
            .takeIf { it != PROMOTIONAL_EVENT_TYPE_UNKNOWN }
    }
}
