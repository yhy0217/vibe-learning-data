package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class ShopifyMissingDraftsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<DismissShopifyMissingDraftAction>())
        install(WebActionModule.create<ShopifyMissingDraftsSearchAction>())
        install(WebActionModule.create<ShopifyMissingDraftsSummaryAction>())
    }
}
