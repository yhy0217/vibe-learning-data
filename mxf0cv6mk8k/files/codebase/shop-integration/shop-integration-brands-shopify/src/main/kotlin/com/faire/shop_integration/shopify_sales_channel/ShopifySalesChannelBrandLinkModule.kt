package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.admin.AdminCreateBrandPosLinkAction
import com.faire.shop_integration.link.brand.LinkBrandToShopifyAction
import misk.web.WebActionModule

internal class ShopifySalesChannelBrandLinkModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdminCreateBrandPosLinkAction>())
        install(WebActionModule.create<LinkBrandToShopifyAction>())
        install(WebActionModule.create<RetryShopifySalesChannelBrandSetupJobAction>())
        install(WebActionModule.create<UnlinkFaireBrandFromShopifySalesChannelAction>())
    }
}
