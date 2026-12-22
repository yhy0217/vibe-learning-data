package com.faire.shop_integration

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.faire.BrandWidgetClientModule

/**
 * Wires the brand Shopify integration into the service. Together with BrandsShopifyAuthenticationModule, which the
 * service installs ahead of its other authenticators, it is the only part of this module the service root uses.
 */
object ShopIntegrationBrandsShopifyModule : KAbstractModule() {
    override fun configure() {
        install(BrandsShopifyCoreModule)
        install(BrandsShopifyEntitiesModule)
        install(BrandWidgetClientModule)
        install(ShopifyImpersonationDxModule)
    }
}
