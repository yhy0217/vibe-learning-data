package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.match.BrandPosCatalogSearchService
import com.faire.shop_integration.match.BrandPosCatalogSearcher
import misk.web.WebActionModule

internal class BrandCatalogImportModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetShopifyProductTagsAction>())
        install(WebActionModule.create<RetryBrandCatalogImportAction>())

        bind<BrandPosCatalogSearcher>().to<BrandPosCatalogSearchService>()
    }
}
