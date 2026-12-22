package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class BrandMatchedPosProductOptionModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetBrandMatchedPosProductOptionDetailsAction>())
        install(WebActionModule.create<GetBrandMatchedPosProductOptionPriceCurrenciesAction>())
    }
}
