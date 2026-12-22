package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.pdp.PdpSetting.PDP_VARIANT_ON_PDP_UPSELLS_261020
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.settings.Settings

data class RetailerCartQuantities(
    val quantityByProductOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
) {
    companion object {
        fun shouldLoad(
            settings: Settings,
            sessionData: SessionData,
            productOrderHistory: ProductOrderHistory?,
            variantUpsellRanking: Result<VariantUpsellRanking?>,
        ): Boolean {
            if (!productOrderHistory?.orders.isNullOrEmpty() || variantUpsellRanking.getOrNull() == null) return false
            val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false

            return settings.get(retailerSessionData, PDP_VARIANT_ON_PDP_UPSELLS_261020)
        }
    }
}

internal fun RetailerCartQuantities?.quantityFor(listing: Listing): Long = when (listing) {
    is Listing.Option -> this?.quantityByProductOptionToken?.get(listing.token) ?: 0L
    is Listing.Prepack -> 0L
}
