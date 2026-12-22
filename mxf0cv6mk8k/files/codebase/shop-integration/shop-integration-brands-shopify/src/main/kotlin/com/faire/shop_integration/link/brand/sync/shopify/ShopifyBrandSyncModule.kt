package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class ShopifyBrandSyncModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetShopifyBrandSyncTimesAction>())
        install(WebActionModule.create<RunShopifyBrandSyncJobAction>())
    }
}
