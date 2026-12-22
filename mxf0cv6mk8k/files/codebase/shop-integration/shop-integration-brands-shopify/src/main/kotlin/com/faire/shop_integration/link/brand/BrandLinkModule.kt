package com.faire.shop_integration.link.brand

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.syncpos.shopify.ShopifyBrandFulfillmentSyncChecker

internal class BrandLinkModule : KAbstractModule() {
    override fun configure() {
        bind<ShopifyBrandFulfillmentSyncChecker>().to<BrandLinkFulfillmentSyncChecker>()
    }
}
