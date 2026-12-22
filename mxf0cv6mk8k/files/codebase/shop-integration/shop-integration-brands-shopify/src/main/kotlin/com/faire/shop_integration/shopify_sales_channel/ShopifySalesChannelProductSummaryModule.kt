package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class ShopifySalesChannelProductSummaryModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetMissingRequiredInfoPosProductExternalIdsAction>())
        install(WebActionModule.create<GetPosProductCountSummaryAction>())
    }
}
