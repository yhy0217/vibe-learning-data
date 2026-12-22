package com.faire.catalogs.products.actions.shop_integration

import com.faire.catalogs.products.shop_integration.endpoint.ShopIntegrationInternalCreateProductAction
import com.faire.catalogs.products.shop_integration.endpoint.ShopIntegrationInternalGetProductsForBrandAction
import com.faire.catalogs.products.shop_integration.endpoint.ShopIntegrationInternalUnpublishProductAction
import com.faire.catalogs.products.shop_integration.endpoint.ShopIntegrationInternalUpdateProductOptionPricesAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ShopIntegrationInternalActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ShopIntegrationInternalCreateProductAction>())
        install(WebActionModule.create<ShopIntegrationInternalGetProductsForBrandAction>())
        install(WebActionModule.create<ShopIntegrationInternalUnpublishProductAction>())
        install(WebActionModule.create<ShopIntegrationInternalUpdateProductOptionPricesAction>())
    }
}
