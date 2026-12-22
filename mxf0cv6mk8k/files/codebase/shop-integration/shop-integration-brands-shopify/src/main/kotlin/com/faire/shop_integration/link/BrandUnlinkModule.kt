package com.faire.shop_integration.link

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.faire.brand.product_match.UnlinkMatchesAction
import misk.web.WebActionModule

internal class BrandUnlinkModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<UnlinkMatchesAction>())
    }
}
