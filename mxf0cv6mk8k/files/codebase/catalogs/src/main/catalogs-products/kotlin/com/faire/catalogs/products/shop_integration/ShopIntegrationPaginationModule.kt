package com.faire.catalogs.products.shop_integration

import com.faire.catalogs.products.internal.service.BrandProductStablePagination
import com.faire.catalogs.products.shop_integration.service.CatalogsBrandProductStablePagination.CatalogsCursorSerialization
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule

@TagProductArea(ProductArea.FAIRESYNC)
internal object ShopIntegrationPaginationModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductStablePagination.CursorSerialization>().toInstance(CatalogsCursorSerialization)
    }
}
