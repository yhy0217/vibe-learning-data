package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class BrandProductMatchModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<BrandProductOptionMatchAction>())
        install(WebActionModule.create<BrandProductOptionMatchesSearchAction>())
        install(WebActionModule.create<BrandSearchPosCatalogMatchAction>())
    }
}
